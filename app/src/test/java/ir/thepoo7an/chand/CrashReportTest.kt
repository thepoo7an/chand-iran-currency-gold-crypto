package ir.thepoo7an.chand

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.diagnostics.CrashLogInstaller
import ir.thepoo7an.chand.diagnostics.CrashReportStore
import ir.thepoo7an.chand.ui.strings.CrashReportStrings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The local crash report: what it stores, what it never stores, and that installing the handler cannot
 * change what the platform does with a crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class CrashReportTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clearReport() {
        CrashReportStore.delete(context)
    }

    @Test
    fun `nothing is stored until something crashes`() {
        assertNull(CrashReportStore.read(context))
        assertFalse(CrashReportStore.exists(context))
    }

    @Test
    fun `a written report carries the version, the API level and the stack trace`() {
        val boom = IllegalStateException("boom-42")
        assertTrue(CrashReportStore.write(context, "worker-7", boom, nowMillis = 1_764_000_000_000L))

        val text = CrashReportStore.read(context)
        assertTrue(text != null && text.isNotBlank())
        val report = text!!
        assertTrue(report.contains("version: "))
        assertTrue(report.contains("distribution: "))
        assertTrue(report.contains("android: API 36"))
        // Fixed clock -> fixed UTC timestamp, so this assertion is not time-dependent.
        assertTrue(report.contains("time: 2025-11-24 16:00:00Z"))
        assertTrue(report.contains("thread: worker-7"))
        assertTrue(report.contains("java.lang.IllegalStateException: boom-42"))
        assertTrue(report.contains("CrashReportTest"))
        assertTrue(CrashReportStore.exists(context))
    }

    @Test
    fun `the report never carries a device name, a file path with the package name in it, or a URL`() {
        val boom = IllegalStateException("boom-42")
        CrashReportStore.write(context, "main", boom, nowMillis = 1_764_000_000_000L)
        val report = CrashReportStore.read(context)!!

        // Only the header is ours: the stack trace below it is the platform's text and legitimately
        // mentions JUnit/Robolectric frames. So the header must be exactly the documented keys (the
        // title plus version/distribution/android/time/thread) and nothing that identifies the device.
        val header = report.substringBefore("\n\n")
        val keys = header.lines().drop(1).map { it.substringBefore(':') }
        assertEquals(listOf("version", "distribution", "android", "time", "thread"), keys)
        // Deliberate: Build.MODEL / Build.FINGERPRINT are not in the header (they identify a device far
        // better than a stack trace does), and nothing in the format asks the network or the prefs.
        // Filtered for blanks: `contains("")` is vacuously true and would make this test lie.
        listOf(android.os.Build.MODEL, android.os.Build.MANUFACTURER, android.os.Build.FINGERPRINT)
            .filter { it.isNotBlank() && it.length > 3 }
            .forEach { assertFalse("device identifier leaked: $it", header.contains(it)) }
        assertFalse(header.contains("http://"))
        assertFalse(header.contains("https://"))
        assertFalse(header.contains(context.packageName))
    }

    @Test
    fun `a pathological stack trace is cut at the ceiling instead of filling the disk`() {
        val huge = IllegalStateException("x".repeat(40_000))
        CrashReportStore.write(context, "main", huge, nowMillis = 1_764_000_000_000L)

        val report = CrashReportStore.read(context)!!
        assertTrue(report.length <= CrashReportStore.MAX_CHARS)
        assertTrue(report.startsWith("Nerkhnama crash report"))
    }

    @Test
    fun `a long trace keeps its beginning and its end, because the cause is at the end`() {
        // The middle is filler; the last line is the only part that explains the crash. A `take(n)` cut
        // kept the header and the outermost frames and threw the explanation away.
        val text = "HEAD-MARKER\n" + "f".repeat(50_000) + "\nCaused by: java.lang.IllegalStateException: TAIL-MARKER"

        val cut = CrashReportStore.truncate(text)

        assertTrue("ceiling exceeded", cut.length <= CrashReportStore.MAX_CHARS)
        assertTrue("head dropped", cut.startsWith("HEAD-MARKER"))
        assertTrue("cause dropped", cut.endsWith("TAIL-MARKER"))
        assertTrue("nothing says it was cut", cut.contains("middle omitted"))
    }

    @Test
    fun `a report that fits is not marked as cut`() {
        val text = "short enough"
        assertEquals(text, CrashReportStore.truncate(text))
    }

    @Test
    fun `URLs and e-mail addresses in the exception text are masked`() {
        val boom = IllegalStateException(
            "GET https://api.wallex.ir/v1/markets?symbol=USDTTMN failed, report to ops@example.com"
        )
        CrashReportStore.write(context, "main", boom, nowMillis = 1_764_000_000_000L)

        val report = CrashReportStore.read(context)!!
        assertTrue(report.contains("<url>"))
        assertTrue(report.contains("<email>"))
        assertFalse("the request URL survived", report.contains("api.wallex.ir"))
        assertFalse("the address survived", report.contains("ops@example.com"))
        // The rest of the message is diagnostic and must survive the mask.
        assertTrue(report.contains("failed"))
    }

    @Test
    fun `URL redaction keeps surrounding closing punctuation intact`() {
        val redacted = CrashReportStore.redact("fetch failed (https://api.example.com/v1/rates).")
        assertEquals("fetch failed (<url>).", redacted)
    }

    @Test
    fun `writing over a previous report keeps only the newest one`() {
        CrashReportStore.write(context, "first", IllegalStateException("first"), 1_764_000_000_000L)
        CrashReportStore.write(context, "second", IllegalStateException("second"), 1_764_000_000_000L)

        val report = CrashReportStore.read(context)!!
        assertTrue(report.contains("thread: second"))
        assertFalse(report.contains("first"))
        // One file, one directory: no pile of history to leak or restore.
        val directory = File(context.noBackupFilesDir, "crash-reports")
        assertEquals(1, directory.list()?.size ?: -1)
    }

    @Test
    fun `deleting removes the file and reports whether there was one`() {
        CrashReportStore.write(context, "main", IllegalStateException("boom"), 1_764_000_000_000L)
        assertTrue(CrashReportStore.delete(context))
        assertNull(CrashReportStore.read(context))
        assertFalse(CrashReportStore.delete(context))
    }

    @Test
    fun `a data directory that cannot be written does not throw and does not keep a report`() {
        // A plain file where the crash directory should be: mkdirs() fails, writeText() fails.
        val blocker = File(context.noBackupFilesDir, "crash-reports")
        context.noBackupFilesDir.mkdirs()
        blocker.writeText("not a directory")

        assertFalse(CrashReportStore.write(context, "main", IllegalStateException("boom"), 1_764_000_000_000L))
        assertNull(CrashReportStore.read(context))
        blocker.delete()
    }

    @Test
    fun `the handler writes the report and then hands the crash to the previous handler`() {
        val seen = mutableListOf<Throwable>()
        val previous = Thread.UncaughtExceptionHandler { _, throwable -> seen += throwable }
        val handler = CrashLogInstaller.handlerFor(context, previous)
        val boom = IllegalStateException("boom-42")
        val thread = Thread("worker-7")

        handler.uncaughtException(thread, boom)

        // The platform must still see the crash: exactly once, unchanged.
        assertEquals(1, seen.size)
        assertSame(boom, seen.single())
        val report = CrashReportStore.read(context)
        assertTrue(report != null && report.contains("thread: worker-7"))
        assertTrue(report!!.contains("boom-42"))
    }

    @Test
    fun `the handler still delegates when the store fails`() {
        val blocker = File(context.noBackupFilesDir, "crash-reports")
        context.noBackupFilesDir.mkdirs()
        blocker.writeText("not a directory")

        val seen = mutableListOf<Throwable>()
        val previous = Thread.UncaughtExceptionHandler { _, throwable -> seen += throwable }
        val handler = CrashLogInstaller.handlerFor(context, previous)
        val boom = IllegalStateException("boom")

        handler.uncaughtException(Thread("main"), boom)

        assertEquals(1, seen.size)
        assertSame(boom, seen.single())
        assertNull(CrashReportStore.read(context))
        blocker.delete()
    }

    @Test
    fun `both languages have the whole crash block and they are not the same text`() {
        val fa = CrashReportStrings.forLanguage(isFa = true)
        val en = CrashReportStrings.forLanguage(isFa = false)
        assertEquals(CrashReportStrings.FA, fa)
        assertEquals(CrashReportStrings.EN, en)

        val persian = listOf(
            fa.sectionTitle, fa.hint, fa.copyAction, fa.clearAction, fa.copied,
            fa.showPreviewAction, fa.hidePreviewAction
        )
        val english = listOf(
            en.sectionTitle, en.hint, en.copyAction, en.clearAction, en.copied,
            en.showPreviewAction, en.hidePreviewAction
        )
        assertTrue((persian + english).none { it.isBlank() })
        assertTrue(persian.none { it in english })
    }
}
