package ir.thepoo7an.chand

import android.app.Application
import ir.thepoo7an.chand.diagnostics.CrashLogInstaller
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.notices.LiveNoticeSchedule
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator

class ChandApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.get(this).attachNetworkCaches()
        // The bundled searchable fiat list is read synchronously by the search UI and the price path.
        ir.thepoo7an.chand.network.UserFiatCatalog.installFromResources(this)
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
        // Last uncaught exception stays on the device as a text file the user can copy (see
        // CrashReportStore): the app has no crash SDK, so this is the only way to find out *what* broke.
        // Installed last, and it never changes what the platform does with the crash.
        CrashLogInstaller.install(this)
    }
}
