package ir.thepoo7an.chand.network.traffic.ledger

import ir.thepoo7an.chand.network.traffic.BodyReadState
import ir.thepoo7an.chand.network.traffic.NetworkFailureReason
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOperationOutcome
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * One line of the on-device traffic ledger, permanently typed by what it measures.
 *
 * The three categories are three **types**, not three values of one "metric" field, because they are not
 * interchangeable: a call moved bytes over one connection, an operation is an app decision that may have
 * made a dozen calls or none, and a counter is a decision that moved no bytes at all. Nothing in this schema
 * adds a call to an operation or an operation to a counter - a reader that wants daily totals has to say
 * which of the three it is totalling.
 *
 * Every record carries its own schema version ([v]), the id of the process run that wrote it ([sessionId])
 * and its position in that run ([seq]). The pair `(sessionId, seq)` is the record's identity: it survives a
 * restart (a new run starts a new session) and it is what makes a replayed or repeated write harmless.
 *
 * There is deliberately nothing here that could hold a payload: no URL, no query string, no header, no
 * cookie, no token, no body. Privacy is a property of the type, not of a filter that has to remember to run.
 */
@Serializable
sealed class TrafficLedgerRecord {
    /** On-disk schema version of this record (see [TrafficLedgerSchema.CURRENT_VERSION]). */
    abstract val v: Int

    /** The process run that wrote the record; see [TrafficLedgerRecorder]. */
    abstract val sessionId: Long

    /** Position inside the run. With [sessionId] it identifies the record. */
    abstract val seq: Long

    /** When the thing being recorded started, in epoch millis: the sharding and sorting key. */
    abstract val timestampMillis: Long

    /** Identity of the record across restarts, used to ignore a duplicate line. */
    val recordId: String get() = "$sessionId-$seq"
}

/** One HTTP call, exactly as S0 measured it. */
@Serializable
@SerialName("call")
data class TrafficCallRecord(
    override val v: Int = TrafficLedgerSchema.CURRENT_VERSION,
    override val sessionId: Long,
    override val seq: Long,
    override val timestampMillis: Long,
    /** Who asked; `null` when nothing in scope declared an origin. Kept as null, never guessed. */
    val origin: TrafficOrigin?,
    /** The logical operation this call served, when it had one: calls and operations stay separate. */
    val operationId: Long?,
    val providerId: String,
    val host: String,
    /** Path only; sanitised again at this boundary (see [TrafficLedgerPrivacy]). */
    val route: String,
    val method: String,
    val statusCode: Int?,
    val attempt: Int,
    /** Redirect legs inside *this* call; they are not separate calls and not separate samples. */
    val redirectHops: Int,
    /** Bytes off the connection, before gzip removal. Not "network usage" (see S0). */
    val encodedBodyBytes: Long,
    /** Bytes the application actually read, after decompression. Never summed with the above. */
    val decodedBodyBytes: Long,
    val durationMillis: Long,
    val outcome: NetworkTrafficOutcome,
    val bodyState: BodyReadState,
    /**
     * Why the call failed, in a family a reader can act on (schema 2). `NONE` when the call did not fail.
     * A family and not a message: an IOException's text can carry a host, a path or a header value.
     */
    val failureReason: NetworkFailureReason = NetworkFailureReason.NONE,
    /** Simple name of the exception class (schema 2), for when the family is too coarse. Never its message. */
    val failureClass: String? = null
) : TrafficLedgerRecord()

/** One logical operation (a market cycle, a chart load, a widget sync…), as S1 measured it. */
@Serializable
@SerialName("operation")
data class TrafficOperationRecord(
    override val v: Int = TrafficLedgerSchema.CURRENT_VERSION,
    override val sessionId: Long,
    override val seq: Long,
    override val timestampMillis: Long,
    val operationId: Long,
    val operationKind: TrafficOperationKind,
    val origin: TrafficOrigin?,
    val outcome: TrafficOperationOutcome,
    val durationMillis: Long,
    /** Calls that carried this operation's id - linked calls, never an estimate. */
    val callCount: Int,
    val redirectHops: Int,
    val encodedBodyBytes: Long,
    val decodedBodyBytes: Long
) : TrafficLedgerRecord()

