package ir.thepoo7an.chand.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.util.AppLog
import kotlin.concurrent.thread

/**
 * The debug-only ADB trigger for a [TrafficLedgerStatsExport] snapshot.
 *
 * It exists so a field test can read the ledger's own failure and drop counters **without** a dashboard, a
 * settings screen or any release-visible code. It is declared in `src/debug/AndroidManifest.xml`, so it is
 * not part of a release APK, and it is protected by `android.permission.DUMP`: only the shell (and root)
 * can send it, so no third-party app can make the app write anything.
 *
 * ```bash
 * adb shell am broadcast \
 *   -a ir.thepoo7an.chand.debug.TRAFFIC_LEDGER_STATS \
 *   -n ir.thepoo7an.chand.debug/ir.thepoo7an.chand.debug.TrafficLedgerStatsReceiver \
 *   --include-stopped-packages
 * # -> files/debug-export/traffic-stats-<millis>.json
 * ```
 *
 * Two deliberate choices:
 * - **An explicit component, no intent filter.** An implicit broadcast would be resolvable by name from
 *   anywhere and could be spoofed by a filter in another app; with `-n` the caller must know the exact
 *   component, and the permission check still applies.
 * - **`goAsync` + a background thread.** The snapshot is a small file write, but a receiver runs on the
 *   main thread, and a debug helper must never be able to contribute to an ANR.
 */
class TrafficLedgerStatsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Anything else - an implicit broadcast, a mistyped action, another app's intent - is ignored before
        // a single byte is written.
        if (intent.action != ACTION) return

        // Read the in-memory counters here, on the main thread, where they are cheap and consistent; only
        // the file write is handed to the background.
        val stats = TrafficLedger.stats.value
        val recording = TrafficLedger.isRecording
        val applicationContext = context.applicationContext

        val pending = goAsync()
        thread(name = "traffic-stats-export") {
            try {
                val file = TrafficLedgerStatsExport.export(applicationContext, stats, recording)
                if (file == null) {
                    AppLog.w("Traffic stats export produced no file")
                } else {
                    AppLog.d("Traffic stats exported to ${file.name}")
                }
            } catch (t: Throwable) {
                // Best effort, like everything else in the measurement: never fail the host app.
                AppLog.w("Traffic stats export failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** The one action this receiver answers. */
        const val ACTION = "ir.thepoo7an.chand.debug.TRAFFIC_LEDGER_STATS"
    }
}
