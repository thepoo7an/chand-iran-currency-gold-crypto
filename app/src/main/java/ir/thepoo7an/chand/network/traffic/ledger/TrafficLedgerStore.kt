package ir.thepoo7an.chand.network.traffic.ledger

import ir.thepoo7an.chand.util.AppLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What one [TrafficLedgerStore.append] call did. A failure is reported here, never thrown and never hidden. */
data class TrafficLedgerAppendResult(
    /** Records that are now on disk *because of this call*. Zero when nothing was written. */
    val written: Int = 0,
    /** Records already written in this run and handed in again (a repeated callback). */
    val rejectedAsDuplicate: Int = 0,
    /** Records not kept because the ledger already holds [TrafficLedgerPolicy.MAX_TOTAL_BYTES]. */
    val rejectedOverSizeCap: Int = 0,
    /** Non-null when the append failed. The records of the affected shard are **not** on disk. */
    val failure: Throwable? = null
) {
    val isFailure: Boolean get() = failure != null
}

/** Everything one [TrafficLedgerStore.read] call found, including what it could not understand. */
data class TrafficLedgerReadResult(
    val records: List<TrafficLedgerRecord> = emptyList(),
    /** Lines that were not valid ledger records (a torn trailing line, a foreign file). */
    val malformedLines: Int = 0,
    /** Well-formed lines from a schema this build cannot read. */
    val unsupportedRecords: Int = 0,
    /** Lines whose `(sessionId, seq)` had already been read: one record, one line. */
    val duplicateLines: Int = 0,
    /**
     * Shards that could not be read at all, by file name.
     *
     * This is deliberately **not** the same thing as [malformedLines]: a malformed line is a line this
     * build rejected, while an unreadable shard is a file the filesystem refused - its records are
     * unknown, not absent. Treating it as an empty file would let a partially read ledger look like a
     * complete one, which is why the names travel with the records and every consumer has to state them.
     */
    val unreadableShards: List<String> = emptyList()
) {
    /** True when at least one shard could not be read, so [records] is not the whole ledger. */
    val isIncomplete: Boolean get() = unreadableShards.isNotEmpty()
}

/** What one retention pass removed. */
data class TrafficLedgerPruneResult(
    val deletedShards: List<String> = emptyList(),
    val keptShards: List<String> = emptyList(),
    val totalBytesAfter: Long = 0L
)

/**
 * The on-device ledger files: append-only, one JSONL shard per UTC day, best-effort.
 *
 * **Why files and not a database.** The write pattern is one append per event and the read pattern is a
 * sequential scan of a handful of files; DataStore rewrites a whole document per change (exactly wrong here),
 * and Room would add a dependency, a code generator and a migration surface to answer questions that seven
 * days of JSONL can answer in memory. This is also the shape the rest of the app already uses on disk (see
 * `SpreadSampleStore`), including its rule that a storage problem is logged and reported, never thrown.
 *
 * **Why append-only.** A record is never rewritten, so a crash can only tear the *last* line, which the
 * reader skips and counts; the rest of the file stays readable. Two devices' worth of state cannot be lost
 * the way a rewrite-in-place file can.
 *
 * **Concurrency.** Appends and reads take one process-wide lock per directory (the same pattern as the other
 * file stores), so a read never sees a half-written batch and two writers cannot interleave. Appends are
 * batched by the caller ([TrafficLedgerRecorder]), and each batch is one `write` followed by `fsync`, so the
 * bytes are durable before the call returns.
 *
 * **Duplicates.** A record's identity is `(sessionId, seq)`. The store remembers which sequences it has
 * already written (a bounded set per session, so it does not depend on arrival order) and refuses a repeat of
 * one of them; on read, the first line wins. A repeated sink callback or a retried flush therefore cannot
 * double-record anything.
 */
