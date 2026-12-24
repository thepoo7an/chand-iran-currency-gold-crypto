package ir.thepoo7an.chand.ui.components.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.ChartComparison
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import kotlin.math.max
import kotlin.math.min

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
    var scrubbedTimestampSec by remember(summary) { mutableStateOf<Long?>(null) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = marketColors.gold
    val hairline = marketColors.hairline

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, hairline),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = uStrings.compareLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (summary != null) {
                    val activeTs = scrubbedTimestampSec
                    val rangeLabel = if (activeTs != null) {
                        ChartDateFormat.formatPoint(
                            timestampSec = activeTs,
                            isFa = isFa,
                            usePersianDigits = usePersianDigits,
                            includeTime = (summary.overlapEndSec - summary.overlapStartSec) <= 3L * 86_400L,
                            includeYear = false
                        )
                    } else {
                        val includeTime = (summary.overlapEndSec - summary.overlapStartSec) <= 3L * 86_400L
                        val startStr = ChartDateFormat.formatPoint(
                            summary.overlapStartSec, isFa, usePersianDigits, includeTime, includeYear = false
                        )
                        val endStr = ChartDateFormat.formatPoint(
                            summary.overlapEndSec, isFa, usePersianDigits, includeTime, includeYear = false
                        )
                        "$startStr – $endStr"
                    }
                    Text(
                        text = rangeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeTs != null) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("chart_comparison_window_label")
                    )
                }
            }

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
                        onClick = {
                            onSelectComparison(if (candidate.id == comparisonAssetId) null else candidate)
                        },
                        label = { Text(if (isFa) candidate.nameFa else candidate.symbol) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("compare_chip_${candidate.id}")
                    )
                }
            }

            if (selectedAsset != null) {
                when {
                    isComparisonLoading -> Text(
                        text = uStrings.compareLoadingLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("chart_comparison_loading")
                    )
                    summary == null -> Text(
                        text = uStrings.compareUnavailableLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("chart_comparison_unavailable")
                    )
                    else -> {
                        val allPct = listOf(
                            summary.primary.minPct,
                            summary.primary.maxPct,
                            summary.secondary.minPct,
                            summary.secondary.maxPct,
                            0.0
                        )
                        val minPct = allPct.minOrNull() ?: -1.0
                        val maxPct = allPct.maxOrNull() ?: 1.0
                        val minTs = min(summary.primary.points.first().first, summary.secondary.points.first().first)
                        val maxTs = max(summary.primary.points.last().first, summary.secondary.points.last().first)
                        val spanTs = max(1L, maxTs - minTs)

                        val scrubbedPrimary = scrubbedTimestampSec?.let { ChartComparison.nearestPointAt(summary.primary, it) }
                        val scrubbedSecondary = scrubbedTimestampSec?.let { ChartComparison.nearestPointAt(summary.secondary, it) }

                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(104.dp)
                                .pointerInput(minTs, maxTs) {
                                    detectTapGestures { offset ->
                                        val frac = (offset.x / max(1f, size.width.toFloat())).coerceIn(0f, 1f)
                                        scrubbedTimestampSec = minTs + (spanTs * frac).toLong()
                                    }
                                }
                                .pointerInput(minTs, maxTs) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = { scrubbedTimestampSec = null },
                                        onDragCancel = { scrubbedTimestampSec = null }
                                    ) { change, _ ->
                                        change.consume()
                                        val frac = (change.position.x / max(1f, size.width.toFloat())).coerceIn(0f, 1f)
                                        scrubbedTimestampSec = minTs + (spanTs * frac).toLong()
                                    }
                                }
                                .testTag("chart_comparison_canvas")
                        ) {
                            val padY = 6.dp.toPx()
                            val usableW = max(1f, size.width)
                            val usableH = max(1f, size.height - padY * 2f)
                            val spanPct = max(0.05, maxPct - minPct)

                            if (0.0 in minPct..maxPct) {
                                val zeroY = padY + ((maxPct - 0.0) / spanPct * usableH).toFloat()
                                drawLine(
                                    color = hairline,
                                    start = Offset(0f, zeroY),
                                    end = Offset(size.width, zeroY),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }

                            fun xFor(ts: Long): Float = ((ts - minTs).toDouble() / spanTs.toDouble() * usableW).toFloat()
                            fun yFor(pct: Double): Float = padY + ((maxPct - pct) / spanPct * usableH).toFloat()

                            fun buildPath(pts: List<Pair<Long, Double>>): Path = Path().apply {
                                pts.forEachIndexed { idx, (ts, pct) ->
                                    val x = xFor(ts)
                                    val y = yFor(pct)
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

                            val activeTs = scrubbedTimestampSec
                            if (activeTs != null) {
                                val cursorX = xFor(activeTs)
                                drawLine(
                                    color = hairline.copy(alpha = 0.9f),
                                    start = Offset(cursorX, 0f),
                                    end = Offset(cursorX, size.height),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                                )
                                scrubbedPrimary?.let { (ts, pct) ->
                                    drawCircle(primaryColor, radius = 4.dp.toPx(), center = Offset(xFor(ts), yFor(pct)))
                                }
                                scrubbedSecondary?.let { (ts, pct) ->
                                    drawCircle(secondaryColor, radius = 4.dp.toPx(), center = Offset(xFor(ts), yFor(pct)))
                                }
                            }
                        }

                        val displayPrimaryPct = scrubbedPrimary?.second ?: summary.primary.latestChangePct
                        val displaySecondaryPct = scrubbedSecondary?.second ?: summary.secondary.latestChangePct
                        val displayGap = displayPrimaryPct - displaySecondaryPct

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val pPct = NumberFormatters.applyDigits(
                                    NumberFormatters.formatSignedPercent(displayPrimaryPct, 2),
                                    usePersianDigits
                                )
                                val sPct = NumberFormatters.applyDigits(
                                    NumberFormatters.formatSignedPercent(displaySecondaryPct, 2),
                                    usePersianDigits
                                )
                                val gap = NumberFormatters.applyDigits(
                                    NumberFormatters.formatSignedPercent(displayGap, 2),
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
