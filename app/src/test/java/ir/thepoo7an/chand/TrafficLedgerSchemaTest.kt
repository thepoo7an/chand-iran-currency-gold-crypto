package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.traffic.BodyReadState
import ir.thepoo7an.chand.network.traffic.NetworkFailureReason
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOperationOutcome
import ir.thepoo7an.chand.network.traffic.TrafficOperationSample
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCallRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCounterRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerDays
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerLine
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPrivacy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecords
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerSchema
import ir.thepoo7an.chand.network.traffic.ledger.TrafficOperationRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ledger's on-disk format, without touching a file: what a line means, what it deliberately cannot hold,
 * and how a version it does not know is refused rather than guessed at.
 *
 * These are plain JVM tests on purpose - the format must be provable without an Android runtime, because it
 * is the thing that has to survive an app update.
 */
class TrafficLedgerSchemaTest {

    private fun callSample(
        origin: TrafficOrigin? = TrafficOrigin.WIDGET_SYNC,
        operationId: Long? = 42L,
        route: String = "/v1/markets",
        decoded: Long = 120L,
        encoded: Long = 80L
    ) = NetworkTrafficSample(
        providerId = "wallex",
        host = "api.wallex.ir",
        route = route,
        method = "GET",
        statusCode = 200,
        attempt = 2,
        redirectHops = 1,
        encodedBodyBytes = encoded,
        decodedBodyBytes = decoded,
        durationMillis = 35L,
        outcome = NetworkTrafficOutcome.SUCCESS,
        startedAtEpochMillis = 1_700_000_000_000L,
        origin = origin,
        operationId = operationId,
        bodyState = BodyReadState.READ
    )

    private fun operationSample(origin: TrafficOrigin? = TrafficOrigin.USER_MANUAL) = TrafficOperationSample(
        id = 42L,
        kind = TrafficOperationKind.MARKET_REFRESH,
        origin = origin,
        outcome = TrafficOperationOutcome.COMPLETED,
        durationMillis = 900L,
        callCount = 3,
        redirectHops = 1,
        encodedBodyBytes = 300L,
        decodedBodyBytes = 900L,
        startedAtEpochMillis = 1_700_000_000_000L
    )

    // ------------------------------------------------------------------ categories stay apart

    @Test
    fun `a call keeps every measurement S0 made, including the two byte counts and the hops`() {
        val record = TrafficLedgerRecords.from(
            event = TrafficEvent.Call(callSample()),
            sessionId = 7L,
            seq = 3L,
            nowMillis = 1L
        ) as TrafficCallRecord

        assertEquals(TrafficLedgerSchema.CURRENT_VERSION, record.v)
        assertEquals("7-3", record.recordId)
        assertEquals(TrafficOrigin.WIDGET_SYNC, record.origin)
        assertEquals(42L, record.operationId)
        assertEquals("wallex", record.providerId)
        assertEquals("api.wallex.ir", record.host)
        assertEquals("/v1/markets", record.route)
        assertEquals("GET", record.method)
        assertEquals(200, record.statusCode)
        assertEquals(2, record.attempt)
        assertEquals("redirect legs stay inside the call", 1, record.redirectHops)
        assertEquals(80L, record.encodedBodyBytes)
        assertEquals(120L, record.decodedBodyBytes)
        assertEquals(NetworkTrafficOutcome.SUCCESS, record.outcome)
        assertEquals(BodyReadState.READ, record.bodyState)
        assertEquals(1_700_000_000_000L, record.timestampMillis)
    }

    @Test
    fun `an operation keeps its id, its kind and its linked call count`() {
        val record = TrafficLedgerRecords.from(
            event = TrafficEvent.Operation(operationSample()),
            sessionId = 7L,
            seq = 4L,
            nowMillis = 1L
        ) as TrafficOperationRecord

        assertEquals(42L, record.operationId)
        assertEquals(TrafficOperationKind.MARKET_REFRESH, record.operationKind)
        assertEquals(TrafficOrigin.USER_MANUAL, record.origin)
        assertEquals(TrafficOperationOutcome.COMPLETED, record.outcome)
        assertEquals(3, record.callCount)
        assertEquals(1, record.redirectHops)
    }

