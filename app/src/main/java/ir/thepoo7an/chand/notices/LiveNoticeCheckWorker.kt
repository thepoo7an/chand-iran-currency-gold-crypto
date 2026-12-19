package ir.thepoo7an.chand.notices

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.RemoteConfigService
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Looks at the **signed** live config twice a day and posts a local notification when it carries a notice
 * the user has not been told about yet.
 *
 * Why this exists: the banner only appears when the user opens the app, which means an important message
 * ("a source changed", "please tell us what is missing") can sit unseen for days. This worker is the
 * push-free middle ground — no Firebase, no account, no server of ours: the same one GET the app already
 * makes at startup, on a schedule, and one notification per notice `id`.
 *
 * Guarantees:
 * - the payload must pass the same signature verification as every other config (the worker goes through
 *   [RemoteConfigService.fetchLiveConfig], which is fail-closed in a release build);
 * - nothing is fetched while the data saver is set to "always", and nothing is posted when the user has
 *   turned notifications off or denied the permission;
 * - one notification per notice `id`, ever ([LiveNoticeSeenStore]);
 * - it never retries: WorkManager's next scheduled run is the retry, so a blocked CDN cannot turn into a
 *   wake-up loop.
 */
class LiveNoticeCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        return try {
            if (DataSaverModeHolder.lastKnown == DataSaverMode.ALWAYS) return Result.success()

            val container = ir.thepoo7an.chand.AppContainer.get(context)
            val prefs = runCatching { container.preferencesRepository.preferencesFlow.first() }.getOrNull()
            val result = container.remoteConfigService.fetchLiveConfig(
                repoSlug = prefs?.githubRepoSlug.orEmpty(),
                customConfigUrl = prefs?.liveConfigUrl.orEmpty()
            )
            val notice = (result as? RemoteConfigSyncResult.Applied)?.config?.liveNotice
                ?: return Result.success()

            val store = LiveNoticeSeenStore(context)
            if (!LiveNoticeSeenStore.shouldNotify(notice.id, store.lastNotifiedNoticeId)) {
                return Result.success()
            }

            val language = prefs?.language ?: AppLanguage.FA
            if (LiveNoticeNotifier.post(context, notice, language)) {
                store.lastNotifiedNoticeId = notice.id
            }
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w("Live notice check failed; the next scheduled run will try again", t)
            Result.success()
        }
    }
}
