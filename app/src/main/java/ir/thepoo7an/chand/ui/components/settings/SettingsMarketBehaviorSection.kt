package ir.thepoo7an.chand.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.strings.MarketBehaviorStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun SettingsMarketBehaviorSection(
    prefs: AppPreferences,
    strings: ChandStrings,
    onSetRefreshInterval: (Int) -> Unit,
    onSetDataSaverMode: (DataSaverMode) -> Unit,
    onToggleComparisonAsset: (String) -> Unit,
    onSetHideUnpricedCategories: (Boolean) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val groupStrings = SettingsGroupStrings.forLanguage(isFa)
    val dataSaverStrings = DataSaverStrings.forLanguage(isFa)
    val behaviorStrings = MarketBehaviorStrings.forLanguage(isFa)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSectionHeader(
            icon = Icons.Outlined.Tune,
            title = groupStrings.marketDataGroupTitle
        )
        SettingsCardGroup {
            // Auto-refresh interval
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.autoRefreshSection,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val intervals = listOf(15, 30, 60, 0)
                    intervals.forEach { sec ->
                        val label = if (sec == 0) {
                            strings.manualRefreshOnly
                        } else {
                            "${NumberFormatters.applyDigits(sec.toString(), prefs.usePersianDigits)} ${strings.secondsUnit}"
                        }
                        SelectableOptionTile(
                            label = label,
                            selected = prefs.refreshIntervalSeconds == sec,
                            hairline = marketColors.hairline,
                            onClick = { onSetRefreshInterval(sec) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("refresh_interval_$sec")
                        )
                    }
                }
            }

            SettingsDivider()

            // Data saver: off / automatic on metered networks (default) / always.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = dataSaverStrings.sectionTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DataSaverMode.entries.forEach { mode ->
                        SelectableOptionTile(
                            label = dataSaverStrings.optionLabel(mode),
                            selected = prefs.dataSaverMode == mode,
                            hairline = marketColors.hairline,
                            onClick = { onSetDataSaverMode(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("data_saver_${mode.name}")
                        )
                    }
                }
                Text(
                    text = dataSaverStrings.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier.testTag("data_saver_hint")
                )
            }

            SettingsDivider()

            // Hide categories without live feeds (e.g. Crude Oil)
            SettingsSwitchRow(
                title = behaviorStrings.hideUnpricedCategoriesLabel,
                checked = prefs.hideUnpricedCategories,
                onCheckedChange = onSetHideUnpricedCategories,
                switchTestTag = "hide_unpriced_categories_switch"
            )

            SettingsDivider()

            // Multi-Source Price Comparison Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.comparisonSectionTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = strings.comparisonSectionSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppPreferences.CONFIGURABLE_COMPARISON_IDS.forEach { assetId ->
                        val enabled = assetId in prefs.comparisonAssetIds
                        val chipLabel = when (assetId) {
                            "GOLD_18K" -> if (isFa) "طلا ۱۸" else "18K"
                            else -> assetId
                        }
                        SelectableOptionTile(
                            label = chipLabel,
                            selected = enabled,
                            hairline = marketColors.hairline,
                            onClick = { onToggleComparisonAsset(assetId) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("comparison_toggle_$assetId")
                        )
                    }
                }
            }
        }
    }
}
