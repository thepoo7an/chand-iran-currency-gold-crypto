package ir.thepoo7an.chand.ui.components.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.ActiveWidgetItem
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.WidgetConfigStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun SettingsWidgetSection(
    prefs: AppPreferences,
    strings: ChandStrings,
    availableAssets: List<MarketAsset>,
    activeWidgetInstances: List<ActiveWidgetItem> = emptyList(),
    onSetWidgetTranslucent: (Boolean) -> Unit,
    onSetWidgetOpacityPercent: (Int) -> Unit,
    onSetWidgetHeroAsset: (String) -> Unit,
    onConfigureWidgetInstance: ((Int, String) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val widgetConfigStrings = WidgetConfigStrings.forLanguage(isFa)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = strings.widgetSection,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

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
                    text = strings.widgetTranslucentLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = prefs.widgetTranslucent,
                    onCheckedChange = onSetWidgetTranslucent,
                    modifier = Modifier.testTag("widget_translucent_switch")
                )
            }
        }

        AnimatedVisibility(visible = prefs.widgetTranslucent) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.widgetOpacityLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(50, 70, 85).forEach { pct ->
                        SelectableOptionTile(
                            label = "${NumberFormatters.applyDigits(pct.toString(), prefs.usePersianDigits)}%",
                            selected = prefs.widgetOpacityPercent == pct,
                            hairline = marketColors.hairline,
                            onClick = { onSetWidgetOpacityPercent(pct) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("widget_opacity_$pct")
                        )
                    }
                }
            }
        }

        val heroCandidates = remember(availableAssets, prefs.pinnedIds) {
            val defaultOrder = listOf(
                "USD" to ("🇺🇸" to "USD"),
                "EUR" to ("🇪🇺" to "EUR"),
                "GOLD_18K" to ("✨" to "18K"),
                "GOLD_MESGHAL" to ("⚖️" to "MSQ"),
                "COIN_EMAMI" to ("🪙" to "SEKE"),
                "BTC" to ("₿" to "BTC"),
                "ETH" to ("Ξ" to "ETH"),
                "USDT" to ("₮" to "USDT")
            )
            val assetMap = availableAssets.associateBy { it.id }
            val baseIds = (defaultOrder.map { it.first } + prefs.pinnedIds).distinct()
            baseIds.mapNotNull { id ->
                val live = assetMap[id]
                val fallback = defaultOrder.firstOrNull { it.first == id }?.second
                when {
                    live != null -> Triple(live.id, live.badgeText, live.symbol)
                    fallback != null -> Triple(id, fallback.first, fallback.second)
                    else -> null
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = strings.widgetHeroAssetLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(heroCandidates, key = { it.first }) { (assetId, badge, symbol) ->
                    val selected = prefs.widgetHeroAssetId == assetId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else marketColors.hairline
                        ),
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSetWidgetHeroAsset(assetId) }
                            .testTag("widget_hero_$assetId")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(text = badge, fontSize = 13.sp)
                            Text(
                                text = symbol,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        if (activeWidgetInstances.isNotEmpty() && onConfigureWidgetInstance != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = widgetConfigStrings.instanceSummaryTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                activeWidgetInstances.forEach { instance ->
                    val customIds = prefs.widgetInstanceAssets[instance.appWidgetId]
                    val subtitle = if (!customIds.isNullOrEmpty()) {
                        "${widgetConfigStrings.instanceCustomTag}: ${customIds.joinToString(", ")}"
                    } else {
                        widgetConfigStrings.instanceDefaultTag
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, marketColors.hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("widget_instance_${instance.appWidgetId}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${if (isFa) instance.labelFa else instance.labelEn} #${NumberFormatters.applyDigits(instance.appWidgetId.toString(), prefs.usePersianDigits)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    onConfigureWidgetInstance(instance.appWidgetId, instance.receiverClassName)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text(
                                    text = widgetConfigStrings.configureInstanceAction,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        val previewMap = remember(availableAssets) { availableAssets.associateBy { it.id } }
        val usdPreview = previewMap["USD"]
        val eurPreview = previewMap["EUR"]
        val goldPreview = previewMap["GOLD_18K"]

        WidgetHomePreviewCard(
            prefs = prefs,
            strings = strings,
            usdPreview = usdPreview,
            eurPreview = eurPreview,
            goldPreview = goldPreview
        )

        LockScreenWidgetPreview(
            prefs = prefs,
            strings = strings,
            lockHero = previewMap[prefs.widgetHeroAssetId] ?: usdPreview,
            eurPreview = eurPreview,
            goldPreview = goldPreview
        )

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = marketColors.gold.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, marketColors.gold.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lock_widget_pre12_notice")
            ) {
                Text(
                    text = strings.lockScreenPreAndroid12Notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.gold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}
