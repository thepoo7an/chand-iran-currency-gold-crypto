package ir.thepoo7an.chand.ui.viewmodel

import android.content.Context
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.network.AppUpdateDownloadState
import ir.thepoo7an.chand.network.AppUpdateException
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateInstaller
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.InstallLaunchResult
import ir.thepoo7an.chand.network.UpdateErrorReason
import ir.thepoo7an.chand.network.UpdateSecurityValidator
import ir.thepoo7an.chand.util.AppLog
import java.io.File
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Everything about "is there a newer build, and can this device install it": the periodic check, the
 * in-app APK download (progress, verification, cancellation), the startActivityForResult dance around
 * the "install unknown apps" permission, and the banner's dismissal memory.
 *
 * It lives outside [MarketViewModel] because it shares nothing with the market data itself: the only
 * things it touches are the update endpoints, the APK files on disk and one string in preferences.
 * Keeping it in the ViewModel meant 1200 lines where a price refresh and an APK download sat in the
 * same class, and every test of a price had to build an update stack too.
 *
 * The ViewModel keeps its public surface (the same flows and functions) and delegates here, so no
 * screen or test had to change.
 */
internal class UpdateCoordinator(
    private val appContext: Context,
    private val repository: MarketRepository,
    /** The preferences as the screen sees them; compared when the user points the updater at another repo. */
    private val currentPreferences: () -> AppPreferences,
    /** The stored preferences, for the start-up check that must not wait for a subscription. */
    private val prefsFlow: Flow<AppPreferences>,
    private val scope: CoroutineScope
) {

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    private val _updateBannerDismissed = MutableStateFlow(false)
    val updateBannerDismissed: StateFlow<Boolean> = _updateBannerDismissed.asStateFlow()

    private val _updateDownloadState =
        MutableStateFlow<AppUpdateDownloadState>(AppUpdateDownloadState.Idle)
    val updateDownloadState: StateFlow<AppUpdateDownloadState> = _updateDownloadState.asStateFlow()

    private val _installApkRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val installApkRequests: SharedFlow<String> = _installApkRequests.asSharedFlow()

    private var downloadJob: Job? = null
    private var pendingInstallAfterPermission = false

    private fun tagFor(info: AppUpdateInfo): String =
        "${info.latestVersionName}#${info.latestVersionCode ?: 0}"

    /**
     * Start-up check: only when the live config allows it and a repo slug is configured, and never a
     * reason for the first screen to fail - a broken update endpoint must not hide the prices.
     */
    fun checkSilently() {
        if (!DistributionChannel.selfUpdateEnabled) return
        scope.launch {
            try {
                val cfg = repository.hydrateLiveConfig()
                if (!cfg.features.enableInAppApkUpdates) return@launch
                val prefs = prefsFlow.first()
                val slug = prefs.githubRepoSlug
                if (slug.isNotBlank()) {
                    val res = repository.checkForUpdate(slug)
                    if (res is AppUpdateState.UpdateAvailable) {
                        _updateState.value = res
                        _updateBannerDismissed.value = (tagFor(res.info) == prefs.dismissedUpdateTag)
                        syncCachedApkDownloadState(res.info)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // Silent background check must never crash startup, but it must be diagnosable.
                AppLog.w("Background update check failed", t)
            }
        }
    }

    /** The user asked for a check (optionally against another repo), so failures are shown, not logged. */
    fun check(repoOverride: String? = null) {
        if (!DistributionChannel.selfUpdateEnabled) return
        scope.launch {
            val current = currentPreferences().githubRepoSlug
            val targetRepo = (repoOverride ?: current).trim()
            if (repoOverride != null && repoOverride.trim() != current) {
                repository.setGithubRepoSlug(targetRepo)
            }
            _updateState.value = AppUpdateState.Checking
            _updateBannerDismissed.value = false
            val result = try {
                repository.checkForUpdate(targetRepo)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val reason = when (t) {
                    is AppUpdateException -> t.reason
                    is SSLException -> UpdateErrorReason.HTTPS_VALIDATION_FAILED
                    else -> UpdateErrorReason.NETWORK_FAILURE
                }
                AppUpdateState.Error(reason.code, reason)
            }
            _updateState.value = result
            if (result is AppUpdateState.UpdateAvailable) {
                syncCachedApkDownloadState(result.info)
            } else {
                downloadJob?.cancel()
                _updateDownloadState.value = AppUpdateDownloadState.Idle
            }
        }
    }

    /** An APK from an earlier run is still on disk: show "install" instead of downloading it again. */
    private fun syncCachedApkDownloadState(info: AppUpdateInfo) {
        val currentDownload = _updateDownloadState.value
        if (currentDownload is AppUpdateDownloadState.Downloading) return
        val existingApk = AppUpdateInstaller.findAlreadyDownloadedApk(appContext, info)
        if (existingApk != null) {
            _updateDownloadState.value = AppUpdateDownloadState.ReadyToInstall(
                info = info,
                apkFilePath = existingApk.absolutePath,
                fileSizeBytes = existingApk.length()
            )
        } else if (currentDownload is AppUpdateDownloadState.ReadyToInstall &&
            !currentDownload.info.isSameReleaseAs(info)
        ) {
            _updateDownloadState.value = AppUpdateDownloadState.Idle
        }
    }

    fun startDownload(info: AppUpdateInfo) {
        if (!DistributionChannel.selfUpdateEnabled) return
        val currentDownloading = _updateDownloadState.value as? AppUpdateDownloadState.Downloading
        if (downloadJob?.isActive == true &&
            currentDownloading?.info?.latestVersionName == info.latestVersionName &&
            currentDownloading.info.latestVersionCode == info.latestVersionCode
        ) {
            return
        }

        if (!info.hasVerifiedMetadata || !UpdateSecurityValidator.isValidSha256Hex(info.expectedSha256)) {
            _updateDownloadState.value = AppUpdateDownloadState.Error(
                info = info,
                errorCode = UpdateErrorReason.METADATA_INVALID.code,
                reason = UpdateErrorReason.METADATA_INVALID
            )
            return
        }

        val existingReady = AppUpdateInstaller.findAlreadyDownloadedApk(appContext, info)
        if (existingReady != null) {
            _updateDownloadState.value = AppUpdateDownloadState.ReadyToInstall(
                info = info,
                apkFilePath = existingReady.absolutePath,
                fileSizeBytes = existingReady.length()
            )
            _installApkRequests.tryEmit(existingReady.absolutePath)
            return
        }

        downloadJob?.cancel()
        val destFile = AppUpdateInstaller.targetApkFile(appContext, info)
        _updateDownloadState.value = AppUpdateDownloadState.Downloading(
            info = info,
            downloadedBytes = 0L,
            totalBytes = info.matchedApkSizeBytes
        )

        downloadJob = scope.launch {
            try {
                AppUpdateInstaller.cleanupStaleApks(appContext, keepFile = destFile)
                val downloaded = repository.downloadUpdateApk(
                    info = info,
                    destinationFile = destFile
                ) { bytes, total ->
                    _updateDownloadState.value = AppUpdateDownloadState.Downloading(
                        info = info,
                        downloadedBytes = bytes,
                        totalBytes = total
                    )
                }
                _updateDownloadState.value = AppUpdateDownloadState.ReadyToInstall(
                    info = info,
                    apkFilePath = downloaded.absolutePath,
                    fileSizeBytes = downloaded.length()
                )
                _installApkRequests.tryEmit(downloaded.absolutePath)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val reason = when (t) {
                    is AppUpdateException -> t.reason
                    is SSLException -> UpdateErrorReason.HTTPS_VALIDATION_FAILED
                    else -> if (UpdateSecurityValidator.isInsufficientStorageCause(t)) {
                        UpdateErrorReason.INSUFFICIENT_STORAGE
                    } else {
                        UpdateErrorReason.NETWORK_FAILURE
                    }
                }
                _updateDownloadState.value = AppUpdateDownloadState.Error(
                    info = info,
                    errorCode = reason.code,
                    reason = reason
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        pendingInstallAfterPermission = false
        _updateDownloadState.value = AppUpdateDownloadState.Idle
    }

    fun markAwaitingInstallPermission() {
        pendingInstallAfterPermission = true
    }

    /** Returning from the system "install unknown apps" screen: finish the install if it is now allowed. */
    fun handleResumeForPendingInstall() {
        if (!pendingInstallAfterPermission) return
        val ready = _updateDownloadState.value as? AppUpdateDownloadState.ReadyToInstall ?: run {
            pendingInstallAfterPermission = false
            return
        }
        if (AppUpdateInstaller.canRequestPackageInstalls(appContext)) {
            pendingInstallAfterPermission = false
            val file = File(ready.apkFilePath)
            if (file.exists()) {
                _installApkRequests.tryEmit(ready.apkFilePath)
            } else {
                _updateDownloadState.value = AppUpdateDownloadState.Error(
                    info = ready.info,
                    errorCode = UpdateErrorReason.INCOMPLETE_DOWNLOAD.code,
                    reason = UpdateErrorReason.INCOMPLETE_DOWNLOAD
                )
            }
        }
    }

    fun handleInstallLaunchResult(result: InstallLaunchResult, info: AppUpdateInfo) {
        when (result) {
            InstallLaunchResult.LAUNCHED_INSTALLER -> {
                pendingInstallAfterPermission = false
            }
            InstallLaunchResult.NEEDS_UNKNOWN_SOURCES_PERMISSION -> {
                pendingInstallAfterPermission = true
            }
            InstallLaunchResult.FILE_MISSING,
            InstallLaunchResult.CHECKSUM_MISMATCH,
            InstallLaunchResult.CORRUPTED_APK,
            InstallLaunchResult.WRONG_PACKAGE_NAME,
            InstallLaunchResult.OLDER_OR_EQUAL_VERSION,
            InstallLaunchResult.UNEXPECTED_SIGNER,
            InstallLaunchResult.FAILED -> {
                pendingInstallAfterPermission = false
                val reason = result.toUpdateErrorReason() ?: UpdateErrorReason.INSTALL_FAILED
                _updateDownloadState.value = AppUpdateDownloadState.Error(
                    info = info,
                    errorCode = reason.code,
                    reason = reason
                )
            }
        }
    }

    fun openCatalog() {
        _updateBannerDismissed.value = false
    }

    fun dismissBanner() {
        _updateBannerDismissed.value = true
        val info = (_updateState.value as? AppUpdateState.UpdateAvailable)?.info ?: return
        val tag = tagFor(info)
        scope.launch {
            repository.setDismissedUpdateTag(tag)
        }
    }

    /**
     * The repo slug changed, so whatever was offered belongs to a different project: drop the offer and
     * any half-finished download with it.
     */
    fun reset() {
        downloadJob?.cancel()
        downloadJob = null
        pendingInstallAfterPermission = false
        _updateState.value = AppUpdateState.Idle
        _updateDownloadState.value = AppUpdateDownloadState.Idle
    }
}
