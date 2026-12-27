package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import ir.thepoo7an.chand.ui.components.settings.SettingsMarketBehaviorSection
import ir.thepoo7an.chand.ui.components.settings.SettingsUpdatesAndLiveConfigSection
import ir.thepoo7an.chand.ui.components.settings.SettingsWidgetSection
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.CrashReportStrings
import ir.thepoo7an.chand.ui.strings.PrivacyStrings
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
    /** Text of the last crash stored on this device, or `null` when the app never crashed here. */
    crashReportText: String? = null,
    onCopyCrashReport: (String) -> Unit = {},
    onClearCrashReport: () -> Unit = {},
    onConfigureWidgetInstance: ((Int, String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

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
                onSetShowSupportCard = onSetShowSupportCard,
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

            val trimmedCrashReport = crashReportText?.takeIf { it.isNotBlank() }
            if (trimmedCrashReport != null) {
                SettingsCrashReportSection(
                    strings = CrashReportStrings.forLanguage(prefs.language == AppLanguage.FA),
                    onCopy = { onCopyCrashReport(trimmedCrashReport) },
                    onClear = onClearCrashReport
                )
            }

            SettingsAboutSection(
                strings = PrivacyStrings.forLanguage(prefs.language == AppLanguage.FA),
                onOpenPrivacyPolicy = onOpenPrivacyPolicy
            )

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
