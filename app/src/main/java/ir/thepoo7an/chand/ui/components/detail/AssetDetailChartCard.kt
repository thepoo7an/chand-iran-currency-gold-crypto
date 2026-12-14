package ir.thepoo7an.chand.ui.components.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.RemoteFeaturesConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.HistoryNormalizer.ChartDisplayMode
import ir.thepoo7an.chand.network.HistoryNormalizer.PreparedHistorySeries
import ir.thepoo7an.chand.ui.components.DeferredChartPrompt
import ir.thepoo7an.chand.ui.components.InteractiveHistoryChart
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun AssetDetailChartCard(
    preparedSeries: PreparedHistorySeries,
    selectedRange: TimeRange,
    chartMode: ChartDisplayMode,
    scrubbedIndex: Int?,
    historyDailyPoints: Boolean,
    isHistoryLoading: Boolean,
    isHistoryDeferred: Boolean,
    isOilUsd: Boolean,
    trendColor: Color,
    isFa: Boolean,
    prefs: AppPreferences,
    strings: ChandStrings,
    features: RemoteFeaturesConfig,
    onChartModeChange: (ChartDisplayMode) -> Unit,
    onScrubIndexChange: (Int?) -> Unit,
    onRetryHistory: () -> Unit,
    onLoadDeferredHistory: () -> Unit
) {
    val marketColors = LocalMarketColors.current

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val obsCountStr = NumberFormatters.applyDigits(
                            preparedSeries.observationCount.toString(),
                            prefs.usePersianDigits
                        )
                        val rangeName = if (isFa) selectedRange.labelFa else selectedRange.labelEn
                        val metaLabel = if (preparedSeries.hasSufficientHistory) {
                            "$rangeName · $obsCountStr ${strings.chartPointsSuffix}"
                        } else {
                            rangeName
                        }
                        Text(
                            text = metaLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("chart_metadata_label")
                        )
                        if (preparedSeries.hasGaps) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = marketColors.gold.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = strings.chartGapDetectedNotice,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.gold,
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("chart_gap_badge")
                                )
                            }
                        }
                    }
                    if (preparedSeries.hasSufficientHistory) {
                        val dateSpan = ChartDateFormat.formatDateRangeSpan(
                            startSec = preparedSeries.minTimestampSec,
                            endSec = preparedSeries.maxTimestampSec,
                            isFa = isFa,
                            usePersianDigits = prefs.usePersianDigits
                        )
                        if (dateSpan.isNotEmpty()) {
                            Text(
                                text = dateSpan,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                maxLines = 1,
                                modifier = Modifier.testTag("chart_date_range_label")
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChartModeChip(
                        selected = chartMode == ChartDisplayMode.LINE,
                        label = strings.chartModeLine,
                        icon = Icons.AutoMirrored.Outlined.ShowChart,
                        hairline = marketColors.hairline,
                        onClick = { onChartModeChange(ChartDisplayMode.LINE) },
                        modifier = Modifier.testTag("chart_mode_line")
                    )
                    ChartModeChip(
                        selected = chartMode == ChartDisplayMode.BAR,
                        label = strings.chartModeBar,
                        icon = Icons.Outlined.BarChart,
                        hairline = marketColors.hairline,
                        onClick = { onChartModeChange(ChartDisplayMode.BAR) },
                        modifier = Modifier.testTag("chart_mode_bar")
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    !features.enableHistoricalCharts -> {
                        Text(
                            text = strings.chartsDisabledNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                    isHistoryDeferred && !preparedSeries.hasSufficientHistory -> {
                        DeferredChartPrompt(
                            strings = DataSaverStrings.forLanguage(isFa),
                            onLoad = onLoadDeferredHistory
                        )
                    }
                    isHistoryLoading && !preparedSeries.hasSufficientHistory -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    !preparedSeries.hasSufficientHistory -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .padding(12.dp)
                                .testTag("history_unavailable_state")
                        ) {
                            Text(
                                text = strings.historyUnavailable,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = onRetryHistory) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = strings.retryLabel)
                            }
                        }
                    }
                    else -> {
                        InteractiveHistoryChart(
                            series = preparedSeries,
                            mode = chartMode,
                            lineColor = trendColor,
                            gridColor = marketColors.hairline,
                            axisLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedIndex = scrubbedIndex,
                            isUsdPerBarrel = isOilUsd,
                            usePersianDigits = prefs.usePersianDigits,
                            onSelectIndex = onScrubIndexChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(126.dp)
                                .padding(top = 4.dp, bottom = 2.dp)
                        )
                    }
                }
            }

            if (preparedSeries.hasSufficientHistory) {
                val firstPt = preparedSeries.points.first()
                val lastPt = preparedSeries.points.last()
                val midTs = (firstPt.timestampSec + lastPt.timestampSec) / 2L
                val showYear = selectedRange == TimeRange.Y1 || selectedRange == TimeRange.M1
                val showTime = selectedRange == TimeRange.H24 && !historyDailyPoints

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 58.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val ticks = listOf(
                            Triple(firstPt.timestampSec, Alignment.Start, 1f),
                            Triple(midTs, Alignment.CenterHorizontally, 0.78f),
                            Triple(lastPt.timestampSec, Alignment.End, 1f)
                        )
                        ticks.forEach { (ts, align, alpha) ->
                            if (showTime) {
                                Column(horizontalAlignment = align) {
                                    Text(
                                        text = ChartDateFormat.formatAxis(
                                            ts,
                                            isFa = isFa,
                                            usePersianDigits = prefs.usePersianDigits,
                                            timeOnly = true,
                                            includeYear = false
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
                                    )
                                    Text(
                                        text = ChartDateFormat.formatAxis(
                                            ts,
                                            isFa = isFa,
                                            usePersianDigits = prefs.usePersianDigits,
                                            timeOnly = false,
                                            includeYear = false
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha * 0.8f)
                                    )
                                }
                            } else {
                                Text(
                                    text = ChartDateFormat.formatAxis(
                                        ts,
                                        isFa = isFa,
                                        usePersianDigits = prefs.usePersianDigits,
                                        timeOnly = false,
                                        includeYear = showYear
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
