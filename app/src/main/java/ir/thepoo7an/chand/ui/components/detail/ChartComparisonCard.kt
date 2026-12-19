package ir.thepoo7an.chand.ui.components.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.ChartComparison
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import kotlin.math.max

@Composable
internal fun ChartComparisonCard(
    primaryAsset: MarketAsset,
    primaryPoints: List<AssetHistoryPoint>,
    comparisonAssetId: String?,
    comparisonPoints: List<AssetHistoryPoint>,
    isComparisonLoading: Boolean,
    candidateAssets: List<MarketAsset>,
    isFa: Boolean,
    usePersianDigits: Boolean,
    onSelectComparison: (MarketAsset?) -> Unit
) {
    if (candidateAssets.isEmpty()) return
    val marketColors = LocalMarketColors.current
    val uStrings = UpgradeFeatureStrings.forLanguage(isFa)
    val selectedAsset = candidateAssets.firstOrNull { it.id == comparisonAssetId }
    val summary = remember(primaryPoints, comparisonPoints) {
        ChartComparison.buildSummary(primaryPoints, comparisonPoints)
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = marketColors.gold

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chart_comparison_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = uStrings.compareLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "cmp_off") {
                    FilterChip(
                        selected = comparisonAssetId == null,
                        onClick = { onSelectComparison(null) },
                        label = { Text(uStrings.compareOffLabel) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("compare_chip_off")
                    )
                }
                items(candidateAssets, key = { it.id }) { candidate ->
                    FilterChip(
                        selected = candidate.id == comparisonAssetId,
                        onClick = { onSelectComparison(candidate) },
                        label = { Text(if (isFa) candidate.nameFa else candidate.symbol) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("compare_chip_${candidate.id}")
                    )
                }
            }

            if (selectedAsset != null) {
                when {
                    isComparisonLoading -> {
                        Text(
                            text = uStrings.compareLoadingLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    summary == null -> {
                        Text(
                            text = uStrings.compareUnavailableLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        val minPct = minOf(summary.primary.minPct, summary.secondary.minPct)
                        val maxPct = maxOf(summary.primary.maxPct, summary.secondary.maxPct)
                        val minTs = minOf(summary.primary.points.first().first, summary.secondary.points.first().first)
                        val maxTs = maxOf(summary.primary.points.last().first, summary.secondary.points.last().first)

                        val hairline = marketColors.hairline
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .testTag("chart_comparison_canvas")
                        ) {
                            val padY = 6.dp.toPx()
                            val usableW = max(1f, size.width)
                            val usableH = max(1f, size.height - padY * 2f)
                            val spanPct = max(0.05, maxPct - minPct)
                            val spanTs = max(1L, maxTs - minTs).toDouble()

                            // Zero reference baseline
                            if (0.0 in minPct..maxPct) {
                                val zeroY = padY + ((maxPct - 0.0) / spanPct * usableH).toFloat()
                                drawLine(
                                    color = hairline,
                                    start = Offset(0f, zeroY),
                                    end = Offset(size.width, zeroY),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }

                            fun buildPath(pts: List<Pair<Long, Double>>): Path = Path().apply {
                                pts.forEachIndexed { idx, (ts, pct) ->
                                    val x = ((ts - minTs).toDouble() / spanTs * usableW).toFloat()
                                    val y = padY + ((maxPct - pct) / spanPct * usableH).toFloat()
                                    if (idx == 0) moveTo(x, y) else lineTo(x, y)
                                }
                            }

                            drawPath(
                                path = buildPath(summary.primary.points),
                                color = primaryColor,
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawPath(
                                path = buildPath(summary.secondary.points),
                                color = secondaryColor,
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                                )
                            )
                        }

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val pPct = NumberFormatters.applyDigits(
                                    NumberFormatters.formatSignedPercent(summary.primary.latestChangePct, 2),
                                    usePersianDigits
                                )
                                val sPct = NumberFormatters.applyDigits(
                                    NumberFormatters.formatSignedPercent(summary.secondary.latestChangePct, 2),
                                    usePersianDigits
                                )
                                val gap = NumberFormatters.applyDigits(
                                    NumberFormatters.formatSignedPercent(summary.spreadPercentagePoints, 2),
                                    usePersianDigits
                                )
                                Text(
                                    text = "${primaryAsset.symbol}: $pPct",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryColor
                                )
                                Text(
                                    text = "${selectedAsset.symbol}: $sPct",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = secondaryColor
                                )
                                Text(
                                    text = "${uStrings.compareSpreadLabel}: $gap",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