    @Test
    fun `a counter keeps its name, its value, its origin and the moment it happened`() {
        val record = TrafficLedgerRecords.from(
            event = TrafficEvent.Counter(TrafficCounter.SNAPSHOT_FRESH_SKIPPED, TrafficOrigin.ALERT_CHECK),
            sessionId = 7L,
            seq = 5L,
            nowMillis = 1_700_000_123_456L
        ) as TrafficCounterRecord

        assertEquals(TrafficCounter.SNAPSHOT_FRESH_SKIPPED, record.counter)
        assertEquals(TrafficOrigin.ALERT_CHECK, record.origin)
        assertEquals(1, record.value)
        assertEquals("a counter is stamped when it happened", 1_700_000_123_456L, record.timestampMillis)
    }

    @Test
    fun `an unknown origin stays null instead of being invented`() {
        val call = TrafficLedgerRecords.from(
            TrafficEvent.Call(callSample(origin = null, operationId = null)),
            7L,
            1L,
            1L
        ) as TrafficCallRecord
        val counter = TrafficLedgerRecords.from(
            TrafficEvent.Counter(TrafficCounter.DEDUPE_WAITER, null),
            7L,
            2L,
            1L
        ) as TrafficCounterRecord

        assertNull(call.origin)
        assertNull(call.operationId)
        assertNull(counter.origin)
    }

    // ------------------------------------------------------------------ round trip and versions

    @Test
    fun `every category survives a line round trip`() {
        val records = listOf(
            TrafficLedgerRecords.from(TrafficEvent.Call(callSample()), 9L, 1L, 1L),
            TrafficLedgerRecords.from(TrafficEvent.Operation(operationSample()), 9L, 2L, 1L),
            TrafficLedgerRecords.from(
                TrafficEvent.Counter(TrafficCounter.HISTORY_CACHE_HIT, TrafficOrigin.CHART_HISTORY),
                9L,
                3L,
                1L
            )
        )

        records.forEach { record ->
            val line = TrafficLedgerSchema.encode(record)
            assertFalse("a record is one line", line.contains('\n'))
            val decoded = TrafficLedgerSchema.decode(line)
            assertTrue("$line did not decode: $decoded", decoded is TrafficLedgerLine.Record)
            assertEquals(record, (decoded as TrafficLedgerLine.Record).record)
        }
    }

    @Test
    fun `the discriminator names the three categories and nothing else`() {
        assertTrue(TrafficLedgerSchema.encode(TrafficLedgerRecords.from(TrafficEvent.Call(callSample()), 1L, 1L, 1L)).contains("\"kind\":\"call\""))
        assertTrue(TrafficLedgerSchema.encode(TrafficLedgerRecords.from(TrafficEvent.Operation(operationSample()), 1L, 1L, 1L)).contains("\"kind\":\"operation\""))
        assertTrue(
            TrafficLedgerSchema.encode(
                TrafficLedgerRecords.from(TrafficEvent.Counter(TrafficCounter.DEDUPE_LEADER, null), 1L, 1L, 1L)
            ).contains("\"kind\":\"counter\"")
        )
    }

    @Test
    fun `a version this build does not know is reported, never reinterpreted`() {
        val current = TrafficLedgerSchema.encode(
            TrafficLedgerRecords.from(TrafficEvent.Call(callSample()), 1L, 1L, 1L)
        )
        val newer = current.replace("\"v\":${TrafficLedgerSchema.CURRENT_VERSION}", "\"v\":99")
        val older = current.replace("\"v\":${TrafficLedgerSchema.CURRENT_VERSION}", "\"v\":0")

        assertEquals(TrafficLedgerLine.Unsupported(99), TrafficLedgerSchema.decode(newer))
        assertEquals(TrafficLedgerLine.Unsupported(0), TrafficLedgerSchema.decode(older))
    }

