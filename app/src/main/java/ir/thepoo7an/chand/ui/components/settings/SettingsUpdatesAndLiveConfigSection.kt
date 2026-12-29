package ir.thepoo7an.chand.ui.components.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.ui.components.NumberDirection
import ir.thepoo7an.chand.BuildConfig
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.network.AppUpdateDownloadState
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateInstaller
import ir.thepoo7an.chand.network.AppUpdateService
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.RemoteConfigUiState
import ir.thepoo7an.chand.network.UpdateErrorReason
import ir.thepoo7an.chand.network.UpdateSecurityValidator
import ir.thepoo7an.chand.ui.components.formatApkBytes
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import java.io.File

@Composable
internal fun SettingsUpdatesAndLiveConfigSection(
    prefs: AppPreferences,
    strings: ChandStrings,
    updateState: AppUpdateState,
    updateDownloadState: AppUpdateDownloadState,
    liveConfig: RemoteAppConfig,
    liveConfigSyncState: RemoteConfigUiState,
    onSetGithubRepoSlug: (String) -> Unit,
    onCheckForUpdates: (String) -> Unit,
    onSetLiveConfigUrl: (String) -> Unit,
    onSyncLiveConfig: (String, String) -> Unit,
    onResetLiveConfig: () -> Unit,
    onStartUpdateDownload: (AppUpdateInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdateApk: (File, AppUpdateInfo) -> Unit,
    onOpenUpdateCatalog: () -> Unit
) {
    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val groupStrings = SettingsGroupStrings.forLanguage(isFa)
    var repoInput by remember(prefs.githubRepoSlug) { mutableStateOf(prefs.githubRepoSlug) }
    var liveUrlInput by remember(prefs.liveConfigUrl) { mutableStateOf(prefs.liveConfigUrl) }
    var liveConfigExpanded by remember(liveConfig.isBuiltInDefault, liveConfigSyncState) {
        mutableStateOf(!liveConfig.isBuiltInDefault || liveConfigSyncState != RemoteConfigUiState.Idle)
    }

    // App Updates & optional Live Rules Section (Updates prioritized first)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSectionHeader(
            icon = Icons.Outlined.SystemUpdate,
            title = groupStrings.updatesGroupTitle
        )

        SettingsCardGroup {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column {
                            Text(
                                text = strings.currentVersionLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NumberDirection(prefs.usePersianDigits) {
                                Text(
                                    text = "v${NumberFormatters.applyDigits(BuildConfig.VERSION_NAME, prefs.usePersianDigits)} (${NumberFormatters.applyDigits(BuildConfig.VERSION_CODE.toString(), prefs.usePersianDigits)})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    if (DistributionChannel.selfUpdateEnabled) {
                        Button(
                            onClick = { onCheckForUpdates(repoInput) },
                            enabled = updateState !is AppUpdateState.Checking,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("check_updates_button")
                        ) {
                            if (updateState is AppUpdateState.Checking) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier
                                        .width(16.dp)
                                        .height(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = strings.checkingUpdatesLabel, fontSize = 12.sp)
                            } else {
                                Text(text = strings.checkUpdatesButton, fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (DistributionChannel.selfUpdateEnabled) {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { newVal ->
                            repoInput = newVal
                            if (AppUpdateService.parseRepoSlug(newVal) != null &&
                                newVal.trim() != prefs.githubRepoSlug
                            ) {
                                onSetGithubRepoSlug(newVal.trim())
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (repoInput.trim().isNotBlank()) {
                                    onSetGithubRepoSlug(repoInput.trim())
                                }
                            }
                        ),
                        label = { Text(strings.githubRepoLabel, fontSize = 12.sp) },
                        placeholder = { Text(strings.githubRepoPlaceholder, fontSize = 12.sp) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_repo_input")
                    )

                    when (updateState) {
                        is AppUpdateState.UpdateAvailable -> {
                            val info = updateState.info
                            val sizeLabel = formatApkBytes(info.matchedApkSizeBytes, prefs.usePersianDigits)
                            val parsedSections = remember(info.releaseNotes) {
                                AppUpdateService.parseReleaseNotes(info.releaseNotes)
                            }
                            val previewItems = remember(parsedSections) {
                                parsedSections.flatMap { it.items }.take(4)
                            }
                            val isDownloadingThis = updateDownloadState is AppUpdateDownloadState.Downloading &&
                                updateDownloadState.info.isSameReleaseAs(info)
                            val readyThis = (updateDownloadState as? AppUpdateDownloadState.ReadyToInstall)?.takeIf {
                                it.info.isSameReleaseAs(info)
                            }
                            val errorThis = (updateDownloadState as? AppUpdateDownloadState.Error)?.takeIf {
                                it.info.isSameReleaseAs(info)
                            }
                            val canInstallApps = AppUpdateInstaller.canRequestPackageInstalls(context)

                            Text(
                                text = "${strings.updateAvailableTitle}: v${info.latestVersionName}" +
                                    (info.latestVersionCode?.let { " (Build $it)" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = marketColors.gain
                            )
                            Text(
                                text = if (sizeLabel.isNotBlank()) "${info.matchedApkName} • $sizeLabel" else info.matchedApkName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (previewItems.isEmpty()) {
                                Text(
                                    text = strings.changelogEmptyFallback,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = strings.changelogTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    previewItems.forEach { item ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 6.dp)
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(marketColors.gain)
                                            )
                                            Text(
                                                text = item,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                }
                            }

                            if (isDownloadingThis) {
                                val downloading = updateDownloadState as AppUpdateDownloadState.Downloading
                                val fraction = downloading.progressFraction
                                if (fraction != null) {
                                    LinearProgressIndicator(
                                        progress = { fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val pctLabel = downloading.progressPercent?.let {
                                        NumberFormatters.applyDigits("$it%", prefs.usePersianDigits)
                                    } ?: strings.downloadingUpdateLabel
                                    Text(
                                        text = pctLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    TextButton(
                                        onClick = onCancelUpdateDownload,
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text(strings.cancelDownloadButton, fontSize = 12.sp)
                                    }
                                }
                            } else {
                                if (errorThis != null) {
                                    Text(
                                        text = strings.updateErrorMessage(errorThis.reason),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = marketColors.loss,
                                        modifier = Modifier.testTag("settings_update_download_error")
                                    )
                                } else if (readyThis != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = null,
                                            tint = marketColors.gain,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = strings.downloadCompleteLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = marketColors.gain
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val safeFallbackUrl = info.releasePageUrl
                                        .takeIf { UpdateSecurityValidator.isSafeExternalHttpsUrl(it) }
                                        ?: info.downloadUrl.takeIf { UpdateSecurityValidator.isSafeExternalHttpsUrl(it) }
                                    Button(
                                        onClick = {
                                            when {
                                                readyThis != null -> {
                                                    onInstallUpdateApk(File(readyThis.apkFilePath), info)
                                                }
                                                info.hasDirectApkAsset -> {
                                                    onStartUpdateDownload(info)
                                                }
                                                !safeFallbackUrl.isNullOrBlank() -> {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse(safeFallbackUrl))
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("download_update_button")
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                readyThis != null && canInstallApps -> Icons.Outlined.InstallMobile
                                                readyThis != null -> Icons.Outlined.Security
                                                else -> Icons.Outlined.Download
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                readyThis != null && canInstallApps -> strings.installUpdateButton
                                                readyThis != null -> strings.grantInstallPermissionButton
                                                errorThis != null && info.hasDirectApkAsset -> strings.retryDownloadButton
                                                info.hasDirectApkAsset -> strings.downloadUpdateButton
                                                else -> strings.openInBrowserFallback
                                            },
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onOpenUpdateCatalog,
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text(
                                            text = strings.updateCatalogTitle,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        is AppUpdateState.UpToDate -> {
                            Text(
                                text = strings.upToDateLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.gain
                            )
                        }

                        is AppUpdateState.RepoNotConfigured -> {
                            Text(
                                text = strings.updateRepoMissingHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        is AppUpdateState.Error -> {
                            val errMsg = if (updateState.reason == UpdateErrorReason.NETWORK_FAILURE) {
                                strings.updateCheckErrorLabel
                            } else {
                                strings.updateErrorMessage(updateState.reason)
                            }
                            Text(
                                text = errMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.loss,
                                modifier = Modifier.testTag("settings_update_check_error")
                            )
                        }

                        AppUpdateState.Idle, AppUpdateState.Checking -> Unit
                    }
                }
            }

            SettingsDivider()

            SettingsCollapsibleHeader(
                icon = Icons.Outlined.CloudSync,
                title = strings.liveConfigSection,
                subtitle = if (liveConfig.isBuiltInDefault) {
                    groupStrings.liveConfigExpandHint
                } else {
                    "${strings.liveConfigVersionPrefix}${NumberFormatters.applyDigits(liveConfig.configVersion.toString(), prefs.usePersianDigits)}"
                },
                expanded = liveConfigExpanded,
                onToggle = { liveConfigExpanded = !liveConfigExpanded },
                testTag = "live_config_expand_toggle"
            )

            AnimatedVisibility(visible = liveConfigExpanded) {
                SettingsLiveConfigCardSection(
                    prefs = prefs,
                    strings = strings,
                    liveConfig = liveConfig,
                    liveConfigSyncState = liveConfigSyncState,
                    liveUrlInput = liveUrlInput,
                    onLiveUrlChange = { liveUrlInput = it },
                    onSetLiveConfigUrl = onSetLiveConfigUrl,
                    onSyncLiveConfig = { onSyncLiveConfig(liveUrlInput, repoInput) },
                    onResetLiveConfig = onResetLiveConfig,
                    embedded = true
                )
            }
        }
    }
}
