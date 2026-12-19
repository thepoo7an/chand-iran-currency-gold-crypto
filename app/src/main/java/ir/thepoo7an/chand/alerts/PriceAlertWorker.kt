package ir.thepoo7an.chand.alerts

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CancellationException

/**
 * Periodic WorkManager task (15-minute interval, NetworkType.CONNECTED) that evaluates
 * enabled price alerts against freshly fetched market rates. While the data saver is active it fetches at
 * most once an hour (shared with the widget refresh through the cached snapshot's age).
 * Silently skips if offline or if providers return empty/unavailable data.
 */
class PriceAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = runAlertCheck(applicationContext)

    companion object {
        internal suspend fun runAlertCheck(appContext: Context): Result {
            val container = ir.thepoo7an.chand.AppContainer.get(appContext)
            val prefsRepo = container.preferencesRepository
            val alerts = runCatching { prefsRepo.getPriceAlerts() }.getOrDefault(emptyList())
            if (alerts.none { it.isEnabled }) {
                PriceAlertScheduler.cancel(appContext)
                return Result.success()
            }

            if (WidgetSyncCoordinator.shouldSkipBackgroundRefresh(appContext, prefsRepo)) {
                // Data saver: the shared snapshot was refreshed less than an hour ago on a metered network.
                // Skip instead of evaluating cached prices; the next run that is due checks fresh ones.
                // Counted as a freshness skip, because that is exactly why no request happened.
                NetworkTrafficRecorder.count(TrafficCounter.SNAPSHOT_FRESH_SKIPPED, TrafficOrigin.ALERT_CHECK)
                return Result.success()
            }

            val repository = container.marketRepository
            val syncResult = try {
                // The same market cycle as the screen's, but this one is spent for the alerts.
                TrafficContext.withOrigin(TrafficOrigin.ALERT_CHECK) {
                    repository.refreshMarket()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                return Result.success()
            }

            val usableAssets = syncResult.assets.filter {
                it.hasUsablePrimaryPrice && it.freshness != DataFreshness.UNAVAILABLE
            }
            if (!syncResult.isLive || usableAssets.isEmpty()) {
                // Offline or stale cached fallback — skip silently without firing stale alerts
                return Result.success()
            }

            val nowMillis = System.currentTimeMillis()
            val outcome = PriceAlertEvaluator.evaluate(
                alerts = alerts,
                assets = usableAssets,
                nowMillis = nowMillis
            )
            if (outcome.updatedAlerts != alerts) {
                runCatching { prefsRepo.savePriceAlerts(outcome.updatedAlerts) }
            }
            if (outcome.triggeredMatches.isNotEmpty()) {
                val prefs = runCatching { prefsRepo.getPreferences() }.getOrDefault(
                    ir.thepoo7an.chand.model.AppPreferences()
                )
                val suppressed = AlertQuietHours.shouldSuppressNotification(
                    nowMillis = nowMillis,
                    quietHoursEnabled = prefs.alertQuietHoursEnabled,
                    startHour = prefs.alertQuietStartHour,
                    endHour = prefs.alertQuietEndHour,
                    snoozedUntilMillis = prefs.alertsSnoozedUntilMillis
                )
                if (!suppressed) {
                    val assetsById = usableAssets.associateBy { it.id }
                    outcome.triggeredMatches.forEach { match ->
                        PriceAlertNotifier.postAlertNotification(
                            context = appContext,
                            match = match,
                            asset = assetsById[match.alert.assetId],
                            prefs = prefs
                        )
                    }
                }
            }
            return Result.success()
        }
    }
}
