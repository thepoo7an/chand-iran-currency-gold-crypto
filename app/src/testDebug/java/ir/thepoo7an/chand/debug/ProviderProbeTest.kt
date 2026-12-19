package ir.thepoo7an.chand.debug

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.traffic.NetworkFailureReason
import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Proves the debug-only provider probe without touching the network.
 *
 * The requests themselves need a device and a real connection; what can silently be wrong here is everything
 * around them: a target whose URL still contains a `{placeholder}` (a request that would fail for the wrong
 * reason and look like a dead provider), a provider that is not sampled at all, a result file that cannot be
 * read back, or a probe that leaks its payload into the export. Each of those is asserted below.
 *
 * Lives in `src/testDebug/`, the source set of the code it covers: `testReleaseUnitTest` and a release APK
 * never compile it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProviderProbeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun exportDirectory(): File = File(context.filesDir, ProviderProbeExport.DIRECTORY_NAME)

    @Test
    fun `every target is an https URL with no placeholder left in it`() {
        val nowSec = 1_800_000_000L
        val targets = ProviderProbe.targets(nowSec)

        assertTrue("the probe must visit something", targets.isNotEmpty())
        for (target in targets) {
            assertTrue("${target.label} is not https", target.url.startsWith("https://"))
            assertFalse("${target.label} still has a placeholder: ${target.url}", target.url.contains("{"))
            assertFalse("${target.label} still has a placeholder: ${target.url}", target.url.contains("}"))
            assertTrue("${target.label} has no host", target.url.length > "https://".length)
        }
    }

    @Test
    fun `the probe samples every provider the report breaks down by`() {
        val providers = ProviderProbe.targets(1_800_000_000L).map { it.providerId }.toSet()

        assertTrue(providers.contains(ProviderHealth.WALLEX))
        assertTrue(providers.contains(ProviderHealth.BITPIN))
        assertTrue(providers.contains(ProviderHealth.NOBITEX))
        assertTrue(providers.contains(ProviderHealth.TGJU))
    }

    @Test
    fun `the two routes the field report could not judge are both probed`() {
        val labels = ProviderProbe.targets(1_800_000_000L).map { it.label }

        // 100 % failure in the field, but only ever reached right after Wallex had already failed, so the
        // number said nothing about the endpoint. Sampling them on their own is the whole point of the probe.
        assertTrue(labels.contains("bitpin/candles"))
        assertTrue(labels.contains("nobitex/udf/history"))
    }

    @Test
    fun `the time window really moves with the clock`() {
        val early = ProviderProbe.targets(1_800_000_000L).single { it.label == "wallex/udf/history" }
        val late = ProviderProbe.targets(1_800_086_400L).single { it.label == "wallex/udf/history" }

        assertFalse("a frozen window would measure a cached response", early.url == late.url)
        assertTrue(late.url.contains("to=1800086400"))
    }

    @Test
    fun `a body is only called json when it starts like json`() {
        assertTrue(ProviderProbe.looksLikeJson("{\"a\":1}"))
        assertTrue(ProviderProbe.looksLikeJson("  \n[1,2,3]"))
        assertFalse("an HTML challenge page is not JSON", ProviderProbe.looksLikeJson("<html>"))
        assertFalse(ProviderProbe.looksLikeJson("   "))
        assertFalse(ProviderProbe.looksLikeJson(""))
    }

    @Test
    fun `a run survives a round trip and carries no payload`() {
        val run = ProviderProbeExport.Run(
            startedAtMillis = 1L,
            finishedAtMillis = 2L,
            results = listOf(
                ProviderProbe.Result(
                    providerId = ProviderHealth.WALLEX,
                    label = "wallex/udf/history",
                    outcome = "IO_FAILURE",
                    durationMillis = 12L,
                    failureReason = NetworkFailureReason.UNKNOWN_HOST.name,
                    failureClass = "UnknownHostException"
                ),
                ProviderProbe.Result(
                    providerId = ProviderHealth.BITPIN,
                    label = "bitpin/candles",
                    outcome = "SUCCESS",
                    statusCode = 200,
                    bodyBytes = 987,
                    durationMillis = 240L,
                    looksLikeJson = true
                )
            )
        )

        val encoded = Json.encodeToString(run)
        assertFalse("a body must never be written", encoded.contains("close"))
        val decoded = Json.decodeFromString<ProviderProbeExport.Run>(encoded)

        assertEquals(ProviderProbeExport.PROBE_VERSION, decoded.probeVersion)
        assertEquals(2, decoded.results.size)
        assertEquals(12L, decoded.results[0].durationMillis)
        assertEquals("UnknownHostException", decoded.results[0].failureClass)
        assertNull(decoded.results[0].statusCode)
        assertEquals(200, decoded.results[1].statusCode ?: -1)
        assertTrue(decoded.results[1].looksLikeJson)
    }

    @Test
    fun `writing a run keeps the newest files and drops the older ones`() {
        exportDirectory().deleteRecursively()

        for (index in 1..(ProviderProbeExport.KEEP_RUNS + 2)) {
            val file = ProviderProbeExport.export(
                context = context,
                run = ProviderProbeExport.Run(
                    startedAtMillis = index.toLong(),
                    finishedAtMillis = index.toLong(),
                    results = emptyList()
                )
            )
            assertNotNull("run $index wrote nothing", file)
        }

        val kept = exportDirectory()
            .listFiles()
            ?.filter { it.name.startsWith(ProviderProbeExport.FILE_PREFIX) }
            ?.sortedBy { it.name }
            .orEmpty()

        assertEquals(ProviderProbeExport.KEEP_RUNS, kept.size)
        // The retention keeps the newest, not the oldest: a field test must not lose today's run.
        assertTrue(kept.last().name.contains("${ProviderProbeExport.KEEP_RUNS + 2}"))
    }

    @Test
    fun `the exported file is readable json with a version`() {
        exportDirectory().deleteRecursively()
        val file = ProviderProbeExport.export(
            context = context,
            run = ProviderProbeExport.Run(startedAtMillis = 7L, finishedAtMillis = 9L, results = emptyList())
        )

        assertNotNull(file)
        val root = Json.parseToJsonElement(requireNotNull(file).readText()).jsonObject
        assertEquals(ProviderProbeExport.PROBE_VERSION, root["probeVersion"]?.jsonPrimitive?.int ?: -1)
        assertEquals(9L, root["finishedAtMillis"]?.jsonPrimitive?.content?.toLong() ?: -1L)
    }

    @Test
    fun `an unrelated broadcast is ignored`() {
        exportDirectory().deleteRecursively()

        ProviderProbeReceiver().onReceive(
            context,
            Intent("ir.thepoo7an.chand.debug.SOMETHING_ELSE")
                .setClassName(context.packageName, ProviderProbeReceiver::class.java.name)
        )

        assertTrue(
            "a stray intent must not fire a single network request",
            exportDirectory().listFiles().isNullOrEmpty()
        )
    }
}