/** One app-level decision that moved no bytes (a cache hit, a skipped widget sync…). */
@Serializable
@SerialName("counter")
data class TrafficCounterRecord(
    override val v: Int = TrafficLedgerSchema.CURRENT_VERSION,
    override val sessionId: Long,
    override val seq: Long,
    override val timestampMillis: Long,
    val counter: TrafficCounter,
    val origin: TrafficOrigin?,
    /** This ledger stores one point event per counter occurrence; the value is explicit so a daily sum is a sum. */
    val value: Int = 1
) : TrafficLedgerRecord()

/** How one line of the ledger was understood. */
sealed interface TrafficLedgerLine {
    data class Record(val record: TrafficLedgerRecord) : TrafficLedgerLine

    /** A well-formed line from a schema this build does not know (newer, or older than any migration). */
    data class Unsupported(val version: Int) : TrafficLedgerLine

    /** Not JSON, not an object, or not a record: counted and skipped, never fatal. */
    data object Malformed : TrafficLedgerLine
}

/**
 * The on-disk format: one JSON object per line, versioned per line.
 *
 * A line is self-describing, so a file that mixes versions (an app updated mid-day) is readable and a
 * truncated last line - the only thing an interrupted append can leave - costs one record instead of the
 * whole file. Both properties are why this is JSONL and not one JSON array.
 */
object TrafficLedgerSchema {

    /**
     * The only version this build writes. A bump must come with an entry in [TrafficLedgerMigrations].
     *
     * 1 - first production schema.
     * 2 - a failed call says *why*: `failureReason` (a family such as `UNKNOWN_HOST`, `READ_TIMEOUT`, `TLS`)
     *     and `failureClass` (the exception's simple name). Both are optional, so a version-1 line still
     *     reads: it simply carries no reason.
     */
    const val CURRENT_VERSION = 2

    /** Discriminator field of the sealed hierarchy: `"call"`, `"operation"`, `"counter"`. */
    const val KIND_FIELD = "kind"

    val json: Json = Json {
        classDiscriminator = KIND_FIELD
        // Every field is written, including the version and the nulls: a line must be readable without
        // guessing what a missing field meant.
        encodeDefaults = true
        explicitNulls = true
        // A record written by a newer build may carry fields this build does not know; that is not an error.
        ignoreUnknownKeys = true
    }

    /** Parses one line; never throws. */
    fun decode(line: String): TrafficLedgerLine {
        val element = try {
            json.parseToJsonElement(line)
        } catch (_: Throwable) {
            return TrafficLedgerLine.Malformed
        }
        val obj = element as? JsonObject ?: return TrafficLedgerLine.Malformed
        val version = (obj["v"] as? JsonPrimitive)?.intOrNull ?: return TrafficLedgerLine.Malformed
        val decoded = try {
            if (version == CURRENT_VERSION) {
                json.decodeFromJsonElement(TrafficLedgerRecord.serializer(), obj)
            } else {
                TrafficLedgerMigrations.migrate(version, obj)
            }
        } catch (_: Throwable) {
            return TrafficLedgerLine.Malformed
        }
        return when {
            decoded != null -> TrafficLedgerLine.Record(decoded)
            // A version this build knows but a line it cannot understand is a *torn* line, not a foreign
            // one: reporting it as "unknown version" would hide a corrupt record behind a version number.
            version in 1..CURRENT_VERSION -> TrafficLedgerLine.Malformed
            else -> TrafficLedgerLine.Unsupported(version)
        }
    }

    /** Encodes one record as a single line, without its newline. */
    fun encode(record: TrafficLedgerRecord): String =
        json.encodeToString(TrafficLedgerRecord.serializer(), record)
}

/**
 * The explicit conversion table between on-disk versions.
 *
 * Version 1 to 2 only *added* two optional fields (`failureReason`, `failureClass`), so the lift is a
 * stamping of the new version over a line that already decodes - it is here, explicitly, because the rule is
 * that a bump comes with an entry, not because the shape changed. A version this build cannot read returns
 * `null`, which [TrafficLedgerSchema.decode] reports as [TrafficLedgerLine.Unsupported] and the reader
 * counts; it is never silently reinterpreted, and a record from the future is never guessed at.
 */