    @Test
    fun `a version-1 line still reads, with no failure reason invented for it`() {
        // Schema 2 only added two optional fields. A line written before the upgrade must keep its numbers
        // and report NONE for the reason, because "we did not measure it" is not "it did not fail".
        val v1Line = "{\"kind\":\"call\",\"v\":1,\"sessionId\":7,\"seq\":3,\"timestampMillis\":1000," +
            "\"origin\":\"WIDGET_SYNC\",\"operationId\":1,\"providerId\":\"TGJU\",\"host\":\"call5.tgju.org\"," +
            "\"route\":\"/ajax.json\",\"method\":\"GET\",\"statusCode\":null,\"attempt\":2," +
            "\"redirectHops\":0,\"encodedBodyBytes\":0,\"decodedBodyBytes\":0,\"durationMillis\":4200," +
            "\"outcome\":\"IO_FAILURE\",\"bodyState\":\"ABSENT\"}"

        val decoded = TrafficLedgerSchema.decode(v1Line)
        val record = (decoded as? TrafficLedgerLine.Record)?.record as? TrafficCallRecord
        assertTrue("a v1 line must not be dropped: $decoded", record != null)
        assertEquals(4200L, record!!.durationMillis)
        assertEquals(NetworkFailureReason.NONE, record.failureReason)
        assertNull(record.failureClass)
        assertEquals(
            "the migrated record is written back at the current version",
            TrafficLedgerSchema.CURRENT_VERSION,
            record.v
        )
    }

    @Test
    fun `a torn or foreign line is malformed, not a crash`() {
        val good = TrafficLedgerSchema.encode(
            TrafficLedgerRecords.from(TrafficEvent.Call(callSample()), 1L, 1L, 1L)
        )

        assertEquals(TrafficLedgerLine.Malformed, TrafficLedgerSchema.decode(""))
        assertEquals(TrafficLedgerLine.Malformed, TrafficLedgerSchema.decode("not json at all"))
        assertEquals(TrafficLedgerLine.Malformed, TrafficLedgerSchema.decode("[1,2,3]"))
        assertEquals(TrafficLedgerLine.Malformed, TrafficLedgerSchema.decode("{\"kind\":\"call\"}"))
        assertEquals(TrafficLedgerLine.Malformed, TrafficLedgerSchema.decode(good.dropLast(12)))
        assertEquals(TrafficLedgerLine.Malformed, TrafficLedgerSchema.decode("{\"v\":1,\"kind\":\"nope\"}"))
        assertTrue("the intact line still reads", TrafficLedgerSchema.decode(good) is TrafficLedgerLine.Record)
    }

    @Test
    fun `a record written by a newer build with extra fields is still readable`() {
        val current = TrafficLedgerSchema.encode(
            TrafficLedgerRecords.from(TrafficEvent.Call(callSample()), 1L, 1L, 1L)
        )
        val withExtraField = current.dropLast(1) + ",\"futureField\":\"ignored\"}"

        val decoded = TrafficLedgerSchema.decode(withExtraField)
        assertTrue("unknown keys are ignored, not fatal: $decoded", decoded is TrafficLedgerLine.Record)
    }

    // ------------------------------------------------------------------ privacy

    @Test
    fun `a query string never reaches the record`() {
        val record = TrafficLedgerRecords.from(
            TrafficEvent.Call(callSample(route = "/v1/markets?token=secret&symbol=BTC#frag")),
            1L,
            1L,
            1L
        )

        val line = TrafficLedgerSchema.encode(record)
        assertEquals("/v1/markets", (record as TrafficCallRecord).route)
        assertFalse(line.contains("token"))
        assertFalse(line.contains("secret"))
        assertFalse(line.contains("?"))
        assertFalse(line.contains("#"))
    }

