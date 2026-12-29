package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.BuildConfig
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.network.AppUpdateDownloadState
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.RemoteConfigUiState
import ir.thepoo7an.chand.ui.components.settings.SettingsAboutSection
import ir.thepoo7an.chand.ui.components.settings.SettingsAppearanceSection
import ir.thepoo7an.chand.ui.components.settings.SettingsCrashReportSection
import ir.thepoo7an.chand.ui.components.settings.SettingsGroupStrings
import ir.thepoo7an.chand.ui.components.settings.SettingsMarketBehaviorSection
import ir.thepoo7an.chand.ui.components.settings.SettingsUpdatesAndLiveConfigSection
import ir.thepoo7an.chand.ui.components.settings.SettingsWidgetSection
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.CrashReportStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PrivacyStrings
import ir.thepoo7an.chand.ui.strings.TrafficDiagnosticsStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import java.io.File

data class ActiveWidgetItem(
    val appWidgetId: Int,
    val receiverClassName: String,
    val labelFa: String,
    val labelEn: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    prefs: AppPreferences,
    strings: ChandStrings,
    updateState: AppUpdateState,
    updateDownloadState: AppUpdateDownloadState = AppUpdateDownloadState.Idle,
    availableAssets: List<MarketAsset> = emptyList(),
    liveConfig: RemoteAppConfig = RemoteAppConfig(),
    liveConfigSyncState: RemoteConfigUiState = RemoteConfigUiState.Idle,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetPersianDigits: (Boolean) -> Unit,
    onSetIsGridView: (Boolean) -> Unit,
    onSetRefreshInterval: (Int) -> Unit,
    onSetWidgetTranslucent: (Boolean) -> Unit,
    onSetWidgetOpacityPercent: (Int) -> Unit,
    onSetWidgetHeroAsset: (String) -> Unit,
    onSetGithubRepoSlug: (String) -> Unit,
    onCheckForUpdates: (String) -> Unit,
    onSetLiveConfigUrl: (String) -> Unit = {},
    onSyncLiveConfig: (String, String) -> Unit = { _, _ -> },
    onResetLiveConfig: () -> Unit = {},
    onStartUpdateDownload: (AppUpdateInfo) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onInstallUpdateApk: (File, AppUpdateInfo) -> Unit = { _, _ -> },
    onOpenUpdateCatalog: () -> Unit = {},
    onSetShowSupportCard: (Boolean) -> Unit = {},
    onToggleComparisonAsset: (String) -> Unit = {},
    onSetDataSaverMode: (DataSaverMode) -> Unit = {},
    onSetHideUnpricedCategories: (Boolean) -> Unit = {},
    activeWidgetInstances: List<ActiveWidgetItem> = emptyList(),
    // Opens the privacy policy that ships with the source. Defaulted to a no-op only so previews and
    // older call sites keep compiling; ChandApp always passes the real browser intent.
    onOpenPrivacyPolicy: () -> Unit = {},
    // Opens the public repository page. Defaulted to a no-op for previews and older call sites.
    onOpenRepository: () -> Unit = {},
    /** Text of the last crash stored on this device, or `null` when the app never crashed here. */
    crashReportText: String? = null,
    onCopyCrashReport: (String) -> Unit = {},
    onClearCrashReport: () -> Unit = {},
    onConfigureWidgetInstance: ((Int, String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val groupStrings = SettingsGroupStrings.forLanguage(isFa)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, marketColors.hairline)
                    ) {
                        val versionDigits = NumberFormatters.applyDigits(
                            BuildConfig.VERSION_NAME,
                            prefs.usePersianDigits
                        )
                        val versionLabel = if (isFa) "نسخه $versionDigits" else "v$versionDigits"
                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (isFa) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            Text(
                                text = versionLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("settings_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = groupStrings.closeAction,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            SettingsAppearanceSection(
                prefs = prefs,
                strings = strings,
                onSetIsGridView = onSetIsGridView,
                onSetThemeMode = onSetThemeMode,
                onSetLanguage = onSetLanguage,
                onSetPersianDigits = onSetPersianDigits
            )

            SettingsMarketBehaviorSection(
                prefs = prefs,
                strings = strings,
                onSetRefreshInterval = onSetRefreshInterval,
                onSetDataSaverMode = onSetDataSaverMode,
                onToggleComparisonAsset = onToggleComparisonAsset,
                onSetHideUnpricedCategories = onSetHideUnpricedCategories
            )

            SettingsWidgetSection(
                prefs = prefs,
                strings = strings,
                availableAssets = availableAssets,
                activeWidgetInstances = activeWidgetInstances,
                onSetWidgetTranslucent = onSetWidgetTranslucent,
                onSetWidgetOpacityPercent = onSetWidgetOpacityPercent,
                onSetWidgetHeroAsset = onSetWidgetHeroAsset,
                onConfigureWidgetInstance = onConfigureWidgetInstance
            )

            SettingsUpdatesAndLiveConfigSection(
                prefs = prefs,
                strings = strings,
                updateState = updateState,
                updateDownloadState = updateDownloadState,
                liveConfig = liveConfig,
                liveConfigSyncState = liveConfigSyncState,
                onSetGithubRepoSlug = onSetGithubRepoSlug,
                onCheckForUpdates = onCheckForUpdates,
                onSetLiveConfigUrl = onSetLiveConfigUrl,
                onSyncLiveConfig = onSyncLiveConfig,
                onResetLiveConfig = onResetLiveConfig,
                onStartUpdateDownload = onStartUpdateDownload,
                onCancelUpdateDownload = onCancelUpdateDownload,
                onInstallUpdateApk = onInstallUpdateApk,
                onOpenUpdateCatalog = onOpenUpdateCatalog
            )

            TrafficDiagnosticsSection(
                strings = TrafficDiagnosticsStrings.forLanguage(isFa),
                usePersianDigits = prefs.usePersianDigits
            )

            val trimmedCrashReport = crashReportText?.takeIf { it.isNotBlank() }
            if (trimmedCrashReport != null) {
                SettingsCrashReportSection(
                    strings = CrashReportStrings.forLanguage(isFa),
                    reportText = trimmedCrashReport,
                    onCopy = { onCopyCrashReport(trimmedCrashReport) },
                    onClear = onClearCrashReport
                )
            }

            SettingsAboutSection(
                strings = PrivacyStrings.forLanguage(isFa),
                onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                onOpenRepository = onOpenRepository,
                showSupportCard = prefs.showSupportCard,
                supportCardToggleLabel = strings.supportCardToggleLabel,
                onSetShowSupportCard = onSetShowSupportCard
            )

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
