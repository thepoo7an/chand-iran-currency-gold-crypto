package ir.thepoo7an.chand.ui.components.portfolio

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import ir.thepoo7an.chand.data.PortfolioHistoryCalculator
import ir.thepoo7an.chand.data.PortfolioHistoryPoint
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend
import kotlin.math.max

@Composable
internal fun PortfolioHistoryCard(
    points: List<PortfolioHistoryPoint>,
    uStrings: UpgradeFeatureStrings,
    isFa: Boolean,
    usePersianDigits: Boolean,
    includedAssetCount: Int = 0,
    totalNonCashAssetCount: Int = 0,
    hideBalances: Boolean = false
) {
    val marketColors = LocalMarketColors.current
    val hairline = marketColors.hairline
    val hasChart = points.size >= 2

    if (!hasChart && totalNonCashAssetCount <= 0) return

    if (!hasChart) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, hairline),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("portfolio_history_collecting_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = uStrings.portfolioHistoryTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = uStrings.portfolioHistoryCollecting,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val firstPoint = points.first()
    val lastPoint = points.last()
    val minTs = firstPoint.timestampSec
    val maxTs = lastPoint.timestampSec
    val spanTs = max(1L, maxTs - minTs)
    val includeTime = spanTs <= 3L * 86_400L

    var scrubbedTimestampSec by remember(points) { mutableStateOf<Long?>(null) }
    val activePoint = scrubbedTimestampSec?.let { PortfolioHistoryCalculator.nearestPointAt(points, it) }
    val displayPoint = activePoint ?: lastPoint

    val deltaToman = displayPoint.totalToman - firstPoint.totalToman
    val deltaPct = if (firstPoint.totalToman > 0.0) (deltaToman / firstPoint.totalToman) * 100.0 else 0.0
    val trend = resolvePriceTrend(deltaToman, deltaPct, hasChangeData = true)
    val lineColor = marketColors.trendColor(trend)
    val primaryColor = MaterialTheme.colorScheme.primary

    val rangeLabel = if (activePoint != null) {
        ChartDateFormat.formatPoint(
            timestampSec = activePoint.timestampSec,
            isFa = isFa,
            usePersianDigits = usePersianDigits,
            includeTime = includeTime,
            includeYear = false
        )
    } else {
        val startStr = ChartDateFormat.formatPoint(
            timestampSec = minTs,
            isFa = isFa,
            usePersianDigits = usePersianDigits,
            includeTime = includeTime,
            includeYear = false
        )
        val endStr = ChartDateFormat.formatPoint(
            timestampSec = maxTs,
            isFa = isFa,
            usePersianDigits = usePersianDigits,
            includeTime = includeTime,
            includeYear = false
        )
        "$startStr – $endStr"
    }

    val coverageLabel = if (totalNonCashAssetCount > 0 && includedAssetCount < totalNonCashAssetCount) {
        uStrings.portfolioHistoryCoverage
            .replace("{included}", NumberFormatters.applyDigits(includedAssetCount.toString(), usePersianDigits))
            .replace("{total}", NumberFormatters.applyDigits(totalNonCashAssetCount.toString(), usePersianDigits))
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_history_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = uStrings.portfolioHistoryTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = uStrings.portfolioHistorySubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = if (hideBalances) "••••••"
                            else NumberFormatters.formatDeltaWithArrow(deltaToman, deltaPct, usePersianDigits),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = lineColor,
                            modifier = Modifier.testTag("portfolio_history_delta")
                        )
                    }
                    if (activePoint != null) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val unit = if (isFa) "تومان" else "TMN"
                            val formattedVal = if (hideBalances) "••••••"
                            else "${NumberFormatters.formatToman(activePoint.totalToman, usePersianDigits)} $unit"
                            Text(
                                text = formattedVal,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("portfolio_history_scrub_value")
                            )
                        }
                    }
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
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
                    .testTag("portfolio_history_canvas")
            ) {
                val minVal = points.minOf { it.totalToman }
                val maxVal = points.maxOf { it.totalToman }
                val spanVal = max(1.0, maxVal - minVal)
                val padY = 6.dp.toPx()
                val usableW = max(1f, size.width)
                val usableH = max(1f, size.height - padY * 2f)

                fun xFor(ts: Long): Float = ((ts - minTs).toDouble() / spanTs.toDouble() * usableW).toFloat()
                fun yFor(value: Double): Float = padY + ((maxVal - value) / spanVal * usableH).toFloat()

                val linePath = Path()
                val fillPath = Path()
                points.forEachIndexed { idx, pt ->
                    val x = xFor(pt.timestampSec)
                    val y = yFor(pt.totalToman)
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    if (idx == points.lastIndex) {
                        fillPath.lineTo(x, size.height)
                        fillPath.close()
                    }
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.0f))
                    )
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )

                if (activePoint != null) {
                    val cx = xFor(activePoint.timestampSec)
                    val cy = yFor(activePoint.totalToman)
                    drawLine(
                        color = hairline.copy(alpha = 0.9f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, size.height),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    )
                    drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = Offset(cx, cy))
                } else {
                    drawCircle(
                        color = lineColor,
                        radius = 3.5.dp.toPx(),
                        center = Offset(xFor(lastPoint.timestampSec), yFor(lastPoint.totalToman))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (coverageLabel != null) {
                    Text(
                        text = coverageLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("portfolio_history_coverage")
                    )
                } else {
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(1.dp))
                }
                Text(
                    text = rangeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (activePoint != null) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("portfolio_history_range_label")
                )
            }
        }
    }
}
