package ir.thepoo7an.chand.network.traffic.ledger

import android.content.Context
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.util.AppLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app-wide on-device traffic ledger: local, offline, best-effort.
 *
 * Started once from `ChandApplication.onCreate` and never stopped by the app itself; the ledger lives as long
 * as the process, because "record what the app did" has no natural end. [start] is idempotent and swallowed:
 * a filesystem that refuses the directory, a read-only data partition or a broken device must never delay or
 * break startup - the worst case is a ledger that keeps nothing and says so in [stats].
 *
 * The data never leaves the device. There is no upload path here, no SDK, no network call in this package:
 * the only sink installed is [TrafficLedgerRecorder.sink], which writes lines to `filesDir`.
 */
object TrafficLedger {

    private val startLock = Any()

    @Volatile
    private var recorder: TrafficLedgerRecorder? = null

    @Volatile
    private var workScope: CoroutineScope? = null

    private val idleStats = MutableStateFlow(TrafficLedgerStats())

    /** True while measurements are being written (false when the ledger is off or failed to start). */
    val isRecording: Boolean get() = recorder != null

    /** What the running ledger has written, failed or dropped; an empty snapshot while it is not running. */
    val stats: StateFlow<TrafficLedgerStats> get() = recorder?.stats ?: idleStats.asStateFlow()

    /** Starts the ledger once. Never throws, never blocks on IO, and does nothing when already started. */
    fun start(context: Context) {
        if (recorder != null) return
        synchronized(startLock) {
            if (recorder != null) return
            runCatching {
                if (!TrafficLedgerPolicy.ENABLED) return
                val directory = File(context.applicationContext.filesDir, TrafficLedgerPolicy.DIRECTORY_NAME)
                val store = TrafficLedgerStore(directoryProvider = { directory })
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                val created = TrafficLedgerRecorder(store = store, scope = scope)
                // The writer is launched before the sink is installed, so no event can arrive at a queue
                // nobody is draining.
                created.start()
                NetworkTrafficRecorder.install(created.sink)
                workScope = scope
                recorder = created
            }.onFailure {
                AppLog.w("Traffic ledger did not start; nothing will be persisted", it)
            }
        }
    }

    /**
     * Stops recording. Intended for tests and for switching the ledger off deliberately: whatever is still
     * queued is abandoned, so a caller that wants a complete file should close the recorder instead.
     */
    fun stop() {
        synchronized(startLock) {
            if (recorder == null) return
            NetworkTrafficRecorder.uninstall()
            workScope?.cancel()
            recorder = null
            workScope = null
        }
    }
}
