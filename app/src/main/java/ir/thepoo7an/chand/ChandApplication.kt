package ir.thepoo7an.chand

import android.app.Application
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.notices.LiveNoticeSchedule
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator

class ChandApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.get(this).attachNetworkCaches()
        WidgetSyncCoordinator.hydrateLiveConfigAsync(this)
        WidgetSyncCoordinator.registerConnectivityMonitor(this)
        WidgetSyncCoordinator.ensurePeriodicSyncIfWidgetsExist(this)
        WidgetSyncCoordinator.refreshWidgetsOnStartupIfNeeded(this)
        // Twice a day, look at the signed live config for a notice the user has not been told about yet.
        // KEEP semantics: opening the app often must not keep pushing the next check forward.
        LiveNoticeSchedule.ensureScheduled(this)
        // Local, offline-only record of what the app asked the network for (S2). Started last, and
        // best-effort: it cannot delay or break startup, and it never sends anything anywhere.
        TrafficLedger.start(this)
    }
}
