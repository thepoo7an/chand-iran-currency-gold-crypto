package ir.thepoo7an.chand.network

import java.io.File
import java.security.MessageDigest
import java.util.LinkedHashMap

/**
 * Optional bounded backing store for [ConditionalGetStore] so fresh processes (such as 15-minute
 * widget sync workers) can send `If-None-Match` validators and avoid re-downloading large unchanged
 * exchange tables like `Wallex /v1/markets`.
 */
interface ConditionalGetPersistence {
    data class PersistedEntry(
        val etag: String,
        val body: String,
        val receivedAtMillis: Long,
        val storedAtMillis: Long
    )

    fun load(url: String): PersistedEntry?
    fun save(url: String, entry: PersistedEntry)
    fun remove(url: String)
    fun clear()
}

/**
 * Bounded file-backed [ConditionalGetPersistence] storing each URL under `SHA-256(url)` inside a
 * dedicated cache subdirectory. Uses atomic temp-file rename and enforces the same age/size limits.
 */
class FileConditionalGetPersistence(
    baseCacheDir: File,
    private val maxBodyChars: Int = ConditionalGetStore.MAX_BODY_CHARS,
    private val maxEntries: Int = ConditionalGetStore.MAX_ENTRIES
) : ConditionalGetPersistence {

    private val dir = File(baseCacheDir, "http_etag_cache")

    override fun load(url: String): ConditionalGetPersistence.PersistedEntry? = runCatching {
        val file = fileFor(url)
        if (!file.isFile) return null
        val content = file.readText(Charsets.UTF_8)
        val lines = content.split('\n', limit = 4)
        if (lines.size < 4) {
            file.delete()
            return null
        }
        val storedAt = lines[0].toLongOrNull() ?: return null.also { file.delete() }
        val receivedAt = lines[1].toLongOrNull() ?: return null.also { file.delete() }
        val etag = lines[2].takeIf { it.isNotBlank() } ?: return null.also { file.delete() }
        val body = lines[3]
        if (body.isEmpty() || body.length > maxBodyChars) {
            file.delete()
            return null
        }
        ConditionalGetPersistence.PersistedEntry(
            etag = etag,
            body = body,
            receivedAtMillis = receivedAt,
            storedAtMillis = storedAt
        )
    }.getOrNull()

    override fun save(url: String, entry: ConditionalGetPersistence.PersistedEntry) {
        if (entry.etag.isBlank() || entry.etag.contains('\n') || entry.etag.contains('\r')) return
        if (entry.body.isEmpty() || entry.body.length > maxBodyChars) return
        runCatching {
            if (!dir.exists() && !dir.mkdirs()) return
            val target = fileFor(url)
            val tmp = File(dir, "${target.name}.tmp")
            val payload = buildString(entry.body.length + entry.etag.length + 48) {
                append(entry.storedAtMillis).append('\n')
                append(entry.receivedAtMillis).append('\n')
                append(entry.etag).append('\n')
                append(entry.body)
            }
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
            trimOldFiles()
        }
    }

    override fun remove(url: String) {
        runCatching { fileFor(url).delete() }
    }

    override fun clear() {
        runCatching {
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun trimOldFiles() {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        if (files.size <= maxEntries) return
        files.sortedBy { it.lastModified() }
            .take(files.size - maxEntries)
            .forEach { it.delete() }
    }

    private fun fileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "$hex.etag")
    }
}

/**
 * What a provider said was unchanged: the `ETag` of a payload plus the payload itself, per URL.
 *
 * Only `ETag` is used, deliberately:
 * - `Last-Modified` has one-second granularity, which is far too coarse for a quote table; a `304` driven by
 *   it could hide a price that moved inside that second.
 * - The remembered body is served with **its own** receive time, never the time of the 304. A payload the
 *   provider says is unchanged has not become fresher, and the freshness badge must keep saying so.
 * - Everything remembers for at most [MAX_AGE_MILLIS]. After that the next request is a plain one, so a
 *   device that has been idle for hours cannot keep revalidating a day-old payload into the same old body.
 *
 * When a [ConditionalGetPersistence] is attached via [attachPersistence], fresh processes (such as
 * background widget syncs) can also reuse validators within [MAX_AGE_MILLIS].
 */
