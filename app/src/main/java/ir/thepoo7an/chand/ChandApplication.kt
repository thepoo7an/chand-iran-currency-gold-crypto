package ir.thepoo7an.chand

import android.app.Application
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator

class ChandApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WidgetSyncCoordinator.hydrateLiveConfigAsync(this)
        WidgetSyncCoordinator.registerConnectivityMonitor(this)
        WidgetSyncCoordinator.ensurePeriodicSyncIfWidgetsExist(this)
        WidgetSyncCoordinator.refreshWidgetsOnStartupIfNeeded(this)
        // Local, offline-only record of what the app asked the network for (S2). Started last, and
        // best-effort: it cannot delay or break startup, and it never sends anything anywhere.
        TrafficLedger.start(this)
    }
}
