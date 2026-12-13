package ir.thepoo7an.chand.debug

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Proves the debug-only statistics export on the JVM.
 *
 * The ADB broadcast itself needs a device, but everything the receiver does once it fires - the snapshot's
 * content, its honesty about a cold process, the atomic write, the retention of old snapshots, and the fact
 * that an unrelated intent writes nothing - is testable here and is what could silently be wrong.
 *
 * This test lives in `src/testDebug/`, the same source set as the code it covers: it is compiled only for
 * the debug unit-test variants, so `testReleaseUnitTest` (and a release APK) never see either.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrafficLedgerStatsExportTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun exportDirectory(): File = File(context.filesDir, TrafficLedgerStatsExport.DIRECTORY_NAME)

    private fun snapshots(): List<File> = exportDirectory()
        .listFiles()
        ?.filter { it.name.endsWith(TrafficLedgerStatsExport.FILE_SUFFIX) }
        ?.sortedBy { it.name }
        .orEmpty()

    @Before
    fun cleanUp() {
        exportDirectory().deleteRecursively()
    }

    private fun stats(
        written: Long = 7L,
        failed: Long = 1L,
        queueFull: Long = 2L,
        sizeCap: Long = 3L,
        duplicates: Long = 4L,
        pruned: Int = 1,
        lastWrite: Long = 1_795_737_600_000L
    ) = TrafficLedgerStats(
        writtenRecords = written,
        failedWrites = failed,
        droppedQueueFull = queueFull,
        droppedSizeCap = sizeCap,
        rejectedDuplicates = duplicates,
        prunedShards = pruned,
        lastSuccessfulWriteAtMillis = lastWrite
    )

    @Test
    fun `the snapshot carries every counter and no traffic content`() {
        val file = TrafficLedgerStatsExport.export(context, stats(), recorderRunning = true, nowMillis = 5L)

        assertNotNull("the export must produce a file", file)
        val root = Json.parseToJsonElement(file!!.readText()).jsonObject
        assertEquals(
            "export format is versioned separately from the ledger schema",
            TrafficLedgerStatsExport.EXPORT_VERSION,
            root.getValue("exportVersion").jsonPrimitive.int
        )
        assertEquals(5L, root.getValue("generatedAtMillis").jsonPrimitive.long)
        assertTrue("the recorder state is stated", root.getValue("recorderRunning").jsonPrimitive.content.toBoolean())
        assertTrue("the ledger policy is stated", root.getValue("ledgerEnabled").jsonPrimitive.content.toBoolean())
        assertEquals(
            TrafficLedgerPolicy.RETENTION_DAYS,
            root.getValue("retentionDays").jsonPrimitive.int
        )

        val counters = root.getValue("stats").jsonObject
        assertEquals(7L, counters.getValue("writtenRecords").jsonPrimitive.long)
        assertEquals(1L, counters.getValue("failedWrites").jsonPrimitive.long)
        assertEquals(2L, counters.getValue("droppedQueueFull").jsonPrimitive.long)
        assertEquals(3L, counters.getValue("droppedSizeCap").jsonPrimitive.long)
        assertEquals(4L, counters.getValue("rejectedDuplicates").jsonPrimitive.long)
        assertEquals(1, counters.getValue("prunedShards").jsonPrimitive.int)

        // Privacy is a property of the shape: there is no field for a URL, a host, a route, a header, a
        // cookie, a token, a query or a body anywhere in the snapshot.
        val forbidden = listOf("url", "uri", "host", "route", "path", "header", "cookie", "token",
            "credential", "body", "query", "queryString", "sigma", "auth")
        val keys = root.keys + counters.keys
        keys.forEach { key ->
            val lower = key.lowercase()
            forbidden.forEach { word ->
                assertFalse("the snapshot must not carry a '$word' field (found '$key')", lower.contains(word))
            }
        }
    }

    @Test
    fun `a cold process is labelled as a cold process, not as a clean bill of health`() {
        // A broadcast can start the process: the counters are then zero for a ledger that just started.
        val file = TrafficLedgerStatsExport.export(
            context,
            TrafficLedgerStats(),
            recorderRunning = false,
            nowMillis = 9L
        )

        assertNotNull(file)
        val root = Json.parseToJsonElement(file!!.readText()).jsonObject
        assertEquals(0L, root.getValue("stats").jsonObject.getValue("writtenRecords").jsonPrimitive.long)
        assertFalse(root.getValue("recorderRunning").jsonPrimitive.content.toBoolean())
        val caveat = root.getValue("caveat").jsonPrimitive.content
        assertTrue("the caveat must name the cold-process problem", caveat.contains("cold", ignoreCase = true))
        assertTrue("the caveat must point at the shards", caveat.contains("shard", ignoreCase = true))
    }

    @Test
    fun `only the newest snapshots are kept`() {
        repeat(TrafficLedgerStatsExport.KEEP_SNAPSHOTS + 2) { index ->
            TrafficLedgerStatsExport.export(context, stats(), recorderRunning = true, nowMillis = 100L + index)
        }

        val files = snapshots()
        assertEquals(
            "a long field test cannot fill the storage with snapshots",
            TrafficLedgerStatsExport.KEEP_SNAPSHOTS,
            files.size
        )
        assertTrue("the newest snapshot survives", files.last().name.contains("106"))
        assertFalse("the oldest snapshot is gone", files.any { it.name.contains("100") })
    }

    @Test
    fun `an intent that is not ours writes nothing`() {
        TrafficLedgerStatsReceiver().onReceive(context, Intent("ir.thepoo7an.chand.debug.SOMETHING_ELSE"))

        assertFalse("an unrelated broadcast must not create the directory", exportDirectory().exists())
        assertTrue(snapshots().isEmpty())
    }
}
