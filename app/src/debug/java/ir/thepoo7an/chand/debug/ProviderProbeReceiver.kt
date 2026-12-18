package ir.thepoo7an.chand.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.thepoo7an.chand.util.AppLog
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking

/**
 * The debug-only ADB trigger for one [ProviderProbe] run.
 *
 * Same rules as [TrafficLedgerStatsReceiver], for the same reasons: an explicit component (no intent filter,
 * so no other app can resolve it by name), `android.permission.DUMP` (so only the shell or root can send it),
 * declared in `src/debug/AndroidManifest.xml` (so a release APK contains neither it nor the probe), and the
 * work runs off the main thread via `goAsync` so a slow provider can never contribute to an ANR.
 *
 * ```bash
 * adb shell am broadcast \
 *   -a ir.thepoo7an.chand.debug.PROVIDER_PROBE \
 *   -n ir.thepoo7an.chand/ir.thepoo7an.chand.debug.ProviderProbeReceiver \
 *   --include-stopped-packages
 * # -> files/debug-export/provider-probe-<millis>.json
 * ```
 *
 * The result file never contains a payload: see [ProviderProbe.Result].
 */
class ProviderProbeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return

        val applicationContext = context.applicationContext
        val pending = goAsync()
        thread(name = "provider-probe") {
            try {
                val startedAt = System.currentTimeMillis()
                val results = runBlocking { ProviderProbe.run() }
                val run = ProviderProbeExport.Run(
                    startedAtMillis = startedAt,
                    finishedAtMillis = System.currentTimeMillis(),
                    results = results
                )
                val file = ProviderProbeExport.export(applicationContext, run)
                if (file == null) {
                    AppLog.w("Provider probe produced no file")
                } else {
                    AppLog.d("Provider probe written to ${file.name}")
                }
            } catch (t: Throwable) {
                // Best effort, like every other debug helper: never fail the host app.
                AppLog.w("Provider probe failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** The one action this receiver answers. */
        const val ACTION = "ir.thepoo7an.chand.debug.PROVIDER_PROBE"
    }
}
