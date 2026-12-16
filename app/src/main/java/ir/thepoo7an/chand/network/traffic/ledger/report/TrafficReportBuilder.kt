package ir.thepoo7an.chand.network.traffic.ledger.report

import android.content.Context
import ir.thepoo7an.chand.BuildConfig
import ir.thepoo7an.chand.network.traffic.NetworkFailureReason
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCallRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCounterRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerReadResult
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerSchema
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStore
import ir.thepoo7an.chand.network.traffic.ledger.TrafficOperationRecord
import ir.thepoo7an.chand.network.traffic.ledger.StrictDirectoryListing
import ir.thepoo7an.chand.network.traffic.ledger.listDirectoryStrictly
import ir.thepoo7an.chand.util.AppLog
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Builds the shareable diagnostics archive from the on-device ledger.
 *
 * **Read-only towards the ledger.** It reads through [TrafficLedgerStore], i.e. under the same lock the
 * writer takes, so an export can never see half a batch and can never disturb recording. The shards are
 * copied into an archive; they are not moved, rewritten or deleted.
 *
 * **Nothing is guessed.** Records that do not decode are left out of `traffic-ledger.jsonl` and counted in
 * `summary.json`; sequence holes are reported as `recordsLost`, which is "records the shards prove are
 * missing", not "records that failed to write". The in-memory counters travel in `traffic-stats.json` with
 * their own caveat, because they describe the running process only.
 *
 * **Two different "less than everything", never confused.** The size budget may leave days (or the tail of
 * a day) out of the file - that is a choice this class made and names in the summary. A shard the filesystem
 * refuses is not a choice: it makes the report a **lower bound**, so `manifest.json` and `summary.json` say
 * `readIncomplete` and list the shards, and the screen says it before the user shares anything. `recordsLost`
 * is computed over the whole readable ledger in both cases, so neither truncation nor a retry can change it.
 *
 * **Bounded.** `traffic-ledger.jsonl` stops at [maxJsonlBytes]; the oldest days are dropped first (or cut
 * inside a day) and named in the summary, so a report never grows without limit.
 *
 * **Failures are reported, not swallowed and not faked:** an unreadable ledger or an archive that cannot be
 * written returns [TrafficReportResult.Failure], and the temporary file is deleted on every path.
 */
