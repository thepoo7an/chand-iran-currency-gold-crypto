package ir.thepoo7an.chand

import ir.thepoo7an.chand.sourcemonitor.SourceChecks
import ir.thepoo7an.chand.sourcemonitor.SourceMonitor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The scheduled source monitor (`.github/workflows/source-monitor.yml`): fetches every live price source
 * the app reads and runs the app's real parsers on the answers ([SourceChecks], [SourceMonitor]).
 *
 * **Skipped unless `LIVE_SOURCE_CHECK=true`**, so the normal unit-test run never touches the network.
 * It never fails on what it finds: it writes a JSON report to `LIVE_SOURCE_REPORT` (default
 * `build/source-monitor/report.json`) and the workflow decides from that report whether to open, update
 * or close the `source-monitor` issue. A missing report means the monitor itself did not run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class LiveSourceMonitorTest {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** The same request headers the app sends (NetworkConfig.sharedClient). */
    private fun get(url: String): SourceMonitor.HttpAnswer {
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            return SourceMonitor.HttpAnswer(
                code = response.code,
                body = response.body?.string().orEmpty(),
                contentType = response.header("Content-Type"),
                server = response.header("Server"),
                cfMitigated = response.header("cf-mitigated")
            )
        }
    }

    /** One retry after a network error: a single dropped connection is not a finding. */
    private fun getWithRetry(url: String): SourceMonitor.HttpAnswer =
        try {
            get(url)
        } catch (first: java.io.IOException) {
            Thread.sleep(3_000L)
            get(url)
        }

    @Test
    fun liveSources() {
        assumeTrue(
            "live source check disabled (set LIVE_SOURCE_CHECK=true)",
            System.getenv("LIVE_SOURCE_CHECK") == "true"
        )
        val now = System.currentTimeMillis()
        val report = SourceMonitor.run(SourceChecks.liveEndpoints(now), now, this::getWithRetry)
        val out = File(System.getenv("LIVE_SOURCE_REPORT")?.takeIf { it.isNotBlank() } ?: "build/source-monitor/report.json")
        out.absoluteFile.parentFile?.mkdirs()
        out.writeText(SourceMonitor.toJson(report))
        println("source monitor: verified=${report.verifiedCount} failures=${report.realFailures.size} unreachable=${report.unreachable.size} -> ${out.absolutePath}")
        report.realFailures.forEach { println("FAILURE: $it") }
        report.unreachable.forEach { println("UNREACHABLE: $it") }
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
