package ir.thepoo7an.chand.diagnostics

import android.content.Context
import android.os.Build
import ir.thepoo7an.chand.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The one crash report the app keeps, on the device and nowhere else.
 *
 * Why this exists: the app has no analytics and no crash SDK by design (see `PRIVACY.md`), so when it
 * crashed for someone there was no way for that person to tell us *what* crashed - they only had
 * "it closed". This keeps the last uncaught exception as a small text file that the user can read,
 * copy and paste into a bug report if they choose to. Nothing is uploaded, nothing is scheduled, no
 * permission is involved, and no other data (device name, identifiers, prices, URLs) goes into the
 * file.
 *
 * Deliberate choices:
 * - **[Context.getNoBackupFilesDir]**, not `filesDir`: a crash log is machine state, not user data, and
 *   restoring an old crash onto a new phone would be noise (see `data_extraction_rules.xml`).
 * - **One file, overwritten**: the newest crash is the one worth reading; a growing pile of them would
 *   be a privacy and storage problem with no upside.
 * - **[MAX_CHARS]**: a pathological stack trace cannot fill the disk. The cut removes the *middle* and
 *   keeps both ends, because the end of a Java stack trace is where `Caused by:` - the actual reason -
 *   lives, and a cause chain that got truncated away is the one thing a report cannot survive.
 * - **URLs and e-mail addresses are masked** in the platform's text ([redact]): an exception message
 *   from a network layer routinely quotes the request it failed on. Values the failing code was working
 *   with (a rate, a piece of JSON) cannot be told apart from ordinary text, so they are documented as
 *   possibly present rather than silently "filtered" - see `docs/crash-reports.md`.
 * - **Every operation is best-effort and never throws**: it runs inside an uncaught-exception handler,
 *   where throwing would replace the user's crash with ours.
 */
object CrashReportStore {

    private const val DIRECTORY_NAME = "crash-reports"
    private const val FILE_NAME = "last-crash.txt"

    /** Hard ceiling for the stored text; longer traces are cut in the middle, not rejected. */
    internal const val MAX_CHARS = 12_000

    /** Share of [MAX_CHARS] kept from the start; the rest of the budget goes to the end. */
    private const val HEAD_SHARE = 0.4

    private const val OMITTED_MARKER = "\n\n… [middle omitted: see the end of the trace for the cause] …\n\n"

    private val URL_PATTERN = Regex("""\bhttps?://[^\s)\]"',;]+""", RegexOption.IGNORE_CASE)

    private val EMAIL_PATTERN = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")

    internal fun reportFile(context: Context): File =
        File(File(context.noBackupFilesDir, DIRECTORY_NAME), FILE_NAME)

    fun exists(context: Context): Boolean = runCatching { reportFile(context).isFile }.getOrDefault(false)

    /** The stored report, or `null` when there is none (or it cannot be read). */
    fun read(context: Context): String? = runCatching {
        val file = reportFile(context)
        if (!file.isFile) return null
        file.readText().takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Removes the report (and the now-empty directory). `true` when a file was actually deleted. */
    fun delete(context: Context): Boolean = runCatching {
        val file = reportFile(context)
        val deleted = file.delete()
        val directory = file.parentFile
        if (directory != null && directory.list()?.isEmpty() == true) directory.delete()
        deleted
    }.getOrDefault(false)

    /**
     * Stores [throwable] as the last crash. `true` when it was written; a failure (no space, a read-only
     * data dir) is reported as `false` and never propagated - the process is already dying.
     */
    fun write(
        context: Context,
        threadName: String,
        throwable: Throwable,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = runCatching {
        val file = reportFile(context)
        file.parentFile?.mkdirs()
        file.writeText(format(context, threadName, throwable, nowMillis))
        true
    }.getOrDefault(false)

    /**
     * The text of the report. Kept separate from [write] so the format can be tested without touching
     * the file system, and so a future "what exactly do we store" review has one function to read.
     */
    fun format(context: Context, threadName: String, throwable: Throwable, nowMillis: Long): String {
        val text = buildString {
            appendLine("Nerkhnama crash report")
            appendLine("version: ${appVersion(context)}")
            appendLine("distribution: ${BuildConfig.DISTRIBUTION}")
            appendLine("android: API ${Build.VERSION.SDK_INT}")
            appendLine("time: ${utcTimestamp(nowMillis)}")
            appendLine("thread: $threadName")
            appendLine()
            append(redact(throwable.stackTraceToString()))
        }
        return truncate(text)
    }

    /** Masks whole URLs and e-mail addresses; everything else in the platform text is left as it is. */
    internal fun redact(text: String): String =
        EMAIL_PATTERN.replace(URL_PATTERN.replace(text, "<url>"), "<email>")

    /**
     * Cuts a too-long report in the middle, keeping [HEAD_SHARE] of the budget for the start and the
     * rest for the end. `take(n)` alone was wrong: `Caused by:` lines are appended *after* the frames,
     * so a long trace lost exactly the part that says why it crashed.
     */
    internal fun truncate(text: String): String {
        if (text.length <= MAX_CHARS) return text
        val headRoom = (MAX_CHARS * HEAD_SHARE).toInt()
        val tailRoom = MAX_CHARS - headRoom - OMITTED_MARKER.length
        if (tailRoom <= 0) return text.take(MAX_CHARS)
        return text.take(headRoom) + OMITTED_MARKER + text.takeLast(tailRoom)
    }

    private fun appVersion(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        // `longVersionCode` is API 28+; `versionCode` is deprecated but present on every supported level
        // and this project does not pull in `PackageInfoCompat` for two lines.
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        "${info.versionName ?: "?"} ($code)"
    }.getOrDefault("unknown")

    /**
     * `SimpleDateFormat` and not `java.time`: the app supports API 24 and does not enable core library
     * desugaring (same reason as `PriceSampleCsv` and `TrafficLedgerSchema`). UTC so a report pasted from
     * Tehran and a report pasted from Berlin sort the same way.
     */
    private fun utcTimestamp(nowMillis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(nowMillis))
}