class TrafficReportBuilder(
    private val context: Context,
    private val source: TrafficLedgerSource = TrafficLedgerSource.Store(
        TrafficLedgerStore(
            directoryProvider = {
                File(context.applicationContext.filesDir, TrafficLedgerPolicy.DIRECTORY_NAME)
            }
        )
    ),
    private val outputDirectory: File = File(context.applicationContext.cacheDir, TrafficReportFiles.DIRECTORY),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val appVersionName: String = BuildConfig.VERSION_NAME,
    private val appVersionCode: Int = BuildConfig.VERSION_CODE,
    private val statsProvider: () -> TrafficLedgerStats = { TrafficLedger.stats.value },
    private val recordingProvider: () -> Boolean = { TrafficLedger.isRecording },
    private val maxJsonlBytes: Long = TrafficReportFiles.MAX_JSONL_BYTES
) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * What the settings screen shows: durable facts from the shards plus this process's counters.
     *
     * Never throws: a filesystem that refuses to be read yields a status that says so
     * ([TrafficDiagnosticsStatus.readIncomplete]) rather than breaking the screen that is supposed to explain
     * what went wrong - and rather than showing a full ledger as an empty one.
     */
    suspend fun status(): TrafficDiagnosticsStatus = withContext(Dispatchers.IO) {
        try {
            val read = source.read()
            val shards = source.shards()
            val timestamps = read.records.map { it.timestampMillis }
            TrafficDiagnosticsStatus(
                recording = recordingProvider(),
                ledgerEnabled = TrafficLedgerPolicy.ENABLED,
                records = read.records.size,
                shards = shards.size,
                bytes = shards.sumOf { shard -> runCatching { shard.length() }.getOrDefault(0L) },
                oldestMillis = timestamps.minOrNull(),
                newestMillis = timestamps.maxOrNull(),
                recordsLost = lostRecords(read.records),
                malformedLines = read.malformedLines,
                unsupportedRecords = read.unsupportedRecords,
                duplicateLines = read.duplicateLines,
                unreadableShards = read.unreadableShards,
                sessions = read.records.map { it.sessionId }.distinct().size,
                stats = statsProvider()
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w("Could not read the traffic diagnostics status", t)
            TrafficDiagnosticsStatus(
                recording = recordingProvider(),
                ledgerEnabled = TrafficLedgerPolicy.ENABLED,
                records = 0,
                shards = 0,
                bytes = 0L,
                oldestMillis = null,
                newestMillis = null,
                recordsLost = 0,
                malformedLines = 0,
                unsupportedRecords = 0,
                duplicateLines = 0,
                // The read itself failed, which is not the same as an empty ledger: name it as unreadable
                // so the screen cannot render "0 records" as if nothing had ever been recorded.
                unreadableShards = listOf(TrafficLedgerStore.UNREADABLE_DIRECTORY),
                sessions = 0,
                stats = statsProvider()
            )
        }
    }

    /** Builds the archive and returns its file, or the reason there is none. Never throws. */
    suspend fun buildReport(): TrafficReportResult = withContext(Dispatchers.IO) {
        val nowMillis = clock()
        val read = try {
            source.read()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w("Could not read the ledger for a report", t)
            return@withContext TrafficReportResult.Failure(TrafficReportResult.Reason.READ_FAILED, t)
        }

        val temporary = File(outputDirectory, "${TrafficReportFiles.FILE_PREFIX}$nowMillis.zip.tmp")
        val target = File(outputDirectory, "${TrafficReportFiles.FILE_PREFIX}$nowMillis.zip")
        try {
            if (!outputDirectory.exists() && !outputDirectory.mkdirs() && !outputDirectory.isDirectory) {
                return@withContext TrafficReportResult.Failure(TrafficReportResult.Reason.WRITE_FAILED)
            }

            val selection = selectRecords(read.records, maxJsonlBytes)
            val included = selection.records
            val summary = summaryFile(read, included, nowMillis, selection)
            val manifest = manifestFile(read, included, nowMillis, selection)
            val snapshot = TrafficStatsSnapshot.of(
                context = context,
                stats = statsProvider(),
                recorderRunning = recordingProvider(),
                nowMillis = nowMillis
            )

            ZipOutputStream(BufferedOutputStream(FileOutputStream(temporary))).use { zip ->
                zip.put("manifest.json", json.encodeToString(TrafficReportManifest.serializer(), manifest))
                zip.put("traffic-ledger.jsonl", selection.jsonl)
                zip.put("calls.csv", callRowsCsv(included))
                zip.put("traffic-stats.json", json.encodeToString(TrafficStatsSnapshot.serializer(), snapshot))
                zip.put("summary.json", json.encodeToString(TrafficReportSummaryFile.serializer(), summary))
                zip.put("README.txt", TrafficReportFiles.README)
            }

            if (!temporary.renameTo(target)) {
                temporary.delete()
                AppLog.w("Could not move the traffic report into place")
                return@withContext TrafficReportResult.Failure(TrafficReportResult.Reason.WRITE_FAILED)
            }
            pruneOldReports(keep = target)
            TrafficReportResult.Success(
                TrafficReportSummary(
                    file = target,
                    bytes = target.length(),
                    records = included.size,
                    fromMillis = included.minOfOrNull { it.timestampMillis },
                    toMillis = included.maxOfOrNull { it.timestampMillis },
                    shards = included.map { TrafficLedgerPolicy.shardName(it.timestampMillis) }.distinct().size,
                    truncated = selection.truncated,
                    droppedShards = selection.droppedShards,
                    partiallyIncludedShards = selection.partiallyIncludedShards,
                    readIncomplete = read.isIncomplete
                )
            )
        } catch (ce: CancellationException) {
            temporary.delete()
            throw ce
        } catch (t: Throwable) {
            // A half-written archive is worse than none: it looks complete to whoever receives it.
            temporary.delete()
            AppLog.w("Could not build the traffic report", t)
            TrafficReportResult.Failure(TrafficReportResult.Reason.WRITE_FAILED, t)
        }
    }

    /**
     * Forgets the local ledger and every generated report. Returns `true` only when both are **verified**
     * gone by re-listing them; a file the filesystem keeps turns this into `false`, because a deletion the
     * user cannot trust is worse than a deletion that reports its own failure.
     *
     * The ledger is deleted through the store (under its lock, so a deletion cannot split a batch); the
     * generated archives are only ever written by this class, so they are removed directly. The running
     * recorder's in-memory counters are untouched - they describe what this process already did.
     */
    suspend fun deleteLocalData(): Boolean = withContext(Dispatchers.IO) {
        try {
            // The ledger answers for itself, under its own lock, and only says `true` when it verified that no
            // shard is left. Nothing here trusts a request or a best-effort listing.
            val ledgerCleared = source.deleteAllVerified()
            val reportsCleared = deleteReportsVerified()
            if (!ledgerCleared || !reportsCleared) {
                AppLog.w("Traffic data deletion could not be verified as complete")
            }
            ledgerCleared && reportsCleared
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w("Could not delete the local traffic data", t)
            false
        }
    }

    /**
     * Deletes the generated archives and verifies the directory is empty, or proves it is not there at all.
     *
     * A listing that fails - the directory cannot be read, or something that is not a directory occupies its
     * path - is neither "empty" nor "absent": it is "unknown", and unknown is returned as `false`.
     */
    private fun deleteReportsVerified(): Boolean {
        val before = listDirectoryStrictly(outputDirectory)
        return when (before) {
            StrictDirectoryListing.Absent -> true
            is StrictDirectoryListing.Failed -> {
                AppLog.w("Traffic report deletion: the directory cannot be inspected", before.cause)
                false
            }
            is StrictDirectoryListing.Present -> {
                before.files.forEach { file ->
                    runCatching { file.delete() }.onFailure {
                        AppLog.w("Could not delete ${file.name}", it)
                    }
                }
                listDirectoryStrictly(outputDirectory).isProvenEmpty
            }
        }
    }

    // ----------------------------------------------------------------------------------- internals

    /**
     * What [selectRecords] decided to include, and what it had to leave out to stay inside the budget.
     *
     * [droppedShards] and [partiallyIncludedShards] are disjoint on purpose: a day whose records are all
     * here (or all gone) is not the same fact as a day whose newest records are here and whose oldest are
     * not, and a summary that calls both "dropped" would overstate what is missing.
     */
    private class Selection(
        val records: List<TrafficLedgerRecord>,
        val jsonl: ByteArray,
        /** Days with no record in the file at all. */
        val droppedShards: List<String>,
        /** Days with some records in the file and some left out. */
        val partiallyIncludedShards: List<String>,
        val truncated: Boolean
    )

    /**
     * Picks the records for `traffic-ledger.jsonl`, newest first, up to [budget] bytes.
     *
     * A whole day is taken when it fits. When it does not, the newest records of that day are taken until
     * the budget is spent and the rest of the day is reported as dropped - the recent past is what a report
     * is about, and a hard cap is what keeps a shareable file shareable.
     */
    private fun selectRecords(records: List<TrafficLedgerRecord>, budget: Long): Selection {
        val byShard = records.groupBy { TrafficLedgerPolicy.shardName(it.timestampMillis) }
        val included = mutableListOf<TrafficLedgerRecord>()
        val dropped = mutableListOf<String>()
        val partial = mutableListOf<String>()
        var used = 0L
        var truncated = false

        for (shard in byShard.keys.sortedDescending()) {
            val day = byShard.getValue(shard)
            val dayBytes = day.sumOf { lineSize(it) }
            if (used + dayBytes <= budget) {
                included += day
                used += dayBytes
                continue
            }
            // The day does not fit whole: take its newest records while the budget lasts, then stop. What
            // was taken decides what this day is called - "partly here" or "not here at all".
            var taken = 0
            for (record in day.sortedByDescending { it.timestampMillis }) {
                val size = lineSize(record)
                if (used + size > budget) break
                included += record
                used += size
                taken++
            }
            truncated = true
            if (taken == 0) dropped += shard else partial += shard
        }

        included.sortWith(compareBy({ it.timestampMillis }, { it.sessionId }, { it.seq }))
        val jsonl = buildString {
            included.forEach { record ->
                append(TrafficLedgerSchema.encode(record))
                append('\n')
            }
        }.toByteArray(Charsets.UTF_8)
        return Selection(included, jsonl, dropped.sorted(), partial.sorted(), truncated)
    }

    private fun lineSize(record: TrafficLedgerRecord): Long =
        TrafficLedgerSchema.encode(record).toByteArray(Charsets.UTF_8).size + 1L

    private fun manifestFile(
        read: TrafficLedgerReadResult,
        records: List<TrafficLedgerRecord>,
        nowMillis: Long,
        selection: Selection
    ) = TrafficReportManifest(
        reportVersion = TrafficReportFiles.REPORT_VERSION,
        generatedAtMillis = nowMillis,
        appVersionName = appVersionName,
        appVersionCode = appVersionCode,
        applicationId = context.applicationContext.packageName,
        ledgerSchemaVersion = TrafficLedgerSchema.CURRENT_VERSION,
        ledgerRetentionDays = TrafficLedgerPolicy.RETENTION_DAYS,
        ledgerMaxTotalBytes = TrafficLedgerPolicy.MAX_TOTAL_BYTES,
        coverageFromMillis = records.minOfOrNull { it.timestampMillis },
        coverageToMillis = records.maxOfOrNull { it.timestampMillis },
        recordCount = records.size,
        truncated = selection.truncated,
        readIncomplete = read.isIncomplete,
        unreadableShards = read.unreadableShards,
        recordsLost = lostRecords(read.records)
    )

    private fun summaryFile(
        read: TrafficLedgerReadResult,
        records: List<TrafficLedgerRecord>,
        nowMillis: Long,
        selection: Selection
    ): TrafficReportSummaryFile {
        val calls = records.filterIsInstance<TrafficCallRecord>()
        val operations = records.filterIsInstance<TrafficOperationRecord>()
        val counters = records.filterIsInstance<TrafficCounterRecord>()

        val origins = linkedSetOf<String?>()
        origins += calls.map { it.origin?.name }
        origins += operations.map { it.origin?.name }
        origins += counters.map { it.origin?.name }
        val byOrigin = origins.map { origin ->
            val originCalls = calls.filter { it.origin?.name == origin }
            TrafficReportSummaryFile.OriginRow(
                origin = origin,
                calls = originCalls.size,
                encodedBodyBytes = originCalls.sumOf { it.encodedBodyBytes },
                decodedBodyBytes = originCalls.sumOf { it.decodedBodyBytes },
                operations = operations.count { it.origin?.name == origin },
                counterEvents = counters.filter { it.origin?.name == origin }
                    .sumOf { it.value.toLong() }
                    .toInt()
            )
        }

        val byProvider = calls.groupBy { it.providerId }
            .map { (provider, group) ->
                TrafficReportSummaryFile.ProviderRow(
                    providerId = provider,
                    calls = group.size,
                    encodedBodyBytes = group.sumOf { it.encodedBodyBytes },
                    decodedBodyBytes = group.sumOf { it.decodedBodyBytes }
                )
            }
            .sortedWith(compareByDescending<TrafficReportSummaryFile.ProviderRow> { it.calls }
                .thenBy { it.providerId })

        val failureRows = calls
            .filter { it.failureReason != NetworkFailureReason.NONE }
            .groupBy { it.failureReason }
            .map { (reason, group) -> TrafficReportSummaryFile.FailureRow(reason = reason.name, calls = group.size) }
            .sortedByDescending { it.calls }

        val counterRows = counters.groupBy { it.counter.name to it.origin?.name }
            .map { (key, group) ->
                TrafficReportSummaryFile.CounterRow(
                    counter = key.first,
                    origin = key.second,
                    events = group.sumOf { it.value.toLong() }.toInt()
                )
            }
            .sortedWith(compareBy({ it.counter }, { it.origin ?: "" }))

        return TrafficReportSummaryFile(
            reportVersion = TrafficReportFiles.REPORT_VERSION,
            generatedAtMillis = nowMillis,
            counts = TrafficReportSummaryFile.Counts(
                records = records.size,
                calls = calls.size,
                operations = operations.size,
                counters = counters.size,
                callsWithOrigin = calls.count { it.origin != null },
                callsWithoutOrigin = calls.count { it.origin == null },
                callsWithOperation = calls.count { it.operationId != null },
                callsWithoutOperation = calls.count { it.operationId == null },
                retriedCalls = calls.count { it.attempt > 1 },
                redirectHops = calls.sumOf { it.redirectHops }
            ),
            bytes = TrafficReportSummaryFile.Bytes(
                encodedBodyBytes = calls.sumOf { it.encodedBodyBytes },
                decodedBodyBytes = calls.sumOf { it.decodedBodyBytes },
                operationEncodedBodyBytes = operations.sumOf { it.encodedBodyBytes },
                operationDecodedBodyBytes = operations.sumOf { it.decodedBodyBytes }
            ),
            byOrigin = byOrigin,
            byProvider = byProvider,
            failures = failureRows,
            counters = counterRows,
            integrity = TrafficReportSummaryFile.Integrity(
                malformedLinesExcluded = read.malformedLines,
                unsupportedRecordsExcluded = read.unsupportedRecords,
                duplicateLinesExcluded = read.duplicateLines,
                // Holes are counted over everything the ledger could read, never over the exported
                // subset: the size budget is this file's business, and a record left out for size is not
                // a record the ledger lost.
                recordsLost = lostRecords(read.records),
                sessions = records.map { it.sessionId }.distinct().size,
                shardsIncluded = records.map { TrafficLedgerPolicy.shardName(it.timestampMillis) }.distinct().size,
                shardsFullyExcludedForSize = selection.droppedShards,
                shardsPartiallyIncludedForSize = selection.partiallyIncludedShards,
                truncated = selection.truncated,
                readIncomplete = read.isIncomplete,
                unreadableShards = read.unreadableShards
            ),
            limitations = TrafficReportFiles.LIMITATIONS
        )
    }

    /**
     * Sequence holes across the sessions the shards still hold.
     *
     * A `seq` is taken before a record is queued, so every record that was dropped (queue full), refused
     * (size cap) or lost to a failed write leaves a number behind and nothing else. Summing the holes gives
     * the number of lost records; it cannot give their cause, and this function does not pretend to.
     */
    private fun lostRecords(records: List<TrafficLedgerRecord>): Int =
        records.groupBy { it.sessionId }.values.sumOf { session ->
            val lowest = session.minOf { it.seq }
            val highest = session.maxOf { it.seq }
            val span = highest - lowest + 1L
            (span - session.map { it.seq }.distinct().size.toLong()).coerceAtLeast(0L).toInt()
        }

    /** Keeps the newest [TrafficReportFiles.KEEP_REPORTS] archives; a stale `.tmp` is always removed. */
    private fun pruneOldReports(keep: File) {
        val files = outputDirectory.listFiles()?.sortedBy { it.name }.orEmpty()
        files.filter { it.name.endsWith(".tmp") }.forEach { it.delete() }
        val archives = files.filter { it.isFile && it.name.endsWith(".zip") && it != keep }
        val surplus = (archives.size + 1) - TrafficReportFiles.KEEP_REPORTS
        if (surplus <= 0) return
        archives.take(surplus).forEach { it.delete() }
    }

    private fun ZipOutputStream.put(name: String, text: String) =
        put(name, text.toByteArray(Charsets.UTF_8))

    private fun ZipOutputStream.put(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    internal companion object {
        /** The exact set of entries an archive holds; the tests assert against this list. */
        val ENTRY_NAMES = listOf(
            "manifest.json", "traffic-ledger.jsonl", "calls.csv", "traffic-stats.json", "summary.json",
            "README.txt"
        )

        /**
         * The same call rows as `traffic-ledger.jsonl`, flattened for a spreadsheet.
         *
         * The JSONL is the record of authority; this file exists because a 3,000-line JSONL is not something
         * a person opens. Columns are fixed and named in the header, one row per call, values escaped by the
         * usual CSV rule (quote when the value contains a comma, a quote or a newline). Times are epoch
         * milliseconds plus the UTC day shard, so no date parsing is needed to sort.
         */
        internal fun callRowsCsv(records: List<TrafficLedgerRecord>): String {
            val header = "timestampMillis,shard,host,route,method,statusCode,attempt,redirectHops,outcome," +
                "failureReason,failureClass,encodedBodyBytes,decodedBodyBytes,durationMillis,origin," +
                "providerId,operationId"
            val rows = records.mapNotNull { record ->
                val call = record as? TrafficCallRecord ?: return@mapNotNull null
                listOf(
                    call.timestampMillis.toString(),
                    TrafficLedgerPolicy.shardName(call.timestampMillis),
                    call.host,
                    call.route,
                    call.method,
                    call.statusCode?.toString().orEmpty(),
                    call.attempt.toString(),
                    call.redirectHops.toString(),
                    call.outcome.name,
                    call.failureReason.name,
                    call.failureClass.orEmpty(),
                    call.encodedBodyBytes.toString(),
                    call.decodedBodyBytes.toString(),
                    call.durationMillis.toString(),
                    call.origin?.name.orEmpty(),
                    call.providerId,
                    call.operationId?.toString().orEmpty()
                ).joinToString(",") { csvField(it) }
            }
            return (listOf(header) + rows).joinToString("\n") + "\n"
        }

        /** Quotes a field only when it needs it; a route with a comma is the case that matters. */
        private fun csvField(raw: String): String =
            if (raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + raw.replace("\"", "\"\"") + "\""
            } else {
                raw
            }
    }
}