object TrafficLedgerMigrations {

    /** Lifts a line written by [fromVersion] to [TrafficLedgerSchema.CURRENT_VERSION], or null if it cannot. */
    fun migrate(fromVersion: Int, element: JsonObject): TrafficLedgerRecord? = when (fromVersion) {
        // Version 1 -> 2 only added two optional fields, so the same line decodes with the new defaults;
        // stamping the current version on it keeps a re-read consistent with what the build now writes.
        1 -> runCatching {
            val lifted = element + ("v" to JsonPrimitive(TrafficLedgerSchema.CURRENT_VERSION))
            TrafficLedgerSchema.json.decodeFromJsonElement(
                TrafficLedgerRecord.serializer(),
                JsonObject(lifted)
            )
        }.getOrNull()
        // Nothing below 1 exists, and anything above the current version is from the future.
        else -> null
    }
}

/**
 * The retention and volume policy, in one place so it can be read, argued about and changed.
 *
 * **Seven days.** The ledger is a diagnostic record of *why* the app made a request, and every question it
 * answers ("did the widget poll while offline?", "how many calls did last night's alert checks cost?") is
 * about the recent past. A week is long enough to see a weekend, a release and a battery complaint, and it
 * bounds the files at a few megabytes a day (a call line is ~370 bytes, an operation ~300 and a counter
 * ~170, measured from the encoding these data classes produce; the app makes a handful of calls per refresh
 * cycle, and only while the screen is open), with [MAX_TOTAL_BYTES] as the hard stop. Anything longer
 * belongs in an aggregate, not in raw rows - which is a decision for a later stage, not this one.
 *
 * The cutoff is applied to whole day-shards: a shard is deleted only when its **last** millisecond is older
 * than the cutoff, so a record newer than the cutoff can never be removed. [MAX_TOTAL_BYTES] is a guard
 * against the pathological case (a very chatty day); it stops new writes instead of deleting recent data,
 * because "do not delete what is inside the retention window" is the stronger promise.
 */
object TrafficLedgerPolicy {

    /** Master switch for the whole ledger. Off means the app measures nothing and writes nothing. */
    const val ENABLED = true

    /** Directory under `filesDir`. */
    const val DIRECTORY_NAME = "traffic_ledger"

    const val FILE_PREFIX = "traffic-"
    const val FILE_SUFFIX = ".jsonl"

    const val RETENTION_DAYS = 7
    const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L

    /** ~32 MiB. Above this, new records are dropped (and counted) instead of deleting recent ones. */
    const val MAX_TOTAL_BYTES = 32L * 1024L * 1024L

    /** Records per append; one `write` + one `fsync` per batch. */
    const val MAX_BATCH_RECORDS = 64

    /** How long a record may sit in the queue before it is written. */
    const val FLUSH_INTERVAL_MS = 2_000L

    /** Queue depth between the network threads (producers) and the writer. */
    const val QUEUE_CAPACITY = 1_024

    /**
     * Upper bound on how long a caller waits for [TrafficLedgerRecorder.flush].
     *
     * Only tests and a deliberate shutdown flush; a stuck disk must not hang either of them forever, and the
     * records are still queued for the writer if the wait is abandoned.
     */
    const val FLUSH_TIMEOUT_MS = 10_000L

    /** Longest route kept; longer paths are truncated rather than refused. */
    const val MAX_ROUTE_LENGTH = 120
    const val MAX_HOST_LENGTH = 100
    const val MAX_PROVIDER_LENGTH = 40

    /** The retention cutoff for [nowMillis]: records older than this are eligible for deletion. */
    fun retentionCutoffMillis(nowMillis: Long): Long = nowMillis - RETENTION_DAYS * MILLIS_PER_DAY

    /** The shard that a record at [timestampMillis] belongs to, as a UTC day. */
    fun shardName(timestampMillis: Long): String =
        FILE_PREFIX + TrafficLedgerDays.isoDateUtc(timestampMillis) + FILE_SUFFIX

