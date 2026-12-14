package ir.thepoo7an.chand.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.ui.components.TrafficDiagnosticsSection
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.strings.MarketBehaviorStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.TrafficDiagnosticsStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun SettingsMarketBehaviorSection(
    prefs: AppPreferences,
    strings: ChandStrings,
    onSetRefreshInterval: (Int) -> Unit,
    onSetDataSaverMode: (DataSaverMode) -> Unit,
    onToggleComparisonAsset: (String) -> Unit,
    onSetShowSupportCard: (Boolean) -> Unit,
    onSetHideUnpricedCategories: (Boolean) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA

    // Auto-refresh interval
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = strings.autoRefreshSection,
            style = MaterialTheme.typography.labelLarge,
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

    // Data saver: off / automatic on metered networks (default) / always.
    val dataSaverStrings = DataSaverStrings.forLanguage(isFa)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = dataSaverStrings.sectionTitle,
            style = MaterialTheme.typography.labelLarge,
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

    // Hide categories without live feeds (e.g. Crude Oil)
    val behaviorStrings = MarketBehaviorStrings.forLanguage(isFa)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = behaviorStrings.hideUnpricedCategoriesLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            )
            Switch(
                checked = prefs.hideUnpricedCategories,
                onCheckedChange = onSetHideUnpricedCategories,
                modifier = Modifier.testTag("hide_unpriced_categories_switch")
            )
        }
    }

    // Multi-Source Price Comparison Section
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = strings.comparisonSectionTitle,
            style = MaterialTheme.typography.labelLarge,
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

    // Diagnostics & network usage
    TrafficDiagnosticsSection(
        strings = TrafficDiagnosticsStrings.forLanguage(isFa),
        usePersianDigits = prefs.usePersianDigits,
        modifier = Modifier.fillMaxWidth()
    )

    // Optional Support Development Card Toggle
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = strings.supportCardToggleLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            )
            Switch(
                checked = prefs.showSupportCard,
                onCheckedChange = onSetShowSupportCard,
                modifier = Modifier.testTag("support_card_switch")
            )
        }
    }
}
