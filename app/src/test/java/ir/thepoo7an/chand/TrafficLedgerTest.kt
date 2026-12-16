package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.traffic.BodyReadState
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOperationOutcome
import ir.thepoo7an.chand.network.traffic.TrafficOperationSample
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCallRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCounterRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecorder
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecords
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerSchema
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStore
import ir.thepoo7an.chand.network.traffic.ledger.TrafficOperationRecord
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The S2 ledger on a real filesystem: what is written, what is refused, what is deleted and what a failure
 * looks like.
 *
 * The properties these tests defend are the ones that would be invisible until a field device lost data:
 * a restart keeps reading what the previous run wrote; a batch that fails is reported as a failure instead of
 * being counted as written; retention deletes whole expired days and never a record inside the window; one
 * event is one line even if it is handed in twice; and the network path never notices the ledger at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class TrafficLedgerTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    /** 2026-11-27T00:00:00Z: a clean UTC midnight, so day boundaries in these tests are exact. */
    private val midnight = 1_795_737_600_000L

    private var clockMillis = midnight

    private fun directory(): File = File(tmpDir.root, "traffic_ledger")

    private fun store(): TrafficLedgerStore = TrafficLedgerStore(
        directoryProvider = { directory() },
        clock = { clockMillis }
    )

    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun recorder(
        store: TrafficLedgerStore,
        scope: CoroutineScope,
        sessionId: Long = 1L
    ) = TrafficLedgerRecorder(store = store, scope = scope, sessionId = sessionId, clock = { clockMillis })

    private fun callEvent(
        startedAt: Long = clockMillis,
        origin: TrafficOrigin? = TrafficOrigin.WIDGET_SYNC,
        operationId: Long? = 42L,
        route: String = "/v1/markets",
        decoded: Long = 120L,
        encoded: Long = 80L
    ) = TrafficEvent.Call(
        NetworkTrafficSample(
            providerId = "wallex",
            host = "api.wallex.ir",
            route = route,
            method = "GET",
            statusCode = 200,
            attempt = 1,
            redirectHops = 1,
            encodedBodyBytes = encoded,
            decodedBodyBytes = decoded,
            durationMillis = 30L,
            outcome = NetworkTrafficOutcome.SUCCESS,
            startedAtEpochMillis = startedAt,
            origin = origin,
            operationId = operationId,
            bodyState = BodyReadState.READ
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

    @After
    fun cleanUp() {
        NetworkTrafficRecorder.uninstall()
    }

    // ------------------------------------------------------------------ persisting each category

    @Test
    fun `every category is persisted and read back with its own fields`() = runBlocking {
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()

        recorder.offer(callEvent())
        recorder.offer(operationEvent())
        recorder.offer(TrafficEvent.Counter(TrafficCounter.SNAPSHOT_REFRESH_EXECUTED, TrafficOrigin.FOREGROUND_REFRESH))
        recorder.close()
        scope.cancel()

        val read = store.read()
        assertEquals(0, read.malformedLines)
        assertEquals(0, read.unsupportedRecords)
        assertEquals(3, read.records.size)

        val call = read.records.filterIsInstance<TrafficCallRecord>().single()
        assertEquals("api.wallex.ir", call.host)
        assertEquals("/v1/markets", call.route)
        assertEquals(80L, call.encodedBodyBytes)
        assertEquals(120L, call.decodedBodyBytes)
        assertEquals(1, call.redirectHops)
        assertEquals(42L, call.operationId)
        assertEquals(BodyReadState.READ, call.bodyState)

        val operation = read.records.filterIsInstance<TrafficOperationRecord>().single()
        assertEquals(42L, operation.operationId)
        assertEquals(4, operation.callCount)
        assertEquals(TrafficOrigin.USER_MANUAL, operation.origin)

        val counter = read.records.filterIsInstance<TrafficCounterRecord>().single()
        assertEquals(TrafficCounter.SNAPSHOT_REFRESH_EXECUTED, counter.counter)
        assertEquals(TrafficOrigin.FOREGROUND_REFRESH, counter.origin)
        assertEquals(1, counter.value)

        // The categories are stored and read as three types; a reader cannot mistake one for another.
        assertEquals(1, store.readCalls().records.size)
        assertEquals(1, store.readOperations().records.size)
        assertEquals(1, store.readCounters().records.size)
    }

    @Test
    fun `an unknown origin is preserved as null, not filled in`() = runBlocking {
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()

        recorder.offer(callEvent(origin = null, operationId = null))
        recorder.offer(TrafficEvent.Counter(TrafficCounter.DEDUPE_WAITER, null))
        recorder.close()
        scope.cancel()

        val read = store.read()
        assertNull(read.records.filterIsInstance<TrafficCallRecord>().single().origin)
        assertNull(read.records.filterIsInstance<TrafficCallRecord>().single().operationId)
        assertNull(read.records.filterIsInstance<TrafficCounterRecord>().single().origin)
    }

    // ------------------------------------------------------------------ restart

    @Test
    fun `a new process run reads what the previous run wrote and adds to it`() = runBlocking {
        val scope = scope()
        val store = store()

        val first = recorder(store, scope, sessionId = 1L)
        first.start()
        first.offer(callEvent())
        first.close()

        // A restart is a new session over the same files: nothing is truncated, nothing is confused.
        clockMillis = midnight + TrafficLedgerPolicy.MILLIS_PER_DAY
        val second = recorder(store, scope, sessionId = 2L)
        second.start()
        second.offer(callEvent())
        second.close()
        scope.cancel()

        val records = store().read().records
        assertEquals(2, records.size)
        assertEquals(setOf(1L, 2L), records.map { it.sessionId }.toSet())
        assertEquals("1-1", records[0].recordId)
        assertEquals("2-1", records[1].recordId)
        assertEquals(2, store().shards().size)
    }

    // ------------------------------------------------------------------ concurrency

    @Test
    fun `concurrent producers never corrupt a shard`() = runBlocking {
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()

        withContext(Dispatchers.Default) {
            (1..8).map {
                async {
                    repeat(25) {
                        recorder.offer(callEvent())
                    }
                }
            }.awaitAll()
        }
        recorder.close()
        scope.cancel()

        val read = store.read()
        assertEquals(200, read.records.size)
        assertEquals("not one torn line", 0, read.malformedLines)
        assertEquals(200, read.records.map { it.recordId }.toSet().size)
    }

    @Test
    fun `two writers over one directory do not interleave their batches`() = runBlocking {
        val scope = scope()
        val store = store()
        val first = recorder(store, scope, sessionId = 11L)
        val second = recorder(store, scope, sessionId = 12L)
        first.start()
        second.start()

        withContext(Dispatchers.Default) {
            listOf(first, second).map { writer ->
                async {
                    repeat(50) { writer.offer(callEvent()) }
                }
            }.awaitAll()
        }
        first.close()
        second.close()
        scope.cancel()

        val read = store.read()
        assertEquals(100, read.records.size)
        assertEquals(0, read.malformedLines)
        assertEquals(2, read.records.map { it.sessionId }.toSet().size)
    }

    // ------------------------------------------------------------------ retention

    @Test
    fun `retention deletes whole expired days and keeps everything inside the window`() = runBlocking {
        val store = store()
        val tenDaysAgo = midnight - 10 * TrafficLedgerPolicy.MILLIS_PER_DAY
        val sixDaysAgo = midnight - 6 * TrafficLedgerPolicy.MILLIS_PER_DAY
        seedDay(store, tenDaysAgo, sessionId = 1L)
        seedDay(store, sixDaysAgo, sessionId = 2L)
        seedDay(store, midnight, sessionId = 3L)

        val result = store.prune(nowMillis = midnight)

        assertEquals(
            listOf(TrafficLedgerPolicy.shardName(tenDaysAgo)),
            result.deletedShards
        )
        assertFalse(result.keptShards.contains(TrafficLedgerPolicy.shardName(tenDaysAgo)))
        assertTrue(result.keptShards.contains(TrafficLedgerPolicy.shardName(sixDaysAgo)))
        assertTrue(result.keptShards.contains(TrafficLedgerPolicy.shardName(midnight)))

        val cutoff = TrafficLedgerPolicy.retentionCutoffMillis(midnight)
        val kept = store.read().records
        assertEquals("two whole days survive", 2, kept.size)
        assertTrue("nothing newer than the cutoff was deleted", kept.all { it.timestampMillis >= cutoff })
    }

    @Test
    fun `a day that starts exactly at the cutoff is kept`() = runBlocking {
        val store = store()
        // The shard that *ends* at the cutoff, and the one that ends one millisecond before it.
        val exactlyTheCutoff = midnight - TrafficLedgerPolicy.RETENTION_DAYS * TrafficLedgerPolicy.MILLIS_PER_DAY
        val oneDayTooOld = exactlyTheCutoff - TrafficLedgerPolicy.MILLIS_PER_DAY
        seedDay(store, exactlyTheCutoff, sessionId = 1L)
        seedDay(store, oneDayTooOld, sessionId = 2L)

        val result = store.prune(nowMillis = midnight)

        assertTrue(result.keptShards.contains(TrafficLedgerPolicy.shardName(exactlyTheCutoff)))
        assertEquals(listOf(TrafficLedgerPolicy.shardName(oneDayTooOld)), result.deletedShards)
        assertEquals(1, store.read().records.size)
    }

    @Test
    fun `the day that holds now is never deleted`() = runBlocking {
        val store = store()
        // A clock that is somehow far in the past must not make "today" expired.
        seedDay(store, midnight, sessionId = 1L)

        val result = store.prune(nowMillis = midnight)

        assertTrue(result.deletedShards.isEmpty())
        assertEquals(1, store.read().records.size)
    }

    // ------------------------------------------------------------------ empty and broken

    @Test
    fun `an empty ledger reads as empty and does not create anything`() = runBlocking {
        val store = store()

        val read = store.read()
        assertTrue(read.records.isEmpty())
        assertEquals(0, read.malformedLines)
        assertTrue(store.shards().isEmpty())

        val pruned = store.prune(nowMillis = midnight)
        assertTrue(pruned.deletedShards.isEmpty())
        assertTrue(pruned.keptShards.isEmpty())
        assertEquals(0L, pruned.totalBytesAfter)
        assertFalse("reading must not create the directory", directory().exists())
    }

    @Test
    fun `a storage failure is reported, never thrown, and the ledger recovers`() = runBlocking {
        // The worst realistic failure: something that is not a directory sits where the ledger wants to write.
        val blockedPath = directory().apply { writeText("this is not a directory") }
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()

        recorder.offer(callEvent())
        recorder.flush()

        val stats = recorder.stats.value
        assertEquals("a failed append is not a successful write", 0L, stats.writtenRecords)
        assertTrue("the failure is counted", stats.failedWrites > 0)
        assertTrue(store.read().records.isEmpty())

        // The path becomes usable again: the next records are written and readable.
        assertTrue(blockedPath.delete())
        recorder.offer(callEvent())
        recorder.flush()

        assertEquals(1L, recorder.stats.value.writtenRecords)
        assertEquals(1, store.read().records.size)

        recorder.close()
        scope.cancel()
    }

    @Test
    fun `a record that is handed in twice is stored once`() = runBlocking {
        val store = store()
        val record = TrafficLedgerRecords.from(callEvent(), sessionId = 5L, seq = 1L, nowMillis = clockMillis)

        val first = store.append(listOf(record, record))
        assertEquals(1, first.written)
        assertEquals(1, first.rejectedAsDuplicate)
        assertNull(first.failure)

        val again = store.append(listOf(record))
        assertEquals(0, again.written)
        assertEquals(1, again.rejectedAsDuplicate)

        val shard = store.shards().single()
        assertEquals("one record, one line", 1, shard.readLines().count { it.isNotBlank() })
        assertEquals(1, store.read().records.size)
    }

    @Test
    fun `flush only returns once what it promised is on disk`() = runBlocking {
        // The writer takes a record off the queue before it writes it; a flush that merely sees an empty
        // queue would return too early and let the caller read stale numbers. One record at a time, always
        // flushed, must always be exactly one record on disk.
        val store = store()
        val scope = scope()
        val recorder = recorder(store, scope)
        recorder.start()

        repeat(25) { index ->
            recorder.offer(callEvent(startedAt = clockMillis + index))
            recorder.flush()
            assertEquals((index + 1).toLong(), recorder.stats.value.writtenRecords)
            assertEquals(index + 1, store.read().records.size)
        }

        recorder.close()
        scope.cancel()
    }

    @Test
    fun `a record that arrives out of sequence order is still written`() = runBlocking {
        val store = store()
        // Two producers racing: the higher sequence reaches the writer first. Nothing may be dropped for it.
        val later = TrafficLedgerRecords.from(callEvent(), sessionId = 9L, seq = 2L, nowMillis = clockMillis)
        val earlier = TrafficLedgerRecords.from(callEvent(), sessionId = 9L, seq = 1L, nowMillis = clockMillis)

        assertEquals(1, store.append(listOf(later)).written)
        val second = store.append(listOf(earlier))
        assertEquals(1, second.written)
        assertEquals(0, second.rejectedAsDuplicate)
        assertEquals(2, store.read().records.size)

        // ... while a genuine repeat of an already-written sequence is still recognised.
        val repeat = store.append(listOf(earlier))
        assertEquals(0, repeat.written)
        assertEquals(1, repeat.rejectedAsDuplicate)
        assertEquals(2, store.read().records.size)
    }

    @Test
    fun `lines from another version or another program are counted, not fatal`() = runBlocking {
        val store = store()
        val good = TrafficLedgerRecords.from(callEvent(), sessionId = 1L, seq = 1L, nowMillis = clockMillis)
        store.append(listOf(good))
        val shard = store.shards().single()
        // A complete record from a schema this build has never seen: the version is the only thing wrong
        // with it, so it must be counted as unsupported, not confused with a torn line.
        val newer = TrafficLedgerSchema.encode(good).replace(
            "\"v\":${TrafficLedgerSchema.CURRENT_VERSION}",
            "\"v\":${TrafficLedgerSchema.CURRENT_VERSION + 1}"
        )
        shard.appendText(listOf(newer, "not a ledger line", """{"v":1,"kind":"call","sessionId":8""").joinToString("\n") + "\n")

        val read = store.read()
        assertEquals(1, read.records.size)
        assertEquals(1, read.unsupportedRecords)
        assertEquals(2, read.malformedLines)
    }

    @Test
    fun `the size cap refuses new records instead of deleting recent ones`() = runBlocking {
        val store = store()
        // A sparse file of the cap's size: the guard must fire without writing 32 MiB of test data.
        val filler = File(directory().apply { mkdirs() }, TrafficLedgerPolicy.shardName(midnight - 86_400_000L))
        RandomAccessFile(filler, "rw").use { it.setLength(TrafficLedgerPolicy.MAX_TOTAL_BYTES) }

        val record = TrafficLedgerRecords.from(callEvent(), sessionId = 1L, seq = 1L, nowMillis = clockMillis)
        val result = store.append(listOf(record))

        assertEquals(0, result.written)
        assertEquals(1, result.rejectedOverSizeCap)
        assertNull(result.failure)
        assertEquals("recent data is never deleted to make room", 1, store.shards().size)

        // Removing the pressure lets the ledger write again, without waiting for a prune to refresh the cache.
        assertTrue(filler.delete())
        assertEquals(1, store.append(listOf(record)).written)
    }

    // ------------------------------------------------------------------ privacy, end to end

    @Test
    fun `a query string is not written to the disk`() = runBlocking {
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()

        recorder.offer(callEvent(route = "/v1/markets?token=secret&range=D7"))
        recorder.close()
        scope.cancel()

        val text = store.shards().single().readText()
        assertTrue(text.contains("/v1/markets"))
        assertFalse(text.contains("token"))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("D7"))
    }

    // ------------------------------------------------------------------ stats

    @Test
    fun `the counters distinguish written from failed from dropped`() = runBlocking {
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()

        recorder.offer(callEvent())
        recorder.offer(operationEvent())
        recorder.flush()

        val stats = recorder.stats.value
        assertEquals(2L, stats.writtenRecords)
        assertEquals(0L, stats.failedWrites)
        assertEquals(0L, stats.droppedQueueFull)
        assertEquals(0L, stats.droppedSizeCap)
        assertEquals(0L, stats.rejectedDuplicates)
        assertTrue("a successful write is stamped", stats.lastSuccessfulWriteAtMillis > 0L)

        recorder.close()
        scope.cancel()
    }

    // ------------------------------------------------------------------ the app-wide switch

    @Test
    fun `the facade starts once, installs the sink, and stops cleanly`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        // Start from a known state: another test class may have started the app-wide ledger already.
        TrafficLedger.stop()
        TrafficLedger.start(context)
        assertTrue(TrafficLedger.isRecording)
        assertTrue("measurement is only on while the ledger is installed", NetworkTrafficRecorder.isEnabled)

        TrafficLedger.start(context)
        assertTrue("starting twice is not starting twice", TrafficLedger.isRecording)

        TrafficLedger.stop()
        assertFalse(TrafficLedger.isRecording)
        assertFalse(NetworkTrafficRecorder.isEnabled)
    }

    // ------------------------------------------------------------------ the network path is untouched

    @Test
    fun `a recorded request still succeeds and lands in the ledger`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"ok\":true}"))
        server.start()
        val scope = scope()
        val store = store()
        val recorder = recorder(store, scope)
        recorder.start()
        NetworkTrafficRecorder.install(recorder.sink)
        try {
            val outcome = TrafficContext.withOrigin(TrafficOrigin.FOREGROUND_REFRESH) {
                NetworkConfig.executeGetWithRetry(url = server.url("/v1/markets").toString(), maxAttempts = 1)
            }
            assertTrue(outcome is NetworkOutcome.Success)

            // The sample is reported from OkHttp's own thread once the body is finished: wait for it.
            val deadline = System.currentTimeMillis() + 5_000L
            var calls = emptyList<TrafficCallRecord>()
            while (System.currentTimeMillis() < deadline) {
                recorder.flush()
                calls = store.read().records.filterIsInstance<TrafficCallRecord>()
                if (calls.isNotEmpty()) break
                delay(20L)
            }
            assertTrue("the ledger kept the call", calls.isNotEmpty())
            assertEquals(200, calls.first().statusCode)
            assertEquals("/v1/markets", calls.first().route)
            assertEquals(TrafficOrigin.FOREGROUND_REFRESH, calls.first().origin)
            assertEquals("{\"ok\":true}".length.toLong(), calls.first().decodedBodyBytes)
        } finally {
            recorder.close()
            scope.cancel()
            NetworkTrafficRecorder.uninstall()
            server.shutdown()
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Writes [count] records dated inside the day of [dayMillis], as its own session. */
    private suspend fun seedDay(store: TrafficLedgerStore, dayMillis: Long, sessionId: Long, count: Int = 1) {
        val records = (1..count).map { index ->
            TrafficLedgerRecords.from(
                event = callEvent(startedAt = dayMillis + index * 1_000L),
                sessionId = sessionId,
                seq = index.toLong(),
                nowMillis = dayMillis
            )
        }
        val result = store.append(records)
        assertNull("seeding the day $dayMillis must not fail", result.failure)
        assertEquals(count, result.written)
    }
}