    /** The first millisecond of the UTC day that contains [timestampMillis]. */
    fun dayStartMillis(timestampMillis: Long): Long =
        Math.floorDiv(timestampMillis, MILLIS_PER_DAY) * MILLIS_PER_DAY
}

/**
 * The only place a record's free-form strings are shaped, and the last line of defence for privacy.
 *
 * S0 already records the path without its query string, but the ledger is what survives on the device, so it
 * does not rely on that: a query or fragment is cut here even if it ever reaches this boundary, and lengths
 * are capped so a pathological URL cannot bloat a line. There is no function here that could keep a header,
 * a cookie or a body, because no record type has a field for one.
 */
object TrafficLedgerPrivacy {

    fun route(raw: String): String {
        val pathOnly = raw.substringBefore('?').substringBefore('#')
        return pathOnly.take(TrafficLedgerPolicy.MAX_ROUTE_LENGTH)
    }

    fun host(raw: String): String =
        raw.trim().lowercase(Locale.US).substringBefore(':').take(TrafficLedgerPolicy.MAX_HOST_LENGTH)

    fun provider(raw: String): String =
        raw.trim().take(TrafficLedgerPolicy.MAX_PROVIDER_LENGTH)

    fun method(raw: String): String =
        raw.trim().uppercase(Locale.US).take(8)

    /**
     * An exception's simple class name, already reduced by [NetworkFailureReason.classNameOf]; this is the
     * last gate before it reaches a line, so a caller that skips the classifier cannot leak anything else.
     */
    fun failureClass(raw: String?): String? =
        raw?.filter { it.isLetterOrDigit() || it == '_' || it == '$' || it == '.' }
            ?.take(NetworkFailureReason.MAX_CLASS_NAME_LENGTH)
            ?.takeIf { it.isNotBlank() }
}

/** Maps the measurement events of S0/S1 onto the ledger's three record types. */
object TrafficLedgerRecords {

    /** The record for one measured event, with the identity and the timestamp the writer needs. */
    fun from(event: TrafficEvent, sessionId: Long, seq: Long, nowMillis: Long): TrafficLedgerRecord =
        when (event) {
            is TrafficEvent.Call -> fromCall(event.sample, sessionId, seq)
            is TrafficEvent.Operation -> TrafficOperationRecord(
                sessionId = sessionId,
                seq = seq,
                timestampMillis = event.record.startedAtEpochMillis,
                operationId = event.record.id,
                operationKind = event.record.kind,
                origin = event.record.origin,
                outcome = event.record.outcome,
                durationMillis = event.record.durationMillis,
                callCount = event.record.callCount,
                redirectHops = event.record.redirectHops,
                encodedBodyBytes = event.record.encodedBodyBytes,
                decodedBodyBytes = event.record.decodedBodyBytes
            )
            is TrafficEvent.Counter -> TrafficCounterRecord(
                sessionId = sessionId,
                seq = seq,
                // A counter happens now: it carries the moment of the decision, not a call's start.
                timestampMillis = nowMillis,
                counter = event.counter,
                origin = event.origin
            )
        }

    private fun fromCall(sample: NetworkTrafficSample, sessionId: Long, seq: Long): TrafficCallRecord =
        TrafficCallRecord(
            sessionId = sessionId,
            seq = seq,
            timestampMillis = sample.startedAtEpochMillis,
            origin = sample.origin,
            operationId = sample.operationId,
            providerId = TrafficLedgerPrivacy.provider(sample.providerId),
            host = TrafficLedgerPrivacy.host(sample.host),
            route = TrafficLedgerPrivacy.route(sample.route),
            method = TrafficLedgerPrivacy.method(sample.method),
            statusCode = sample.statusCode,
            attempt = sample.attempt,
            redirectHops = sample.redirectHops,
            encodedBodyBytes = sample.encodedBodyBytes,
            decodedBodyBytes = sample.decodedBodyBytes,
            durationMillis = sample.durationMillis,
            outcome = sample.outcome,
            bodyState = sample.bodyState,
            failureReason = sample.failureReason,
            failureClass = TrafficLedgerPrivacy.failureClass(sample.failureClass)
        )
}