class TrafficLedgerStore(
    private val directoryProvider: () -> File,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /**
     * How one shard's lines are obtained. The default is the real filesystem call; the only other user is
     * a test that has to make *one* shard fail the way a bad card or a permission error does, without
     * pretending the whole store is broken. Nothing else in this class reads a file.
     */
    private val linesReader: (File) -> List<String> = { it.readLines() }
) {

    /** Bytes on disk, cached between appends; `null` until first measured or after a prune. */
    @Volatile
    private var cachedTotalBytes: Long? = null

    /**
     * The sequences already written in this run, per session (oldest evicted first).
     *
     * A bounded set rather than a "highest sequence" watermark: several producer threads can enqueue out of
     * sequence order, and a watermark would then throw away a genuinely new record for being "old". The set
     * answers the only question that matters - has this exact record been written? - without assuming order.
     */
    private val writtenSequences = HashMap<Long, LinkedHashSet<Long>>()

    /** Creates the directory if needed and returns the shard files, oldest first. Never throws. */
    fun shards(): List<File> = runCatching {
        filterShards(directoryProvider().listFiles().orEmpty())
    }.onFailure { AppLog.w("Could not list the traffic ledger", it) }.getOrDefault(emptyList())

    /** The one definition of "this file is a shard", shared by [shards] and [read]. */
    private fun filterShards(files: Array<out File>): List<File> = files
        .filter {
            it.isFile &&
                it.name.startsWith(TrafficLedgerPolicy.FILE_PREFIX) &&
                it.name.endsWith(TrafficLedgerPolicy.FILE_SUFFIX)
        }
        .sortedBy { it.name }

    /** Appends [records]; the caller decides the batch size. Never throws (except on cancellation). */
    suspend fun append(records: List<TrafficLedgerRecord>): TrafficLedgerAppendResult {
        if (records.isEmpty()) return TrafficLedgerAppendResult()
        val directory = directoryProvider()
        return try {
            lockFor(directory).withLock {
                withContext(Dispatchers.IO) { appendLocked(directory, records) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            // Encoding or locking failed before a batch could be written: report it, never pretend success.
            AppLog.w("Could not write to the traffic ledger", t)
            TrafficLedgerAppendResult(failure = t)
        }
    }

    private fun appendLocked(directory: File, records: List<TrafficLedgerRecord>): TrafficLedgerAppendResult {
        val fresh = mutableListOf<TrafficLedgerRecord>()
        // Identity is (sessionId, seq): a repeated callback inside one batch is the same record twice.
        val accepted = HashSet<String>()
        var duplicates = 0
        records.forEach { record ->
            val alreadyWritten = writtenSequences[record.sessionId]?.contains(record.seq) == true
            if (alreadyWritten || !accepted.add(record.recordId)) {
                duplicates++
            } else {
                fresh += record
            }
        }
        if (fresh.isEmpty()) return TrafficLedgerAppendResult(rejectedAsDuplicate = duplicates)

        var totalBytes = totalBytes(directory)
        if (totalBytes >= TrafficLedgerPolicy.MAX_TOTAL_BYTES) {
            // Re-measure before refusing: the cache is only refreshed by a prune, and a stale figure must not
            // stop the ledger from writing for the rest of the day.
            totalBytes = measure(directory)
            cachedTotalBytes = totalBytes
        }
        if (totalBytes >= TrafficLedgerPolicy.MAX_TOTAL_BYTES) {
            // The stronger promise is "never delete what is inside the retention window", so the cap stops
            // new writes rather than dropping old ones. It is counted, so it is never silent.
            return TrafficLedgerAppendResult(
                rejectedAsDuplicate = duplicates,
                rejectedOverSizeCap = fresh.size
            )
        }

        var written = 0
        var failure: Throwable? = null
        fresh.groupBy { TrafficLedgerPolicy.shardName(it.timestampMillis) }.forEach { (shardName, group) ->
            val payload = buildString {
                group.forEach { record ->
                    append(TrafficLedgerSchema.encode(record))
                    append('\n')
                }
            }.toByteArray(Charsets.UTF_8)
            val target = File(directory, shardName)
            val ok = runCatching {
                if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
                    throw IOException("Could not create ${directory.name}")
                }
                // One write per batch: an interrupted append can only tear the last line, which the reader skips.
                FileOutputStream(target, /* append = */ true).use { out ->
                    out.write(payload)
                    out.flush()
                    // Durable before the batch is reported as written: the ledger must survive a reboot.
                    out.fd.sync()
                }
            }.onFailure { t ->
                AppLog.w("Could not append to the traffic ledger shard $shardName", t)
                failure = t
            }.isSuccess
            if (ok) {
                written += group.size
                cachedTotalBytes = (cachedTotalBytes ?: totalBytes) + payload.size
                group.forEach { record -> rememberWritten(record) }
            }
        }
        return TrafficLedgerAppendResult(
            written = written,
            rejectedAsDuplicate = duplicates,
            failure = failure
        )
    }

    private fun rememberWritten(record: TrafficLedgerRecord) {
        val sequences = writtenSequences.getOrPut(record.sessionId) { LinkedHashSet() }
        sequences.add(record.seq)
        while (sequences.size > MAX_TRACKED_SEQUENCES_PER_SESSION) {
            val eldest = sequences.iterator()
            if (!eldest.hasNext()) break
            eldest.next()
            eldest.remove()
        }
    }

    /**
     * Reads every shard, filtered by [fromMillis] (inclusive) and [toMillis] (inclusive). Never throws.
     *
     * A shard the filesystem refuses is named in [TrafficLedgerReadResult.unreadableShards]; its records are
     * missing from [TrafficLedgerReadResult.records] and no caller may treat the result as complete. A single
     * bad *line* inside a readable file stays what it always was: counted in `malformedLines` and skipped.
     */
    suspend fun read(
        fromMillis: Long = Long.MIN_VALUE,
        toMillis: Long = Long.MAX_VALUE
    ): TrafficLedgerReadResult {
        val directory = directoryProvider()
        return lockFor(directory).withLock {
            withContext(Dispatchers.IO) {
                val seen = HashMap<String, TrafficLedgerRecord>()
                var malformed = 0
                var unsupported = 0
                var duplicates = 0
                val unreadable = mutableListOf<String>()
                val listed = runCatching { directory.listFiles() }.getOrElse { error ->
                    AppLog.w("Could not list the traffic ledger directory", error)
                    null
                }
                if (listed == null && directory.exists()) {
                    // The directory is there and cannot be listed. Zero records from an unreadable directory
                    // is not an empty ledger, and must not be reported as one.
                    return@withContext TrafficLedgerReadResult(unreadableShards = listOf(UNREADABLE_DIRECTORY))
                }
                filterShards(listed.orEmpty()).forEach { shard ->
                    val lines = try {
                        linesReader(shard)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        // The file exists and the ledger cannot read it: say so. An empty list here would
                        // silently turn "I do not know" into "there was nothing", and every number derived
                        // from this read would then be an understatement presented as a total.
                        AppLog.w("Could not read the traffic ledger shard ${shard.name}", t)
                        unreadable += shard.name
                        emptyList()
                    }
                    lines.forEach { line ->
                        if (line.isBlank()) return@forEach
                        when (val decoded = TrafficLedgerSchema.decode(line)) {
                            is TrafficLedgerLine.Record -> {
                                val record = decoded.record
                                if (record.timestampMillis !in fromMillis..toMillis) return@forEach
                                if (seen.putIfAbsent(record.recordId, record) != null) duplicates++
                            }
                            is TrafficLedgerLine.Unsupported -> unsupported++
                            TrafficLedgerLine.Malformed -> malformed++
                        }
                    }
                }
                TrafficLedgerReadResult(
                    records = seen.values.sortedWith(compareBy({ it.timestampMillis }, { it.sessionId }, { it.seq })),
                    malformedLines = malformed,
                    unsupportedRecords = unsupported,
                    duplicateLines = duplicates,
                    unreadableShards = unreadable.sorted()
                )
            }
        }
    }

    /** Every call the ledger holds in the window, oldest first. */
    suspend fun readCalls(
        fromMillis: Long = Long.MIN_VALUE,
        toMillis: Long = Long.MAX_VALUE
    ): TrafficLedgerReadResult = readTyped(fromMillis, toMillis) { it is TrafficCallRecord }

    /** Every logical operation the ledger holds in the window, oldest first. */
    suspend fun readOperations(
        fromMillis: Long = Long.MIN_VALUE,
        toMillis: Long = Long.MAX_VALUE
    ): TrafficLedgerReadResult = readTyped(fromMillis, toMillis) { it is TrafficOperationRecord }

    /** Every counter event the ledger holds in the window, oldest first. */
    suspend fun readCounters(
        fromMillis: Long = Long.MIN_VALUE,
        toMillis: Long = Long.MAX_VALUE
    ): TrafficLedgerReadResult = readTyped(fromMillis, toMillis) { it is TrafficCounterRecord }

    private suspend fun readTyped(
        fromMillis: Long,
        toMillis: Long,
        predicate: (TrafficLedgerRecord) -> Boolean
    ): TrafficLedgerReadResult {
        val all = read(fromMillis, toMillis)
        return all.copy(records = all.records.filter(predicate))
    }

    /**
     * Deletes the shards that are entirely older than the retention cutoff.
     *
     * One pass costs one directory listing and, at most, one `delete` per expired day - no file is read or
     * rewritten, so running it once a day is as cheap as doing nothing. A shard is deleted only when its
     * **last millisecond** is older than the cutoff, which is why a record newer than the cutoff cannot be
     * removed by this function, and the shard holding [nowMillis] is never touched.
     */
    suspend fun prune(nowMillis: Long = clock()): TrafficLedgerPruneResult {
        val directory = directoryProvider()
        return lockFor(directory).withLock {
            withContext(Dispatchers.IO) {
                val cutoff = TrafficLedgerPolicy.retentionCutoffMillis(nowMillis)
                val currentShard = TrafficLedgerPolicy.shardName(nowMillis)
                val deleted = mutableListOf<String>()
                val kept = mutableListOf<String>()
                shards().forEach { shard ->
                    val dayStart = TrafficLedgerDays.epochMillisFromIsoDate(shard.name)
                    if (dayStart == null) {
                        // A file we cannot date is not ours to delete.
                        kept += shard.name
                        return@forEach
                    }
                    val dayEndInclusive = dayStart + TrafficLedgerPolicy.MILLIS_PER_DAY - 1L
                    val expired = shard.name != currentShard && dayEndInclusive < cutoff
                    if (expired && shard.delete()) {
                        deleted += shard.name
                    } else {
                        kept += shard.name
                    }
                }
                // `kept` holds names; the sizes come from the files they name.
                val bytes = kept.sumOf { name ->
                    runCatching { File(directory, name).length() }.getOrDefault(0L)
                }
                cachedTotalBytes = bytes
                TrafficLedgerPruneResult(deletedShards = deleted, keptShards = kept, totalBytesAfter = bytes)
            }
        }
    }

    /**
     * Forgets every shard and **verifies** that none is left, under the same lock the writer takes.
     *
     * This is the "forget everything" action behind the settings screen's delete button, so it answers a
     * different question than [shards] does. [shards] is best-effort on purpose - reading must never be
     * disturbed by a filesystem that refuses to answer, so a broken directory reads as "no shards" - but a
     * deletion has to prove its own result. Both the listing before the deletion and the verification after
     * it are [StrictDirectoryListing]s: if the directory cannot be inspected at all, nothing is deleted
     * blindly and the answer is `false`.
     *
     * The lock is held across deletion *and* verification, so a batch being appended can neither interleave
     * with the delete nor land between the delete and the check and make a successful deletion look like a
     * failed one. The cached byte total is dropped, because the next append must measure the directory again
     * rather than trust a number that just became a lie. The in-memory counters of the running recorder are
     * not touched: they describe this process, and no deletion can change what it already did.
     *
     * @return `true` only when the directory was listed and holds no shard afterwards, or when it (and its
     * parent's entry for it) is genuinely gone.
     */
    suspend fun deleteAllVerified(): Boolean {
        val directory = directoryProvider()
        return lockFor(directory).withLock {
            withContext(Dispatchers.IO) {
                val before = listShardsStrictly(directory)
                val shardsToDelete = when (before) {
                    is StrictDirectoryListing.Failed -> {
                        AppLog.w("Traffic ledger deletion: the directory cannot be inspected", before.cause)
                        return@withContext false
                    }
                    StrictDirectoryListing.Absent -> emptyList()
                    is StrictDirectoryListing.Present -> before.files
                }
                shardsToDelete.forEach { shard ->
                    runCatching { shard.delete() }.onFailure {
                        AppLog.w("Could not delete the traffic ledger shard ${shard.name}", it)
                    }
                }
                cachedTotalBytes = 0L
                // Verify with a fresh strict listing, inside the same lock.
                val after = listShardsStrictly(directory)
                if (!after.isProvenEmpty) {
                    AppLog.w("Traffic ledger deletion could not be verified")
                }
                after.isProvenEmpty
            }
        }
    }

    /**
     * The shards as they are on disk right now, or an explicit statement that this could not be established.
     *
     * Unlike [shards] this never substitutes an empty list for a failure; it is meant for verification, not
     * for reporting counts.
     */
    fun listShardsStrict(): StrictDirectoryListing = listShardsStrictly(directoryProvider())

    private fun listShardsStrictly(directory: File): StrictDirectoryListing =
        when (val listing = listDirectoryStrictly(directory)) {
            is StrictDirectoryListing.Present -> StrictDirectoryListing.Present(filterShards(listing.files.toTypedArray()))
            else -> listing
        }

    /** Bytes currently held by the shards, from the cache when it is warm. Never throws. */
    fun totalBytes(): Long = cachedTotalBytes ?: run {
        var measured = 0L
        shards().forEach { shard -> measured += runCatching { shard.length() }.getOrDefault(0L) }
        cachedTotalBytes = measured
        measured
    }

    private fun totalBytes(directory: File): Long = cachedTotalBytes ?: measure(directory).also {
        cachedTotalBytes = it
    }

    /** The bytes held by the shards on disk right now. Never throws; an unreadable directory counts as empty. */
    private fun measure(directory: File): Long = runCatching {
        directory.listFiles()
            ?.filter { it.isFile && it.name.startsWith(TrafficLedgerPolicy.FILE_PREFIX) }
            ?.sumOf { it.length() }
            ?: 0L
    }.getOrDefault(0L)

    companion object {
        /**
         * Stands in for the whole shard directory in [TrafficLedgerReadResult.unreadableShards] when the
         * directory itself cannot be listed.
         *
         * It is deliberately not shaped like a shard name: a consumer that renders these names must never
         * confuse "the directory refused to be listed" with "one file refused to be read".
         */
        const val UNREADABLE_DIRECTORY = "<directory>"

        /**
         * How many sequences per session are remembered for duplicate detection. A duplicate is a repeated
         * callback, which arrives immediately; older ids being forgotten costs one repeated line at worst.
         */
        private const val MAX_TRACKED_SEQUENCES_PER_SESSION = 4_096

        private val locks = ConcurrentHashMap<String, Mutex>()

        /** One lock per directory for the whole process, shared by every store instance (house pattern). */
        internal fun lockFor(directory: File): Mutex =
            locks.computeIfAbsent(directory.absoluteFile.normalize().path) { Mutex() }
    }
}
