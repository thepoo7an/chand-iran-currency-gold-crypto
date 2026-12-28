package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import ir.thepoo7an.chand.ui.strings.SettingsNavStrings
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

data class ActiveWidgetItem(
    val appWidgetId: Int,
    val receiverClassName: String,
    val labelFa: String,
    val labelEn: String
)

/**
 * The settings sheet's five sections. The order is the order of the navigator and of the page, so
 * the chips and the scroll position always agree.
 */
private enum class SettingsSection(val icon: ImageVector) {
    APPEARANCE(Icons.Outlined.Palette),
    MARKET(Icons.Outlined.ShowChart),
    WIDGET(Icons.Outlined.Widgets),
    UPDATES(Icons.Outlined.SystemUpdate),
    ABOUT(Icons.Outlined.Info)
}

private fun SettingsSection.label(nav: SettingsNavStrings): String = when (this) {
    SettingsSection.APPEARANCE -> nav.appearanceTab
    SettingsSection.MARKET -> nav.marketTab
    SettingsSection.WIDGET -> nav.widgetTab
    SettingsSection.UPDATES -> nav.updatesTab
    SettingsSection.ABOUT -> nav.aboutTab
}

private fun SettingsSection.hint(nav: SettingsNavStrings): String = when (this) {
    SettingsSection.APPEARANCE -> nav.appearanceHint
    SettingsSection.MARKET -> nav.marketHint
    SettingsSection.WIDGET -> nav.widgetHint
    SettingsSection.UPDATES -> nav.updatesHint
    SettingsSection.ABOUT -> nav.aboutHint
}

/** The last section whose top edge has reached the reading line; before any measurement, the first. */
private fun activeSectionFor(anchors: Map<SettingsSection, Int>, scrollPx: Int): SettingsSection =
    SettingsSection.entries.lastOrNull { (anchors[it] ?: Int.MAX_VALUE) <= scrollPx + READING_LINE_PX }
        ?: SettingsSection.APPEARANCE

private const val READING_LINE_PX = 120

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
    /** Opens one of the repository's public pages in the browser (About section). */
    onOpenUrl: (String) -> Unit = {},
    /** Text of the last crash stored on this device, or `null` when the app never crashed here. */
    crashReportText: String? = null,
    onCopyCrashReport: (String) -> Unit = {},
    onClearCrashReport: () -> Unit = {},
    onConfigureWidgetInstance: ((Int, String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isFa = prefs.language == AppLanguage.FA
    val nav = SettingsNavStrings.forLanguage(isFa)
    val trimmedCrashReport = crashReportText?.takeIf { it.isNotBlank() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        val scrollState = rememberScrollState()
        val scope = rememberCoroutineScope()
        // Each section's top edge inside the scrolling page, measured once it is laid out.
        val anchors = remember { mutableStateMapOf<SettingsSection, Int>() }
        val activeSection by remember {
            derivedStateOf { activeSectionFor(anchors, scrollState.value) }
        }
        // The page scrolls inside the sheet; capping its height keeps the navigator on screen.
        val pageMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.7f

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Sticky navigator: one chip per section, the current one highlighted while scrolling.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("settings_nav"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsSection.entries.forEach { section ->
                    val badge = section == SettingsSection.ABOUT && trimmedCrashReport != null
                    FilterChip(
                        selected = activeSection == section,
                        onClick = {
                            scope.launch { scrollState.animateScrollTo(anchors[section] ?: 0) }
                        },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(section.label(nav))
                                if (badge) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .size(7.dp)
                                            .background(MaterialTheme.colorScheme.error, CircleShape)
                                            .testTag("settings_nav_crash_badge")
                                    )
                                }
                            }
                        },
                        leadingIcon = {
                            Icon(imageVector = section.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        modifier = Modifier.testTag("settings_nav_${section.name.lowercase()}")
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = pageMaxHeight)
                    .verticalScroll(scrollState)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                SectionFrame(
                    section = SettingsSection.APPEARANCE,
                    nav = nav,
                    onPositioned = { anchors[SettingsSection.APPEARANCE] = it }
                ) {
                    SettingsAppearanceSection(
                        prefs = prefs,
                        strings = strings,
                        onSetIsGridView = onSetIsGridView,
                        onSetThemeMode = onSetThemeMode,
                        onSetLanguage = onSetLanguage,
                        onSetPersianDigits = onSetPersianDigits
                    )
                }

                SectionFrame(
                    section = SettingsSection.MARKET,
                    nav = nav,
                    onPositioned = { anchors[SettingsSection.MARKET] = it }
                ) {
                    SettingsMarketBehaviorSection(
                        prefs = prefs,
                        strings = strings,
                        onSetRefreshInterval = onSetRefreshInterval,
                        onSetDataSaverMode = onSetDataSaverMode,
                        onToggleComparisonAsset = onToggleComparisonAsset,
                        onSetShowSupportCard = onSetShowSupportCard,
                        onSetHideUnpricedCategories = onSetHideUnpricedCategories
                    )
                }

                SectionFrame(
                    section = SettingsSection.WIDGET,
                    nav = nav,
                    onPositioned = { anchors[SettingsSection.WIDGET] = it }
                ) {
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
                }

                SectionFrame(
                    section = SettingsSection.UPDATES,
                    nav = nav,
                    onPositioned = { anchors[SettingsSection.UPDATES] = it }
                ) {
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
                }

                SectionFrame(
                    section = SettingsSection.ABOUT,
                    nav = nav,
                    onPositioned = { anchors[SettingsSection.ABOUT] = it }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (trimmedCrashReport != null) {
                            SettingsCrashReportSection(
                                strings = CrashReportStrings.forLanguage(isFa),
                                onCopy = { onCopyCrashReport(trimmedCrashReport) },
                                onClear = onClearCrashReport
                            )
                        }
                        SettingsAboutSection(
                            strings = nav,
                            privacy = PrivacyStrings.forLanguage(isFa),
                            isFa = isFa,
                            usePersianDigits = prefs.usePersianDigits,
                            repoSlug = prefs.githubRepoSlug,
                            onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                            onOpenUrl = onOpenUrl
                        )
                    }
                }
            }
        }
    }
}

/**
 * One section of the page: a numbered-looking header (icon, name, one-line hint) over its existing
 * content. [onPositioned] reports where the section starts, which is what the navigator scrolls to.
 */
@Composable
private fun SectionFrame(
    section: SettingsSection,
    nav: SettingsNavStrings,
    onPositioned: (Int) -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onPositioned(it.positionInParent().y.roundToInt()) }
            .testTag("settings_section_${section.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = section.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = section.label(nav),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = section.hint(nav),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        content()
    }
}