/**
 * UTC calendar days without `java.time`, because the app supports API 24 and does not desugar.
 *
 * Shard names sort as strings, which is also their chronological order, and the conversion is the standard
 * civil-from-days algorithm (Howard Hinnant's `civil_from_days`), so a unit test can pin it against dates
 * that are known independently of this code.
 */
object TrafficLedgerDays {

    /** `YYYY-MM-DD` in UTC for [timestampMillis]. */
    fun isoDateUtc(timestampMillis: Long): String {
        val days = Math.floorDiv(timestampMillis, TrafficLedgerPolicy.MILLIS_PER_DAY)
        // civil_from_days: shift to an era that starts in March, so the leap day is the last day of the year.
        val z = days + 719_468L
        val era = Math.floorDiv(z, 146_097L)
        val dayOfEra = z - era * 146_097L
        val yearOfEra = (dayOfEra - dayOfEra / 1_460L + dayOfEra / 36_524L - dayOfEra / 146_096L) / 365L
        val year = yearOfEra + era * 400L
        val dayOfYear = dayOfEra - (365L * yearOfEra + yearOfEra / 4L - yearOfEra / 100L)
        val mp = (5L * dayOfYear + 2L) / 153L
        val day = dayOfYear - (153L * mp + 2L) / 5L + 1L
        val month = if (mp < 10L) mp + 3L else mp - 9L
        val civilYear = if (month <= 2L) year + 1L else year
        return buildString(10) {
            append(civilYear.toString().padStart(4, '0'))
            append('-')
            append(month.toString().padStart(2, '0'))
            append('-')
            append(day.toString().padStart(2, '0'))
        }
    }

    /**
     * The first millisecond (UTC) of the day named by an ISO date or by a shard file name, or `null` when the
     * name is not a date this ledger could have written.
     *
     * Used by retention: a shard is deleted by *its own day*, never by the age of the newest line inside it,
     * so a file whose name cannot be dated is kept rather than guessed at.
     */
    fun epochMillisFromIsoDate(nameOrDate: String): Long? {
        val date = when {
            nameOrDate.startsWith(TrafficLedgerPolicy.FILE_PREFIX) ->
                nameOrDate.removePrefix(TrafficLedgerPolicy.FILE_PREFIX)
                    .removeSuffix(TrafficLedgerPolicy.FILE_SUFFIX)
            else -> nameOrDate
        }
        val parts = date.split('-')
        if (parts.size != 3) return null
        val year = parts[0].toLongOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        val days = daysFromCivil(year, month, day)
        return days * TrafficLedgerPolicy.MILLIS_PER_DAY
    }

    /** `days_from_civil`: the inverse of [isoDateUtc]. */
    private fun daysFromCivil(year: Long, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = Math.floorDiv(y, 400L)
        val yearOfEra = y - era * 400L
        val monthIndex = if (month > 2) month - 3 else month + 9
        val dayOfYear = (153L * monthIndex + 2L) / 5L + day - 1L
        val dayOfEra = yearOfEra * 365L + yearOfEra / 4L - yearOfEra / 100L + dayOfYear
        return era * 146_097L + dayOfEra - 719_468L
    }
}

/**
 * What the ledger has done so far, for tests and for a later stage that wants to show the feature is alive.
 *
 * [writtenRecords] counts records that are **on disk**; a failed append never increments it, so a storage
 * failure cannot look like a successful write. The drop counters are separate from the failure counter for
 * the same reason: "we chose not to keep this" and "we could not keep this" are different facts.
 */
data class TrafficLedgerStats(
    val writtenRecords: Long = 0,
    /** Records (or a whole batch) that could not be persisted because the write failed. */
    val failedWrites: Long = 0,
    val droppedQueueFull: Long = 0,
    val droppedSizeCap: Long = 0,
    /** Records the store recognised as already written (a repeated callback); not data loss, but visible. */
    val rejectedDuplicates: Long = 0,
    val prunedShards: Int = 0,
    val lastSuccessfulWriteAtMillis: Long = 0L
)
