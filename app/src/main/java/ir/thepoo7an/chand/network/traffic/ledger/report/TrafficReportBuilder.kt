package ir.thepoo7an.chand.network.traffic.ledger.report

import android.content.Context
import ir.thepoo7an.chand.BuildConfig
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
 * **Bounded.** `traffic-ledger.jsonl` stops at [maxJsonlBytes]; the oldest days are dropped first and named
 * in the summary, so a report never grows without limit.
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
     * Never throws: a filesystem that refuses to be read yields an empty status rather than breaking the
     * screen that is supposed to explain what went wrong.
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
            val manifest = manifestFile(included, nowMillis, selection.truncated)
            val snapshot = TrafficStatsSnapshot.of(
                context = context,
                stats = statsProvider(),
                recorderRunning = recordingProvider(),
                nowMillis = nowMillis
            )

            ZipOutputStream(BufferedOutputStream(FileOutputStream(temporary))).use { zip ->
                zip.put("manifest.json", json.encodeToString(TrafficReportManifest.serializer(), manifest))
                zip.put("traffic-ledger.jsonl", selection.jsonl)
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
                    droppedShards = selection.droppedShards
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
     * Forgets the local ledger and every generated report. Returns `true` when nothing remains.
     *
     * The ledger is deleted through the store (under its lock, so a deletion cannot split a batch); the
     * generated archives are only ever written by this class, so they are removed directly. The running
     * recorder's in-memory counters are untouched - they describe what this process already did.
     */
    suspend fun deleteLocalData(): Boolean = withContext(Dispatchers.IO) {
        try {
            source.deleteAll()
            outputDirectory.listFiles()?.forEach { it.delete() }
            outputDirectory.listFiles().isNullOrEmpty()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w("Could not delete the local traffic data", t)
            false
        }
    }

    // ----------------------------------------------------------------------------------- internals

    /** What [selectRecords] decided to include, and what it had to leave out to stay inside the budget. */
    private class Selection(
        val records: List<TrafficLedgerRecord>,
        val jsonl: ByteArray,
        val droppedShards: List<String>,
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
            // The day does not fit: take its newest records while the budget lasts, then stop.
            for (record in day.sortedByDescending { it.timestampMillis }) {
                val size = lineSize(record)
                if (used + size > budget) break
                included += record
                used += size
                truncated = true
            }
            dropped += shard
            truncated = true
        }

        included.sortWith(compareBy({ it.timestampMillis }, { it.sessionId }, { it.seq }))
        val jsonl = buildString {
            included.forEach { record ->
                append(TrafficLedgerSchema.encode(record))
                append('\n')
            }
        }.toByteArray(Charsets.UTF_8)
        return Selection(included, jsonl, dropped.sorted(), truncated)
    }

    private fun lineSize(record: TrafficLedgerRecord): Long =
        TrafficLedgerSchema.encode(record).toByteArray(Charsets.UTF_8).size + 1L

    private fun manifestFile(
        records: List<TrafficLedgerRecord>,
        nowMillis: Long,
        truncated: Boolean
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
        truncated = truncated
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
            counters = counterRows,
            integrity = TrafficReportSummaryFile.Integrity(
                malformedLinesExcluded = read.malformedLines,
                unsupportedRecordsExcluded = read.unsupportedRecords,
                duplicateLinesExcluded = read.duplicateLines,
                recordsLost = lostRecords(records),
                sessions = records.map { it.sessionId }.distinct().size,
                shardsIncluded = records.map { TrafficLedgerPolicy.shardName(it.timestampMillis) }.distinct().size,
                shardsDroppedForSize = selection.droppedShards,
                truncated = selection.truncated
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
            "manifest.json", "traffic-ledger.jsonl", "traffic-stats.json", "summary.json", "README.txt"
        )
    }
}
