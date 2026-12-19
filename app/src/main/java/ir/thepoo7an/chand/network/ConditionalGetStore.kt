package ir.thepoo7an.chand.network

import java.util.LinkedHashMap

/**
 * What a provider said was unchanged: the `ETag` of a payload plus the payload itself, per URL.
 *
 * Why (65-hour 1.7.1 report): `Wallex /v1/markets` was the single most expensive route in the ledger - 124
 * calls for 8.9 MB on the wire and **45.8 MB decoded**, about 370 KB per call, to read a handful of pairs out
 * of the whole exchange table. That payload is a table that providers publish with a validator, and HTTP
 * already has the answer for it: send `If-None-Match` and a `304 Not Modified` answers with headers only, so
 * the same bytes are neither transferred nor parsed again.
 *
 * Only `ETag` is used, deliberately:
 * - `Last-Modified` has one-second granularity, which is far too coarse for a quote table; a `304` driven by
 *   it could hide a price that moved inside that second.
 * - The remembered body is served with **its own** receive time, never the time of the 304. A payload the
 *   provider says is unchanged has not become fresher, and the freshness badge must keep saying so.
 * - Everything remembers for at most [MAX_AGE_MILLIS]. After that the next request is a plain one, so a
 *   device that has been idle for hours cannot keep revalidating a day-old payload into the same old body.
 *
 * The store is in memory and bounded: it is a byte saving for the refreshes of one process, not a cache layer.
 * Nothing here is written to disk, so a new process (every widget sync) starts empty and simply pays the
 * normal download.
 */
class ConditionalGetStore(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxAgeMillis: Long = MAX_AGE_MILLIS,
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxBodyChars: Int = MAX_BODY_CHARS,
    private val maxTotalChars: Int = MAX_TOTAL_CHARS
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

    /**
     * The `If-None-Match` value for [url], or `null` when this process has no fresh validator for it.
     *
     * Returning `null` is the normal case: a provider that publishes no `ETag`, a URL seen for the first time,
     * or an entry older than [maxAgeMillis].
     */
    fun validatorFor(url: String): String? = synchronized(entries) {
        entries[url]?.takeIf { clock() - it.storedAtMillis in 0L until maxAgeMillis }?.etag
    }

    /** The payload to serve in place of a `304`, or `null` when there is nothing trustworthy to serve. */
    fun remembered(url: String): Remembered? = synchronized(entries) {
        entries[url]?.takeIf { clock() - it.storedAtMillis in 0L until maxAgeMillis }
            ?.let { Remembered(it.body, it.receivedAtMillis) }
    }

    /**
     * Stores [body] under its [etag]. A payload without a validator, or one too large to keep, is simply not
     * remembered - the next request is a normal download, which is always correct.
     */
    fun remember(url: String, etag: String?, body: String, receivedAtMillis: Long) {
        if (etag.isNullOrBlank() || body.isEmpty() || body.length > maxBodyChars) return
        synchronized(entries) {
            entries[url] = Entry(etag, body, receivedAtMillis, clock())
            trimToBudget()
        }
    }

    /** Forgets [url]: used when a `304` arrived and there is nothing to serve for it. */
    fun forget(url: String) {
        synchronized(entries) { entries.remove(url) }
    }

    /** Drops everything; tests call this, and so would a data-saver switch that wants the bytes back. */
    fun clear() {
        synchronized(entries) { entries.clear() }
    }

    /** Entries currently remembered (tests, and the ledger's honesty about what this layer holds). */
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
        /**
         * How long a remembered payload may answer for. Half an hour is two widget cycles: long enough for a
         * foreground session's refreshes to revalidate, short enough that a stale device re-downloads.
         */
        const val MAX_AGE_MILLIS: Long = 30L * 60L * 1000L

        /** Distinct URLs remembered at once. The providers that publish validators are few by nature. */
        const val MAX_ENTRIES: Int = 8

        /** One payload; `Wallex /v1/markets` decodes to roughly 370 KB, so 600 K characters covers it. */
        const val MAX_BODY_CHARS: Int = 600_000

        /** Everything at once, so this layer can never be the reason the app holds a large heap. */
        const val MAX_TOTAL_CHARS: Int = 2_000_000
    }
}
