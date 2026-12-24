package ir.thepoo7an.chand

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.network.traffic.BodyReadState
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOperationOutcome
import ir.thepoo7an.chand.network.traffic.TrafficOperationSample
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerReadResult
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecorder
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecords
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerSchema
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStore
import ir.thepoo7an.chand.network.traffic.ledger.StrictDirectoryListing
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficLedgerSource
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportBuilder
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportFiles
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportResult
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportSharer
import ir.thepoo7an.chand.share.TrafficReportFileProvider
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The production diagnostics export, end to end.
 *
 * It covers the twelve cases S3.1 asks for that can be observed without a device: an empty ledger, real
 * records, several day shards, a concurrent writer, an unreadable line, a read failure, a write failure, the
 * temporary file after a failure, the absence of sensitive data, the share grant, the size cap - plus the
 * provider configuration and the fact that nothing debug-only leaked into `src/main`.
 *
 * The two cases that need the release variants themselves (a GitHub/Store release build, and the debug
 * component's absence from those APKs) are proven by the CI job that builds both release APKs; the
 * source-level half of them is asserted here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrafficReportTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** 2026-11-27T00:00:00Z, so the shard names in the assertions are exact. */
    private val midnight = 1_795_737_600_000L
    private val dayMillis = TrafficLedgerPolicy.MILLIS_PER_DAY
    private val dayB = TrafficLedgerPolicy.MILLIS_PER_DAY

    private var clockMillis = midnight

    private val json = Json { ignoreUnknownKeys = true }
    private val scopes = mutableListOf<CoroutineScope>()

    private fun ledgerDir(): File = File(tmpDir.root, "traffic_ledger")
    private fun reportDir(): File = File(tmpDir.root, "traffic-reports")

    private fun store(): TrafficLedgerStore =
        TrafficLedgerStore(directoryProvider = { ledgerDir() }, clock = { clockMillis })

    private fun builder(
        source: TrafficLedgerSource? = null,
        maxJsonlBytes: Long = TrafficReportFiles.MAX_JSONL_BYTES
    ) = TrafficReportBuilder(
        context = context,
        source = source ?: TrafficLedgerSource.Store(store()),
        outputDirectory = reportDir(),
        clock = { clockMillis },
        appVersionName = "1.4.2",
        appVersionCode = 89,
        statsProvider = { TrafficLedgerStats() },
        recordingProvider = { true },
        maxJsonlBytes = maxJsonlBytes
    )

    private fun newScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }

    @After
    fun cleanUp() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }

    // ------------------------------------------------------------------ fixtures

    private fun callEvent(
        startedAt: Long = clockMillis,
        origin: TrafficOrigin? = TrafficOrigin.WIDGET_SYNC,
        operationId: Long? = 42L,
        route: String = "/v1/markets",
        providerId: String = "wallex",
        host: String = "api.wallex.ir",
        encoded: Long = 80L,
        decoded: Long = 120L,
        outcome: NetworkTrafficOutcome = NetworkTrafficOutcome.SUCCESS,
        bodyState: BodyReadState = BodyReadState.READ
    ) = TrafficEvent.Call(
        NetworkTrafficSample(
            providerId = providerId,
            host = host,
            route = route,
            method = "GET",
            statusCode = 200,
            attempt = 1,
            redirectHops = 1,
            encodedBodyBytes = encoded,
            decodedBodyBytes = decoded,
            durationMillis = 30L,
            outcome = outcome,
            startedAtEpochMillis = startedAt,
            origin = origin,
            operationId = operationId,
            bodyState = bodyState
        )
    )

    private fun operationEvent(startedAt: Long = clockMillis) = TrafficEvent.Operation(
        TrafficOperationSample(
            id = 42L,
            kind = TrafficOperationKind.MARKET_REFRESH,
            origin = TrafficOrigin.USER_MANUAL,
            outcome = TrafficOperationOutcome.COMPLETED,
            durationMillis = 500L,
            callCount = 4,
            redirectHops = 1,
            encodedBodyBytes = 300L,
            decodedBodyBytes = 900L,
            startedAtEpochMillis = startedAt
        )
    )

    private fun counterEvent(origin: TrafficOrigin? = null) =
        TrafficEvent.Counter(TrafficCounter.SNAPSHOT_REFRESH_EXECUTED, origin)

    /** Sequence numbers the store has already seen, per session, so fixtures never collide by accident. */
    private val nextSeq = mutableMapOf<Long, Long>()

    private fun takeSeq(sessionId: Long): Long {
        val next = (nextSeq[sessionId] ?: 0L) + 1L
        nextSeq[sessionId] = next
        return next
    }

    private suspend fun append(
        store: TrafficLedgerStore,
        vararg events: TrafficEvent,
        sessionId: Long = 7L
    ) {
        val records = events.map { event ->
            TrafficLedgerRecords.from(
                event = event,
                sessionId = sessionId,
                seq = takeSeq(sessionId),
                nowMillis = clockMillis
            )
        }
        val result = store.append(records)
        assertTrue("fixture write failed: ${result.failure}", result.failure == null)
    }

    /** The bytes one record costs in `traffic-ledger.jsonl`, so a budget can be exact rather than guessed. */
    private fun jsonlSize(record: TrafficLedgerRecord): Long =
        TrafficLedgerSchema.encode(record).toByteArray(Charsets.UTF_8).size + 1L

    private fun shardOf(timestampMillis: Long): String = TrafficLedgerPolicy.shardName(timestampMillis)

    private fun readEntries(file: File): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(file.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }

    private fun entryText(entries: Map<String, ByteArray>, name: String): String {
        val bytes = entries[name] ?: error("entry $name is missing")
        return String(bytes, Charsets.UTF_8)
    }

    private fun success(result: TrafficReportResult): TrafficReportResult.Success {
        assertTrue("expected success, got $result", result is TrafficReportResult.Success)
        return result as TrafficReportResult.Success
    }

    // ------------------------------------------------------------------ 1. empty ledger

    @Test
    fun `an empty ledger still produces a complete, honest archive`() = runBlocking {
        val report = success(builder().buildReport())

        assertTrue("the archive exists", report.summary.file.exists())
        assertEquals(0, report.summary.records)
        assertNull(report.summary.fromMillis)

        val entries = readEntries(report.summary.file)
        assertEquals(
            "exactly the documented entries, nothing else",
            TrafficReportBuilder.ENTRY_NAMES.sorted(),
            entries.keys.sorted()
        )
        assertEquals("no records, an empty file", "", entryText(entries, "traffic-ledger.jsonl"))

        val summary = json.parseToJsonElement(entryText(entries, "summary.json")).jsonObject
        assertEquals(0, summary.getValue("counts").jsonObject.getValue("records").jsonPrimitive.int)
        assertTrue("the limitations are always present", summary.getValue("limitations").jsonArray.isNotEmpty())

        val manifest = json.parseToJsonElement(entryText(entries, "manifest.json")).jsonObject
        assertEquals(0, manifest.getValue("recordCount").jsonPrimitive.int)
        assertFalse(manifest.getValue("truncated").jsonPrimitive.content.toBoolean())
        assertEquals(TrafficLedgerPolicy.RETENTION_DAYS, manifest.getValue("ledgerRetentionDays").jsonPrimitive.int)
        assertFalse(
            "an empty ledger that was read completely is not an incomplete read",
            manifest.getValue("readIncomplete").jsonPrimitive.content.toBoolean()
        )
        assertEquals(0, manifest.getValue("recordsLost").jsonPrimitive.int)
    }

    // ------------------------------------------------------------------ 2. real records

    @Test
    fun `real records are exported with per-category, per-origin and per-provider numbers`() = runBlocking {
        val store = store()
        append(
            store,
            callEvent(origin = TrafficOrigin.WIDGET_SYNC, encoded = 100, decoded = 200),
            callEvent(origin = null, encoded = 10, decoded = 20, providerId = "Other"),
            counterEvent(origin = TrafficOrigin.WIDGET_SYNC)
        )
        append(store, operationEvent())

        val report = success(builder().buildReport())
        assertEquals(4, report.summary.records)

        val entries = readEntries(report.summary.file)
        val lines = entryText(entries, "traffic-ledger.jsonl").trim().lines()
        assertEquals("one line per record", 4, lines.size)
        lines.forEach { line ->
            // Every exported line is a record this build can read again.
            assertTrue("a line is not valid JSON: $line", runCatching { json.parseToJsonElement(line) }.isSuccess)
        }

        val summary = json.parseToJsonElement(entryText(entries, "summary.json")).jsonObject
        val counts = summary.getValue("counts").jsonObject
        assertEquals(4, counts.getValue("records").jsonPrimitive.int)
        assertEquals(2, counts.getValue("calls").jsonPrimitive.int)
        assertEquals(1, counts.getValue("operations").jsonPrimitive.int)
        assertEquals(1, counts.getValue("counters").jsonPrimitive.int)
        assertEquals(1, counts.getValue("callsWithOrigin").jsonPrimitive.int)
        assertEquals(1, counts.getValue("callsWithoutOrigin").jsonPrimitive.int)

        val bytes = summary.getValue("bytes").jsonObject
        assertEquals("encoded is its own sum", 110L, bytes.getValue("encodedBodyBytes").jsonPrimitive.long)
        assertEquals("decoded is its own sum", 220L, bytes.getValue("decodedBodyBytes").jsonPrimitive.long)
        assertEquals(
            "operation bytes are reported separately, never added",
            300L,
            bytes.getValue("operationEncodedBodyBytes").jsonPrimitive.long
        )

        val origins = summary.getValue("byOrigin").jsonArray.map { it.jsonObject }
        assertEquals("the null origin survives as a row", 3, origins.size)
        assertTrue(
            "the null origin is not folded into another",
            origins.any { it.getValue("origin").toString() == "null" }
        )

        val providers = summary.getValue("byProvider").jsonArray.map { it.jsonObject }
        assertEquals(2, providers.size)
    }

    // ------------------------------------------------------------------ 3. several shards

    @Test
    fun `records spread over several day shards are exported together with their real coverage`() = runBlocking {
        val store = store()
        append(store, callEvent(startedAt = midnight + 60_000L), sessionId = 1L)
        append(store, callEvent(startedAt = midnight + dayMillis + 60_000L), sessionId = 2L)
        append(store, callEvent(startedAt = midnight + 2 * dayMillis + 60_000L), sessionId = 3L)
        assertEquals("three day shards on disk", 3, store.shards().size)

        val report = success(builder().buildReport())
        assertEquals(3, report.summary.records)
        assertEquals(3, report.summary.shards)
        assertEquals(midnight + 60_000L, report.summary.fromMillis)
        assertEquals(midnight + 2 * dayMillis + 60_000L, report.summary.toMillis)

        val manifest = json.parseToJsonElement(
            entryText(readEntries(report.summary.file), "manifest.json")
        ).jsonObject
        assertEquals(report.summary.fromMillis, manifest.getValue("coverageFromMillis").jsonPrimitive.long)
        assertEquals(report.summary.toMillis, manifest.getValue("coverageToMillis").jsonPrimitive.long)
    }

    // ------------------------------------------------------------------ 4. concurrent writer

    @Test
    fun `an export taken while the ledger is being written is consistent and loses nothing`() = runBlocking {
        val store = store()
        val scope = newScope()
        val recorder = TrafficLedgerRecorder(store = store, scope = scope, sessionId = 11L, clock = { clockMillis })
        recorder.start()

        repeat(40) { index ->
            recorder.offer(callEvent(startedAt = midnight + index * 1_000L))
        }
        // Build while those writes are still in flight: the export must take the writer's lock, not race it.
        val during = builder().buildReport()
        assertTrue("an export during a write still succeeds", during is TrafficReportResult.Success)

        recorder.flush()
        val written = store.read().records.size
        assertEquals("every offered record reached the disk", 40, written)

        val after = success(builder().buildReport())
        assertEquals(40, after.summary.records)
        val lines = entryText(readEntries(after.summary.file), "traffic-ledger.jsonl").trim().lines()
        assertEquals(40, lines.size)
        assertTrue("no line is torn", lines.all { runCatching { json.parseToJsonElement(it) }.isSuccess })

        recorder.close()
        scope.cancel()
    }

    // ------------------------------------------------------------------ 5. unreadable lines

    @Test
    fun `lines this build cannot read are excluded from the file and counted in the summary`() = runBlocking {
        val store = store()
        append(store, callEvent())
        // A torn line and a record from an unknown schema, exactly as a crash or a newer build leaves them.
        val shard = store.shards().single()
        shard.appendText("{\"v\":1,\"kind\":\"call\",\"sessionId\":9,\"seq\":\n")
        shard.appendText("{\"v\":99,\"kind\":\"call\",\"sessionId\":9,\"seq\":2}\n")

        val report = success(builder().buildReport())
        assertEquals("only the readable record is exported", 1, report.summary.records)

        val entries = readEntries(report.summary.file)
        assertEquals(1, entryText(entries, "traffic-ledger.jsonl").trim().lines().size)
        val integrity = json.parseToJsonElement(entryText(entries, "summary.json"))
            .jsonObject.getValue("integrity").jsonObject
        assertEquals(1, integrity.getValue("malformedLinesExcluded").jsonPrimitive.int)
        assertEquals(1, integrity.getValue("unsupportedRecordsExcluded").jsonPrimitive.int)
    }

    // ------------------------------------------------------------------ 6. read failure

    @Test
    fun `a ledger that cannot be read is reported as a failure, not as an empty report`() = runBlocking {
        val broken = object : TrafficLedgerSource {
            override suspend fun read(): TrafficLedgerReadResult = error("the disk said no")
            override fun shards(): List<File> = emptyList()
            override suspend fun deleteAllVerified(): Boolean = false
        }

        val result = builder(source = broken).buildReport()
        assertTrue("a read failure is a failure", result is TrafficReportResult.Failure)
        assertEquals(
            TrafficReportResult.Reason.READ_FAILED,
            (result as TrafficReportResult.Failure).reason
        )
        assertFalse("no archive was produced", reportDir().exists())
    }

    // ------------------------------------------------------------------ 7. write failure

    @Test
    fun `a report directory that cannot be created is reported and leaves nothing behind`() = runBlocking {
        // A file occupying the directory's path is the realistic "cannot write here" case.
        reportDir().parentFile?.mkdirs()
        reportDir().writeText("not a directory")

        val result = builder().buildReport()
        assertTrue("a write failure is a failure", result is TrafficReportResult.Failure)
        assertEquals(
            TrafficReportResult.Reason.WRITE_FAILED,
            (result as TrafficReportResult.Failure).reason
        )
        assertTrue("the blocking file is untouched", reportDir().isFile)
    }

    // ------------------------------------------------------------------ 8. temp cleanup after a failure

    @Test
    fun `a failure halfway through the archive deletes the temporary file`() = runBlocking {
        val store = store()
        append(store, callEvent())
        reportDir().mkdirs()
        // Occupying the temporary path with a directory makes the archive stream fail on the first write.
        File(reportDir(), "${TrafficReportFiles.FILE_PREFIX}$clockMillis.zip.tmp").mkdirs()

        val result = builder().buildReport()
        assertTrue("the failure is reported", result is TrafficReportResult.Failure)

        val leftovers = reportDir().listFiles().orEmpty()
        assertTrue(
            "nothing that looks like a report is left behind: ${leftovers.map { it.name }}",
            leftovers.none { it.name.endsWith(".zip") }
        )
        assertFalse("the temporary file is gone", leftovers.any { it.name.endsWith(".tmp") })
    }

    // ------------------------------------------------------------------ 9. no sensitive data

    @Test
    fun `the archive carries no url, header, cookie, token or body`() = runBlocking {
        val store = store()
        append(
            store,
            callEvent(route = "/v1/markets", host = "api.wallex.ir"),
            callEvent(route = "/repos/o/r/releases", host = "api.github.com", providerId = "Updater"),
            counterEvent()
        )

        val entries = readEntries(success(builder().buildReport()).summary.file)
        val everything = entries.values.joinToString("\n") { String(it, Charsets.UTF_8) }
        val forbidden = listOf(
            "Authorization", "Bearer", "Set-Cookie", "Cookie:", "password", "api_key", "apikey",
            "access_token", "refresh_token", "session_id", "https://", "http://", "?"
        )
        forbidden.forEach { needle ->
            assertFalse(
                "the report must not contain '$needle'",
                everything.contains(needle, ignoreCase = true)
            )
        }

        // The record shape is the guarantee: exactly these keys, none of which can hold a payload.
        val firstLine = entryText(entries, "traffic-ledger.jsonl").trim().lines().first()
        val keys = json.parseToJsonElement(firstLine).jsonObject.keys
        assertEquals(
            setOf(
                "v", "kind", "sessionId", "seq", "timestampMillis", "origin", "operationId", "providerId",
                "host", "route", "method", "statusCode", "attempt", "redirectHops", "encodedBodyBytes",
                "decodedBodyBytes", "durationMillis", "outcome", "bodyState",
                // Ledger schema 2: a failure family and an exception *class name*. Neither can hold a
                // payload - the message, which could, is deliberately never recorded.
                "failureReason", "failureClass"
            ),
            keys
        )
    }

    // ------------------------------------------------------------------ 10. share URI and grant

    @Test
    fun `the share intent grants read access to exactly one content uri`() {
        val authority = TrafficReportFileProvider.authority(context.packageName)
        assertTrue(
            "the authority is the app's own, not a shared one",
            authority.endsWith(".trafficreport")
        )
        val uri = Uri.parse("content://$authority/traffic_reports/report.zip")

        val chooser = TrafficReportSharer.chooserIntent(uri, chooserTitle = "Share", subject = "Diagnostics")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue(
            "the chooser itself carries the read grant",
            chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        )

        val inner = androidx.core.content.IntentCompat.getParcelableExtra(
            chooser,
            Intent.EXTRA_INTENT,
            Intent::class.java
        )
        assertNotNull("the chooser wraps a send intent", inner)
        val sendIntent = requireNotNull(inner)
        assertEquals(Intent.ACTION_SEND, sendIntent.action)
        assertEquals("application/zip", sendIntent.type)
        assertEquals(
            uri,
            androidx.core.content.IntentCompat.getParcelableExtra(
                sendIntent,
                Intent.EXTRA_STREAM,
                Uri::class.java
            )
        )
        assertTrue(
            "the send intent carries the read grant",
            sendIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        )
        assertNotNull("clipData travels with the uri, for targets that read it", inner.clipData)
        assertEquals(uri, inner.clipData!!.getItemAt(0).uri)
    }

    // ------------------------------------------------------------------ 11. size cap

    @Test
    fun `an oversized ledger is cut from the oldest day and says so`() = runBlocking {
        val store = store()
        append(store, callEvent(startedAt = midnight + 60_000L), sessionId = 1L)
        append(store, callEvent(startedAt = midnight + dayMillis + 60_000L), sessionId = 2L)

        // A budget smaller than one record forces the newest day to be dropped as well.
        val report = success(builder(maxJsonlBytes = 10L).buildReport())
        assertTrue("the report is marked truncated", report.summary.truncated)
        assertTrue("the dropped shard is named", report.summary.droppedShards.isNotEmpty())
        assertEquals("nothing could fit", 0, report.summary.records)

        val manifest = json.parseToJsonElement(
            entryText(readEntries(report.summary.file), "manifest.json")
        ).jsonObject
        assertTrue(manifest.getValue("truncated").jsonPrimitive.content.toBoolean())
    }

    // ------------------------------------------------------------------ 12. status + delete

    @Test
    fun `the status reports the window, the lost records and the process counters separately`() = runBlocking {
        val store = store()
        append(store, callEvent(startedAt = midnight + 60_000L), sessionId = 5L)
        // A sequence hole: session 5 wrote seq 1 and then seq 4, so two records never arrived.
        val records = listOf(
            TrafficLedgerRecords.from(
                event = counterEvent(),
                sessionId = 5L,
                seq = 4L,
                nowMillis = clockMillis
            )
        )
        store.append(records)

        val status = builder().status()
        assertEquals(2, status.records)
        assertEquals("the null-origin counter is stamped with the export clock", midnight, status.oldestMillis)
        assertEquals(midnight + 60_000L, status.newestMillis)
        assertEquals("the hole is the only durable evidence of loss", 2, status.recordsLost)
        assertEquals(1, status.sessions)
        assertEquals("the process counters are their own fact", 0L, status.stats.failedWrites)
        assertTrue(status.hasRecords)

        val cleared = builder().deleteLocalData()
        assertTrue("deleting succeeds", cleared)
        assertEquals("the shards are gone", 0, store.shards().size)
        assertEquals(0, builder().status().records)
    }

    // ------------------------------------------------------------------ durable loss vs a cut file

    @Test
    fun `records lost is counted over the whole ledger and is unchanged by truncation`() = runBlocking {
        val store = store()
        // Session 5: seq 1 and 2 on the first day, then seq 4 on the second - seq 3 never arrived.
        append(store, callEvent(startedAt = midnight + 60_000L), sessionId = 5L)
        append(store, callEvent(startedAt = midnight + 120_000L), sessionId = 5L)
        // seq 3 is skipped on purpose: it never reached the disk.
        nextSeq[5L] = 3L
        append(store, callEvent(startedAt = midnight + dayB + 60_000L), sessionId = 5L)

        val records = store.read().records
        assertEquals("one hole, and it is the only one", 1, builder().status().recordsLost)

        // A budget that fits exactly the newest day and nothing else: the older day leaves the file
        // entirely, so a holes-count taken over the exported subset would fall to zero.
        val newestDay = shardOf(midnight + dayB + 60_000L)
        val budget = records.filter { shardOf(it.timestampMillis) == newestDay }.sumOf { jsonlSize(it) }
        val truncated = success(builder(maxJsonlBytes = budget).buildReport())
        assertEquals("the older day is not in the file", 1, truncated.summary.records)
        assertEquals(listOf(shardOf(midnight + 60_000L)), truncated.summary.droppedShards)

        val entries = readEntries(truncated.summary.file)
        val integrity = json.parseToJsonElement(entryText(entries, "summary.json"))
            .jsonObject.getValue("integrity").jsonObject
        assertEquals(
            "the loss is a property of the ledger, not of what this file chose to include",
            1,
            integrity.getValue("recordsLost").jsonPrimitive.int
        )
        assertEquals(
            1,
            json.parseToJsonElement(entryText(entries, "manifest.json"))
                .jsonObject.getValue("recordsLost").jsonPrimitive.int
        )
    }

    // ------------------------------------------------------------------ fully vs partly excluded days

    @Test
    fun `a day that is cut in the middle is reported separately from a day that is dropped`() = runBlocking {
        val store = store()
        append(
            store,
            callEvent(startedAt = midnight + 60_000L),
            callEvent(startedAt = midnight + 120_000L),
            sessionId = 1L
        )
        append(
            store,
            callEvent(startedAt = midnight + dayB + 60_000L),
            callEvent(startedAt = midnight + dayB + 120_000L),
            sessionId = 2L
        )
        append(store, callEvent(startedAt = midnight + 2 * dayB + 60_000L), sessionId = 3L)

        val records = store.read().records
        val newest = records.filter { shardOf(it.timestampMillis) == shardOf(midnight + 2 * dayB + 60_000L) }
        val middle = records.filter { shardOf(it.timestampMillis) == shardOf(midnight + dayB + 60_000L) }
        val budget = newest.sumOf { jsonlSize(it) } + jsonlSize(middle.maxByOrNull { it.timestampMillis }!!)

        val report = success(builder(maxJsonlBytes = budget).buildReport())
        assertEquals("the newest day plus the newest record of the middle day", 2, report.summary.records)
        assertEquals(
            "the middle day is partly here, so it is not a dropped day",
            listOf(shardOf(midnight + 60_000L)),
            report.summary.droppedShards
        )
        assertEquals(
            listOf(shardOf(midnight + dayB + 60_000L)),
            report.summary.partiallyIncludedShards
        )
        assertTrue(report.summary.truncated)

        val integrity = json.parseToJsonElement(
            entryText(readEntries(report.summary.file), "summary.json")
        ).jsonObject.getValue("integrity").jsonObject
        assertEquals(
            listOf(shardOf(midnight + 60_000L)),
            integrity.getValue("shardsFullyExcludedForSize").jsonArray.map { it.jsonPrimitive.content }
        )
        assertEquals(
            listOf(shardOf(midnight + dayB + 60_000L)),
            integrity.getValue("shardsPartiallyIncludedForSize").jsonArray.map { it.jsonPrimitive.content }
        )
        assertFalse(
            "a cut file is not the same thing as an unreadable ledger",
            integrity.getValue("readIncomplete").jsonPrimitive.content.toBoolean()
        )
    }

    // ------------------------------------------------------------------ shard read failures (store level)

    @Test
    fun `a shard the store cannot read is named, not treated as an empty file`() = runBlocking {
        // Two real shards on a real directory; the failure is injected at the one place the store reads a
        // file, so the store's own error path is what runs - not a whole source that refuses to work.
        val directory = ledgerDir()
        val writer = store()
        append(writer, callEvent(startedAt = midnight + 60_000L), sessionId = 1L)
        append(writer, callEvent(startedAt = midnight + dayB + 60_000L), sessionId = 2L)
        val broken = writer.shards().last().name

        val faulty = TrafficLedgerStore(
            directoryProvider = { directory },
            clock = { clockMillis },
            linesReader = { file ->
                if (file.name == broken) throw IOException("the card said no")
                file.readLines()
            }
        )

        val read = faulty.read()
        assertEquals("the readable shard's record is still there", 1, read.records.size)
        assertTrue("the unreadable shard is named", read.isIncomplete)
        assertEquals(broken, read.unreadableShards.single())
        assertEquals("an unreadable file is not a malformed line", 0, read.malformedLines)

        // The status screen must not render this as an empty ledger.
        val status = builder(source = TrafficLedgerSource.Store(faulty)).status()
        assertEquals(1, status.records)
        assertTrue(status.readIncomplete)
        assertEquals(1, status.unreadableShards.size)

        // And the report must say it is a lower bound, in the manifest and in the summary.
        val report = success(builder(source = TrafficLedgerSource.Store(faulty)).buildReport())
        assertTrue("the export states the incomplete read", report.summary.readIncomplete)
        val entries = readEntries(report.summary.file)
        val manifest = json.parseToJsonElement(entryText(entries, "manifest.json")).jsonObject
        assertTrue(manifest.getValue("readIncomplete").jsonPrimitive.content.toBoolean())
        assertEquals(
            listOf(read.unreadableShards.single()),
            manifest.getValue("unreadableShards").jsonArray.map { it.jsonPrimitive.content }
        )
        val integrity = json.parseToJsonElement(entryText(entries, "summary.json"))
            .jsonObject.getValue("integrity").jsonObject
        assertTrue(integrity.getValue("readIncomplete").jsonPrimitive.content.toBoolean())
        assertEquals(
            1,
            integrity.getValue("unreadableShards").jsonArray.size
        )
        assertTrue("the archive is still produced, but labelled", report.summary.file.exists())
    }

    @Test
    fun `a shard the filesystem refuses is reported by the real store`() = runBlocking {
        // The genuine failure, with no seam: a file the process may list but not read. GitHub's runner is
        // not root, so it exercises this; a root sandbox cannot, and says so instead of pretending.
        val store = store()
        append(store, callEvent(startedAt = midnight + 60_000L), sessionId = 1L)
        append(store, callEvent(startedAt = midnight + dayB + 60_000L), sessionId = 2L)
        val shard = store.shards().last()
        assertTrue("could not make the shard unreadable", shard.setReadable(false))
        try {
            assumeFalse("this account can read anything; the OS failure cannot be reproduced", shard.canRead())

            val read = store.read()
            assertTrue("the store must not turn an unreadable file into an empty one", read.isIncomplete)
            assertEquals(shard.name, read.unreadableShards.single())
            assertEquals(1, read.records.size)
        } finally {
            shard.setReadable(true)
        }
    }

    // ------------------------------------------------------------------ deletion is verified

    @Test
    fun `a deletion that leaves a shard behind is not reported as success`() = runBlocking {
        val store = store()
        append(store, callEvent(startedAt = midnight + 60_000L), sessionId = 1L)
        append(store, callEvent(startedAt = midnight + dayB + 60_000L), sessionId = 2L)
        assertEquals(2, store.shards().size)

        // A ledger whose deletion only half-works and which cannot verify the result: the builder must pass
        // the failure on instead of turning "some files went away" into a success.
        val halfDeleted = object : TrafficLedgerSource {
            override suspend fun read(): TrafficLedgerReadResult = store.read()
            override fun shards(): List<File> = store.shards()
            override suspend fun deleteAllVerified(): Boolean {
                store.shards().first().delete()
                return false
            }
        }

        assertFalse(
            "one shard still on disk means the action did not complete",
            builder(source = halfDeleted).deleteLocalData()
        )
        assertEquals(1, store.shards().size)
    }

    @Test
    fun `a deletion that leaves a report behind is not reported as success`() = runBlocking {
        val store = store()
        append(store, callEvent())
        val report = success(builder().buildReport())

        // A directory where a report file was expected: the file delete cannot remove it, and a success
        // that nobody checked would have hidden it.
        val stuck = File(reportDir(), "stuck.zip")
        assertTrue(stuck.mkdirs())
        File(stuck, "inside.txt").writeText("still here")

        assertFalse(builder().deleteLocalData())
        assertEquals("the ledger itself was deleted", 0, store.shards().size)
        assertTrue("and the failure is about what remains", stuck.exists())
    }

    // ------------------------------------------------------------------ strict listing during deletion

    @Test
    fun `the three listing states are told apart`() = runBlocking {
        val directory = ledgerDir()

        // Absent: nothing was ever written, and a readable parent proves the path is really not there.
        assertEquals(StrictDirectoryListing.Absent, store().listShardsStrict())
        assertTrue("a path that is genuinely gone means nothing is left", store().listShardsStrict().isProvenEmpty)

        // Present and empty: the directory exists and holds no shard.
        assertTrue(directory.mkdirs())
        val empty = store().listShardsStrict()
        assertTrue("an existing directory is listed, not assumed", empty is StrictDirectoryListing.Present)
        assertTrue((empty as StrictDirectoryListing.Present).files.isEmpty())
        assertTrue(empty.isProvenEmpty)

        // Failed: something occupies the path that cannot be listed as a directory.
        assertTrue(directory.delete())
        directory.writeText("not a directory")
        val failed = store().listShardsStrict()
        assertTrue("a path that cannot be listed is not an empty listing", failed is StrictDirectoryListing.Failed)
        assertFalse("a failed listing is never proof of an empty directory", failed.isProvenEmpty)
    }

    @Test
    fun `a ledger directory that cannot be inspected is not a successful deletion`() = runBlocking {
        val store = store()
        append(store, callEvent())

        val directory = ledgerDir()
        assertTrue(directory.deleteRecursively())
        // The path now exists but cannot be listed: the deletion cannot be verified, whatever happened to
        // the shard that used to be there.
        directory.writeText("not a directory")

        assertFalse(
            "an unverifiable deletion must not be reported as success",
            store.deleteAllVerified()
        )
    }

    @Test
    fun `a ledger directory the filesystem refuses to list cannot verify a deletion`() = runBlocking {
        // The other real shape of the same failure: the directory is there but cannot be listed at all.
        val store = store()
        append(store, callEvent())
        val directory = ledgerDir()
        assertTrue(directory.setReadable(false))
        try {
            assumeFalse("this account can read anything; the OS refusal cannot be reproduced", directory.canRead())
            assertFalse("an unlistable directory proves nothing", store.deleteAllVerified())
        } finally {
            directory.setReadable(true)
        }
    }

    @Test
    fun `a report directory that cannot be inspected is not a successful deletion`() = runBlocking {
        val store = store()
        append(store, callEvent())
        reportDir().parentFile?.mkdirs()
        reportDir().writeText("not a directory")

        assertFalse(builder().deleteLocalData())
        assertEquals("the ledger half still happened", 0, store.shards().size)
        assertTrue("and the unverifiable half is left as it was", reportDir().isFile)
    }

    @Test
    fun `directories that are genuinely absent count as cleared`() = runBlocking {
        assertFalse("no ledger directory was ever created", ledgerDir().exists())
        assertFalse("no report directory was ever created", reportDir().exists())

        assertTrue("nothing to delete is a completed deletion", builder().deleteLocalData())
    }

    @Test
    fun `an emptied directory that stays on disk is still a verified deletion`() = runBlocking {
        val store = store()
        append(store, callEvent())
        val report = success(builder().buildReport())
        assertTrue(report.summary.file.exists())

        assertTrue(builder().deleteLocalData())
        assertTrue("the ledger directory remains, and that is fine", ledgerDir().exists())
        assertTrue("so does the report directory", reportDir().exists())
        assertEquals("but no shard is left in it", 0, store.shards().size)
        assertFalse("and no archive", report.summary.file.exists())
        assertTrue(reportDir().listFiles().isNullOrEmpty())
    }

    // ------------------------------------------------------------------ configuration kept honest

    @Test
    fun `the provider exposes only the report cache and is not exported`() {
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

        val manifest = File(root, "AndroidManifest.xml").readText()
        assertTrue(
            "the report provider is declared",
            manifest.contains("TrafficReportFileProvider")
        )
        assertTrue(
            "with its own authority",
            manifest.contains("\${applicationId}.trafficreport")
        )
        val providerBlock = manifest.substringAfter("TrafficReportFileProvider")
            .substringBefore("</provider>")
        assertTrue("not exported", providerBlock.contains("android:exported=\"false\""))
        assertTrue("granting uri permissions", providerBlock.contains("android:grantUriPermissions=\"true\""))

        val paths = File(root, "res/xml/traffic_report_paths.xml").readText()
        assertTrue("the report directory is exposed", paths.contains("traffic-reports/"))
        assertFalse("nothing else is exposed", paths.contains("files-path"))
    }

    @Test
    fun `the debug-only receiver stays out of the production source set`() {
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val mainSources = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }
        assertFalse(
            "production code must not reference the debug receiver",
            mainSources.contains("TrafficLedgerStatsReceiver")
        )
        assertFalse(
            "production code must not write into the debug export directory",
            mainSources.contains("debug-export")
        )
        val debugDir = listOf(File("src/debug"), File("app/src/debug")).firstOrNull { it.isDirectory }
        assertNotNull("the debug source set still exists for headless field runs", debugDir)
        assertTrue(
            "the receiver lives only there",
            debugDir!!.walkTopDown().any { it.name == "TrafficLedgerStatsReceiver.kt" }
        )
    }
}
