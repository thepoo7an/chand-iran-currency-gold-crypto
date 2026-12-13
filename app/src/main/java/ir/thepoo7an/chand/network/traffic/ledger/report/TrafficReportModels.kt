package ir.thepoo7an.chand.network.traffic.ledger.report

import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import java.io.File
import kotlinx.serialization.Serializable

/**
 * What the settings screen shows about the ledger, before anyone shares anything.
 *
 * It mixes two kinds of fact on purpose, and labels them:
 * - **Durable** (read from the shards): how many records exist, the covered window, how many shards, how
 *   many bytes, and the sequence holes that prove a record was lost at some point.
 * - **Process-local** (the in-memory [stats]): write failures, queue-full drops, size-cap drops. These reset
 *   with the process, so [recordsLost] and [stats] must never be presented as the same number.
 */
data class TrafficDiagnosticsStatus(
    val recording: Boolean,
    val ledgerEnabled: Boolean,
    /** Valid, de-duplicated records the shards hold right now. */
    val records: Int,
    val shards: Int,
    val bytes: Long,
    /** Oldest and newest record, or `null` when the ledger is empty. */
    val oldestMillis: Long?,
    val newestMillis: Long?,
    /**
     * Sequence holes across every session the shards still hold: records that were dropped (queue full),
     * refused (size cap) or lost to a failed write. The only durable evidence of loss, and the reason it is
     * reported as a total rather than a cause.
     */
    val recordsLost: Int,
    val malformedLines: Int,
    val unsupportedRecords: Int,
    val duplicateLines: Int,
    val sessions: Int,
    /** The running process's counters; zeros while the app was just started. */
    val stats: TrafficLedgerStats
) {
    val hasRecords: Boolean get() = records > 0

    /** True when the in-memory counters show something worth mentioning. */
    val hasProcessFailures: Boolean
        get() = stats.failedWrites > 0L || stats.droppedQueueFull > 0L || stats.droppedSizeCap > 0L
}

/** What one export produced, for the screen and for the log. */
data class TrafficReportSummary(
    val file: File,
    val bytes: Long,
    val records: Int,
    val fromMillis: Long?,
    val toMillis: Long?,
    val shards: Int,
    /** True when the oldest days were left out to keep the report small; [droppedShards] names them. */
    val truncated: Boolean,
    val droppedShards: List<String>
)

/** The outcome of an export: a file to share, or a reason why there is none. */
sealed interface TrafficReportResult {
    data class Success(val summary: TrafficReportSummary) : TrafficReportResult

    data class Failure(val reason: Reason, val cause: Throwable? = null) : TrafficReportResult

    enum class Reason {
        /** The ledger could not be read, so nothing could be summarised honestly. */
        READ_FAILED,

        /** The report directory could not be created, or the archive could not be written. */
        WRITE_FAILED
    }
}

// ---------------------------------------------------------------------------------------------------
// The JSON files inside the archive. Field names are the contract: docs/traffic-ledger-report.md
// documents them, and a reader must be able to understand a report without this code.

/** `manifest.json`: what produced the archive and what it covers. */
@Serializable
data class TrafficReportManifest(
    val reportVersion: Int,
    val generatedAtMillis: Long,
    val appVersionName: String,
    val appVersionCode: Int,
    val applicationId: String,
    val ledgerSchemaVersion: Int,
    val ledgerRetentionDays: Int,
    val ledgerMaxTotalBytes: Long,
    /** Coverage of the records actually included, not of the retention window. */
    val coverageFromMillis: Long?,
    val coverageToMillis: Long?,
    val recordCount: Int,
    val truncated: Boolean
)

/** `summary.json`: the numbers, per category, plus everything that limits them. */
@Serializable
data class TrafficReportSummaryFile(
    val reportVersion: Int,
    val generatedAtMillis: Long,
    val counts: Counts,
    val bytes: Bytes,
    val byOrigin: List<OriginRow>,
    val byProvider: List<ProviderRow>,
    val counters: List<CounterRow>,
    val integrity: Integrity,
    val limitations: List<String>
) {
    /** The three categories are counted separately and never added together. */
    @Serializable
    data class Counts(
        val records: Int,
        val calls: Int,
        val operations: Int,
        val counters: Int,
        val callsWithOrigin: Int,
        val callsWithoutOrigin: Int,
        val callsWithOperation: Int,
        val callsWithoutOperation: Int,
        val retriedCalls: Int,
        val redirectHops: Int
    )

    /**
     * Two separate measurements, never summed: [encodedBodyBytes] is what OkHttp read off the connection
     * before gzip removal, [decodedBodyBytes] is what the app read after decompression. Neither is "network
     * usage" - see [limitations].
     */
    @Serializable
    data class Bytes(
        val encodedBodyBytes: Long,
        val decodedBodyBytes: Long,
        /** Operation records are aggregates of *linked* calls; they are reported, never added to the above. */
        val operationEncodedBodyBytes: Long,
        val operationDecodedBodyBytes: Long
    )

    @Serializable
    data class OriginRow(
        /** `null` means nothing in scope declared an origin. It is a value, not a hole. */
        val origin: String?,
        val calls: Int,
        val encodedBodyBytes: Long,
        val decodedBodyBytes: Long,
        val operations: Int,
        val counterEvents: Int
    )

    @Serializable
    data class ProviderRow(
        val providerId: String,
        val calls: Int,
        val encodedBodyBytes: Long,
        val decodedBodyBytes: Long
    )

    @Serializable
    data class CounterRow(val counter: String, val origin: String?, val events: Int)

    @Serializable
    data class Integrity(
        val malformedLinesExcluded: Int,
        val unsupportedRecordsExcluded: Int,
        val duplicateLinesExcluded: Int,
        /** Sequence holes: records the shards prove are missing, cause unknown by construction. */
        val recordsLost: Int,
        val sessions: Int,
        val shardsIncluded: Int,
        val shardsDroppedForSize: List<String>,
        val truncated: Boolean
    )
}