    @Test
    fun `the call schema holds exactly the approved metadata and nothing else`() {
        val line = TrafficLedgerSchema.encode(
            TrafficLedgerRecords.from(TrafficEvent.Call(callSample()), 1L, 1L, 1L)
        )

        // Pinning the key set is the strongest privacy assertion available: a field that could carry a URL,
        // a header, a cookie, a credential or a payload cannot be added without failing here first.
        val keys = Json.parseToJsonElement(line).jsonObject.keys
        assertEquals(
            setOf(
                "kind", "v", "sessionId", "seq", "timestampMillis",
                "origin", "operationId",
                "providerId", "host", "route", "method", "statusCode",
                "attempt", "redirectHops",
                "encodedBodyBytes", "decodedBodyBytes", "durationMillis",
                "outcome", "bodyState",
                // Schema 2: why a call failed. A family name and an exception *class* - never a message,
                // which is the only part of an IOException that could carry a host, path or header.
                "failureReason", "failureClass"
            ),
            keys
        )
        val forbiddenKeys = listOf("url", "query", "header", "headers", "cookie", "authorization", "token", "body", "payload")
        keys.forEach { key ->
            forbiddenKeys.forEach { forbidden ->
                assertFalse("$forbidden must not be a field", key.equals(forbidden, ignoreCase = true))
            }
        }
        assertEquals(
            "the route is capped so a pathological path cannot bloat a line",
            TrafficLedgerPolicy.MAX_ROUTE_LENGTH,
            TrafficLedgerPrivacy.route("/" + "a".repeat(500)).length
        )
    }

    @Test
    fun `the host is lowercased and stripped of a port`() {
        assertEquals("api.wallex.ir", TrafficLedgerPrivacy.host(" API.Wallex.ir:443 "))
    }

    // ------------------------------------------------------------------ shards and days

    @Test
    fun `utc day names are the calendar names`() {
        assertEquals("1970-01-01", TrafficLedgerDays.isoDateUtc(0L))
        assertEquals("2023-08-02", TrafficLedgerDays.isoDateUtc(1_690_963_200_000L))
        assertEquals("2024-02-29", TrafficLedgerDays.isoDateUtc(1_709_164_800_000L))
        assertEquals("2026-11-27", TrafficLedgerDays.isoDateUtc(1_795_737_600_000L))
        // The boundary is exact: one millisecond before midnight is the previous day, one after is this one.
        assertEquals("2026-11-26", TrafficLedgerDays.isoDateUtc(1_795_737_600_000L - 1L))
        assertEquals("2026-11-27", TrafficLedgerDays.isoDateUtc(1_795_737_600_000L + 1L))
    }

    @Test
    fun `a shard name maps back to the first millisecond of its day`() {
        val timestamp = 1_795_737_600_000L
        val shard = TrafficLedgerPolicy.shardName(timestamp)

        assertEquals("traffic-2026-11-27.jsonl", shard)
        assertEquals(
            TrafficLedgerPolicy.dayStartMillis(timestamp),
            TrafficLedgerDays.epochMillisFromIsoDate(shard)
        )
    }

    @Test
    fun `a name that is not a date is not a shard this ledger can age`() {
        assertNull(TrafficLedgerDays.epochMillisFromIsoDate("traffic-not-a-date.jsonl"))
        assertNull(TrafficLedgerDays.epochMillisFromIsoDate("traffic-2026-13-01.jsonl"))
        assertNull(TrafficLedgerDays.epochMillisFromIsoDate("notes.txt"))
        assertEquals(0L, TrafficLedgerDays.epochMillisFromIsoDate("1970-01-01"))
    }

    @Test
    fun `the retention cutoff is the stated number of days before now`() {
        val now = 1_795_737_600_000L
        val cutoff = TrafficLedgerPolicy.retentionCutoffMillis(now)

        assertEquals(
            TrafficLedgerPolicy.RETENTION_DAYS * TrafficLedgerPolicy.MILLIS_PER_DAY,
            now - cutoff
        )
        assertEquals(7, TrafficLedgerPolicy.RETENTION_DAYS)
    }
}
