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
 * - **[MAX_CHARS]**: a pathological stack trace cannot fill the disk.
 * - **Every operation is best-effort and never throws**: it runs inside an uncaught-exception handler,
 *   where throwing would replace the user's crash with ours.
 */
object CrashReportStore {

    private const val DIRECTORY_NAME = "crash-reports"
    private const val FILE_NAME = "last-crash.txt"

    /** Hard ceiling for the stored text; longer traces are cut, not rejected. */
    internal const val MAX_CHARS = 12_000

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
            append(throwable.stackTraceToString())
        }
        return if (text.length <= MAX_CHARS) text else text.take(MAX_CHARS)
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