class ConditionalGetStore(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxAgeMillis: Long = MAX_AGE_MILLIS,
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxBodyChars: Int = MAX_BODY_CHARS,
    private val maxTotalChars: Int = MAX_TOTAL_CHARS,
    @Volatile private var persistence: ConditionalGetPersistence? = null
) {

    /** A payload the provider gave a validator for, and when it says it was produced. */
    class Remembered(val body: String, val receivedAtMillis: Long)

    private class Entry(
        val etag: String,
        val body: String,
        val receivedAtMillis: Long,
        val storedAtMillis: Long
    )

    private val entries = object : LinkedHashMap<String, Entry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > maxEntries
    }

    /** Attaches an optional bounded disk store for cross-process validator reuse. */
    fun attachPersistence(store: ConditionalGetPersistence?) {
        persistence = store
    }

    /**
     * The `If-None-Match` value for [url], or `null` when this store has no fresh validator for it.
     */
    fun validatorFor(url: String): String? = synchronized(entries) {
        freshEntryLocked(url)?.etag
    }

    /** The payload to serve in place of a `304`, or `null` when there is nothing trustworthy to serve. */
    fun remembered(url: String): Remembered? = synchronized(entries) {
        freshEntryLocked(url)?.let { Remembered(it.body, it.receivedAtMillis) }
    }

    private fun freshEntryLocked(url: String): Entry? {
        val now = clock()
        val inMemory = entries[url]
        if (inMemory != null) {
            if (now - inMemory.storedAtMillis in 0L until maxAgeMillis) return inMemory
            entries.remove(url)
            persistence?.remove(url)
            return null
        }
        val persisted = persistence?.load(url) ?: return null
        if (now - persisted.storedAtMillis !in 0L until maxAgeMillis) {
            persistence?.remove(url)
            return null
        }
        val loaded = Entry(
            etag = persisted.etag,
            body = persisted.body,
            receivedAtMillis = persisted.receivedAtMillis,
            storedAtMillis = persisted.storedAtMillis
        )
        entries[url] = loaded
        trimToBudget()
        return loaded
    }

    /**
     * Stores [body] under its [etag]. A payload without a validator, or one too large to keep, is simply not
     * remembered - the next request is a normal download, which is always correct.
     */
    fun remember(url: String, etag: String?, body: String, receivedAtMillis: Long) {
        if (etag.isNullOrBlank() || body.isEmpty() || body.length > maxBodyChars) return
        val storedAt = clock()
        synchronized(entries) {
            entries[url] = Entry(etag, body, receivedAtMillis, storedAt)
            trimToBudget()
        }
        persistence?.save(
            url,
            ConditionalGetPersistence.PersistedEntry(
                etag = etag,
                body = body,
                receivedAtMillis = receivedAtMillis,
                storedAtMillis = storedAt
            )
        )
    }

    /** Forgets [url]: used when a `304` arrived and there is nothing to serve for it. */
    fun forget(url: String) {
        synchronized(entries) { entries.remove(url) }
        persistence?.remove(url)
    }

    /** Drops everything; tests call this, and so would a data-saver switch that wants the bytes back. */
    fun clear() {
        synchronized(entries) { entries.clear() }
        persistence?.clear()
    }

    /** Entries currently remembered in memory. */
    fun size(): Int = synchronized(entries) { entries.size }

    private fun trimToBudget() {
        var total = entries.values.sumOf { it.body.length }
        val iterator = entries.entries.iterator()
        while (total > maxTotalChars && iterator.hasNext()) {
            total -= iterator.next().value.body.length
            iterator.remove()
        }
    }

    companion object {
        const val MAX_AGE_MILLIS: Long = 30L * 60L * 1000L
        const val MAX_ENTRIES: Int = 8
        const val MAX_BODY_CHARS: Int = 600_000
        const val MAX_TOTAL_CHARS: Int = 2_000_000
    }
}
