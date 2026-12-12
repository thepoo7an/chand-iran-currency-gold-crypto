package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.data.SpreadSummary
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.RemoteFeaturesConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.HistoryNormalizer
import ir.thepoo7an.chand.network.HistoryNormalizer.ChartDisplayMode
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.strings.DerivedFxStrings
import ir.thepoo7an.chand.ui.strings.ShareCardStrings
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import ir.thepoo7an.chand.ui.strings.SpreadStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetDetailSheet(
    asset: MarketAsset,
    isPinned: Boolean,
    historyPoints: List<AssetHistoryPoint>,
    historySourceLabel: String,
    /** The points are daily closes: their clock time is a stamping convention and is not shown. */
    historyDailyPoints: Boolean = false,
    /** Highest price the source recorded over the shown period (its bars'/days' highs), when published. */
    historyRangeHigh: Double? = null,
    /** Lowest price the source recorded over the shown period (its bars'/days' lows), when published. */
    historyRangeLow: Double? = null,
    isHistoryLoading: Boolean,
    selectedRange: TimeRange,
    prefs: AppPreferences,
    strings: ChandStrings,
    features: RemoteFeaturesConfig = RemoteFeaturesConfig(),
    onSelectRange: (TimeRange) -> Unit,
    onRetryHistory: () -> Unit,
    onTogglePin: () -> Unit,
    onConvertClick: () -> Unit,
    onSourceBreakdownClick: () -> Unit = {},
    onSetAlertClick: () -> Unit = {},
    spread: SpreadSummary? = null,
    /** The data saver held this long-range chart back (nothing cached); offer [onLoadDeferredHistory]. */
    isHistoryDeferred: Boolean = false,
    onLoadDeferredHistory: () -> Unit = onRetryHistory,
    /** Shares this asset's price as an image; `null` hides the button. */
    onShareClick: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    var chartMode by remember(asset.id) { mutableStateOf(ChartDisplayMode.LINE) }

    val preparedSeries = remember(historyPoints, selectedRange) {
        val latestTs = historyPoints.maxOfOrNull { it.timestampSec }
        HistoryNormalizer.prepareChartSeries(
            points = historyPoints,
            range = selectedRange,
            nowSec = latestTs,
            applyRangeCutoff = latestTs != null,
            removeSpikes = false
        )
    }
    var scrubbedIndex by remember(preparedSeries.points) { mutableStateOf<Int?>(null) }

    val isOilUsd = asset.isUsdPerBarrel
    val activePoint = scrubbedIndex?.let { idx -> preparedSeries.points.getOrNull(idx) }
    val displayPrimaryPrice = activePoint?.priceToman ?: asset.primaryPriceValue

    val seriesSpanSec = (preparedSeries.maxTimestampSec - preparedSeries.minTimestampSec).coerceAtLeast(0L)
    val useSeriesDelta = preparedSeries.hasSufficientHistory &&
        (scrubbedIndex != null || selectedRange != TimeRange.H24 || seriesSpanSec >= 6L * 3600L)

    val (rangeChangePrimary, rangeChangePct, hasDisplayChange, isPeriodChange) = remember(
        preparedSeries,
        useSeriesDelta,
        asset.change24hToman,
        asset.change24hUsd,
        asset.change24hPercent,
        asset.isChange24hAvailable,
        scrubbedIndex,
        isOilUsd
    ) {
        if (useSeriesDelta) {
            val first = preparedSeries.openPrice
            val target = activePoint?.priceToman ?: preparedSeries.closePrice
            val diff = target - first
            val pct = if (first > 0.0) (diff / first) * 100.0 else asset.change24hPercent
            listOf(diff, pct, true, true)
        } else if (isOilUsd) {
            listOf(asset.change24hUsd ?: 0.0, asset.change24hPercent, asset.isChange24hAvailable, false)
        } else {
            listOf(asset.change24hToman, asset.change24hPercent, asset.isChange24hAvailable, false)
        }
    }
    val deltaPrimaryValue = rangeChangePrimary as Double
    val deltaPctValue = rangeChangePct as Double
    val hasChangeBool = hasDisplayChange as Boolean
    val isPeriodDelta = isPeriodChange as Boolean

    // Highest / lowest *recorded* price of the shown period (never an average): the real maximum and minimum
    // of the drawn points, widened by the source's own recorded extremes of the same period - the day's
    // high/low for 24H (an exchange's 24h high/low) and the bars' highs and lows for longer ranges (UDF `h`/`l`).
    val (rangeHigh, rangeLow) = remember(
        preparedSeries,
        selectedRange,
        asset.high24hToman,
        asset.low24hToman,
        asset.high24hUsd,
        asset.low24hUsd,
        historyRangeHigh,
        historyRangeLow,
        isOilUsd
    ) {
        val assetHigh = if (isOilUsd) asset.high24hUsd else asset.high24hToman
        val assetLow = if (isOilUsd) asset.low24hUsd else asset.low24hToman
        if (preparedSeries.hasSufficientHistory) {
            val maxHist = preparedSeries.maxPrice
            val minHist = preparedSeries.minPrice
            if (selectedRange == TimeRange.H24) {
                listOfNotNull(maxHist, assetHigh, historyRangeHigh).maxOrNull() to
                    listOfNotNull(minHist, assetLow, historyRangeLow).minOrNull()
            } else {
                listOfNotNull(maxHist, historyRangeHigh).maxOrNull() to
                    listOfNotNull(minHist, historyRangeLow).minOrNull()
            }
        } else {
            assetHigh to assetLow
        }
    }

    val trendDirection = resolvePriceTrend(
        changeAmount = deltaPrimaryValue,
        changePct = deltaPctValue,
        hasChangeData = hasChangeBool
    )
    val trendColor = marketColors.trendColor(trendDirection)
    val trendBg = marketColors.trendContainerColor(trendDirection)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            androidx.compose.material3.BottomSheetDefaults.DragHandle(
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssetBadge(
                    assetId = asset.id,
                    category = asset.category,
                    fallbackText = asset.badgeText,
                    accentHex = asset.accentHex,
                    size = 42.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isFa) asset.nameFa else asset.nameEn,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = asset.symbol,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onShareClick != null && asset.hasUsablePrimaryPrice) {
                    IconButton(
                        onClick = onShareClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("detail_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = ShareCardStrings.forLanguage(isFa).shareAction,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onTogglePin,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("detail_pin_button")
                ) {
                    Icon(
                        imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (isPinned) strings.unpinAsset else strings.pinAsset,
                        tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Hero Price + Period Delta vs 24h Delta
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            onClickLabel = strings.sourceTapHint,
                            onClick = onSourceBreakdownClick
                        )
                        .minimumInteractiveComponentSize()
                        .testTag("detail_hero_price_trigger")
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        val isUnavailablePrice = activePoint == null &&
                            (asset.freshness == DataFreshness.UNAVAILABLE || displayPrimaryPrice <= 0.0)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = when {
                                    isUnavailablePrice -> "—"
                                    isOilUsd -> NumberFormatters.formatUsd(displayPrimaryPrice, prefs.usePersianDigits)
                                    else -> NumberFormatters.formatToman(displayPrimaryPrice, prefs.usePersianDigits)
                                },
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (!isUnavailablePrice) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isOilUsd) strings.usdPerBarrelUnit else strings.tomanUnit,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }
                    }
                    val subtitleText = when {
                        // The scrubbed point's own date and Tehran time (Jalali), e.g. "۱۴ آذر ۱۴۰۵، ۱۱:۰۵".
                        activePoint != null -> ChartDateFormat.formatPoint(
                            timestampSec = activePoint.timestampSec,
                            isFa = isFa,
                            usePersianDigits = prefs.usePersianDigits,
                            includeTime = !historyDailyPoints,
                            includeYear = true
                        )
                        isOilUsd && asset.priceToman > 0.0 ->
                            "${strings.oilTomanEstimatePrefix} ${NumberFormatters.formatToman(asset.priceToman, prefs.usePersianDigits)} ${strings.tomanUnit}"
                        isOilUsd -> strings.chartInteractiveHint
                        else -> asset.priceUsd?.let { usd ->
                            val usdText = NumberFormatters.formatUsd(usd, prefs.usePersianDigits)
                            // Crypto dollar prices are decided apart from the Toman price; say where from.
                            val usdSource = ProviderLabels.usdSourceShort(asset.usdPriceSourceLabel, isFa)
                            if (usdSource.isNotEmpty()) "$usdText · $usdSource" else usdText
                        } ?: strings.chartInteractiveHint
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (activePoint != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (hasChangeBool) {
                        val rangeLabelText = if (isPeriodDelta) {
                            "${strings.periodChangeLabel} (${if (isFa) selectedRange.labelFa else selectedRange.labelEn})"
                        } else {
                            strings.change24hLabel
                        }
                        Text(
                            text = rangeLabelText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = trendBg,
                        modifier = Modifier.testTag("detail_trend_badge")
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val badgeText = if (!hasChangeBool) {
                                strings.change24hUnavailable
                            } else if (isOilUsd) {
                                val deltaStr = NumberFormatters.formatUsdDeltaWithArrow(
                                    deltaPrimaryValue,
                                    deltaPctValue,
                                    prefs.usePersianDigits
                                )
                                val pctStr = NumberFormatters.formatPercent(deltaPctValue, prefs.usePersianDigits)
                                "$deltaStr ($pctStr)"
                            } else {
                                val deltaStr = NumberFormatters.formatDeltaWithArrow(
                                    deltaPrimaryValue,
                                    deltaPctValue,
                                    prefs.usePersianDigits
                                )
                                val pctStr = NumberFormatters.formatPercent(deltaPctValue, prefs.usePersianDigits)
                                "$deltaStr ($pctStr)"
                            }
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelLarge,
                                color = trendColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Interactive Chart Container + Mode Switcher + Y-Axis & Real Date Span Footer
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, marketColors.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Chart Header Bar: Metadata (Range + Obs Count + Gap indicator) + Line/Bar Switcher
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

                        // Line / Bar Mode Switcher
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChartModeChip(
                                selected = chartMode == ChartDisplayMode.LINE,
                                label = strings.chartModeLine,
                                icon = Icons.AutoMirrored.Outlined.ShowChart,
                                hairline = marketColors.hairline,
                                onClick = { chartMode = ChartDisplayMode.LINE },
                                modifier = Modifier.testTag("chart_mode_line")
                            )
                            ChartModeChip(
                                selected = chartMode == ChartDisplayMode.BAR,
                                label = strings.chartModeBar,
                                icon = Icons.Outlined.BarChart,
                                hairline = marketColors.hairline,
                                onClick = { chartMode = ChartDisplayMode.BAR },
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
                                    onSelectIndex = { scrubbedIndex = it },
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

            Spacer(modifier = Modifier.height(8.dp))

            // TimeRange Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimeRange.entries.forEach { range ->
                    val selected = range == selectedRange
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectRange(range) }
                            .testTag("range_${range.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (isFa) range.labelFa else range.labelEn,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Dynamic Range High / Low / Real History Source
            val statusNotes = buildList {
                when (asset.freshness) {
                    DataFreshness.DELAYED -> add(strings.delayedBadge)
                    DataFreshness.CACHED -> add(strings.cachedBadge)
                    DataFreshness.UNAVAILABLE -> add(strings.unavailableBadge)
                    DataFreshness.LIVE -> Unit
                }
                if (asset.disputed) add(strings.disputedLabel)
                else if (asset.singleSource && historySourceLabel.isEmpty()) add(strings.singleSourceLabel)
            }
            // The provider label is generated dynamically ("Calculated Median (Wallex+Bitpin)"), so it is
            // mapped to a fixed short label here; a status note next to it would only make the pill
            // narrower than the text it has to hold. The notes are already shown as badges above.
            val baseSource = ProviderLabels.short(
                // "No source" is not the same claim as "live". Oil never has a live Iranian source, so an
                // empty label there used to put "LIVE" next to a stored price.
                raw = historySourceLabel.ifEmpty {
                    asset.sourceLabel.ifEmpty {
                        when (asset.freshness) {
                            DataFreshness.LIVE -> strings.liveBadge
                            DataFreshness.DELAYED -> strings.delayedBadge
                            DataFreshness.CACHED -> strings.cachedBadge
                            DataFreshness.UNAVAILABLE -> strings.unavailableBadge
                        }
                    }
                },
                isFa = isFa
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatPillCard(
                    label = if (selectedRange == TimeRange.H24) strings.high24h else strings.rangeHighLabel,
                    value = rangeHigh?.let {
                        if (isOilUsd) "${NumberFormatters.formatUsd(it, prefs.usePersianDigits)} ${strings.usdPerBarrelShortUnit}"
                        else NumberFormatters.formatToman(it, prefs.usePersianDigits)
                    } ?: "—",
                    modifier = Modifier.weight(1f)
                )
                StatPillCard(
                    label = if (selectedRange == TimeRange.H24) strings.low24h else strings.rangeLowLabel,
                    value = rangeLow?.let {
                        if (isOilUsd) "${NumberFormatters.formatUsd(it, prefs.usePersianDigits)} ${strings.usdPerBarrelShortUnit}"
                        else NumberFormatters.formatToman(it, prefs.usePersianDigits)
                    } ?: "—",
                    modifier = Modifier.weight(1f)
                )
                StatPillCard(
                    label = strings.sourceLabel,
                    value = baseSource,
                    forceLtr = false,
                    onClick = onSourceBreakdownClick,
                    modifier = Modifier
                        .weight(0.95f)
                        .testTag("detail_source_pill_trigger")
                )
            }

            if (ProviderLabels.isDerivedFx(asset.sourceLabel)) {
                // Fiat derived from the dollar and the daily global cross rate (owner exception 2026-12-06):
                // say so plainly, so it is never read as a quote from Tehran's cash market.
                val derivedFx = DerivedFxStrings.forLanguage(isFa)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = derivedFx.explanation,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_derived_fx_note")
                )
            }

            if (spread != null) {
                Spacer(modifier = Modifier.height(10.dp))
                SpreadSection(
                    spread = spread,
                    strings = strings.spread,
                    usePersianDigits = prefs.usePersianDigits,
                    hairline = marketColors.hairline,
                    lineColor = MaterialTheme.colorScheme.primary
                )
            }

            if (features.enableCoinBubbleEstimate && asset.intrinsicValueToman != null) {
                Spacer(modifier = Modifier.height(10.dp))
                val bubbleDisplay = if (asset.bubbleToman != null && asset.bubblePercent != null) {
                    val amt = NumberFormatters.formatToman(asset.bubbleToman, prefs.usePersianDigits)
                    val pct = NumberFormatters.formatPercent(asset.bubblePercent, prefs.usePersianDigits)
                    "$amt ($pct)"
                } else {
                    "—"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatPillCard(
                        label = strings.intrinsicEstimateLabel,
                        value = NumberFormatters.formatToman(asset.intrinsicValueToman, prefs.usePersianDigits),
                        modifier = Modifier.weight(1f)
                    )
                    StatPillCard(
                        label = strings.bubbleEstimateLabel,
                        value = bubbleDisplay,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onConvertClick,
                enabled = asset.priceToman > 0.0,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("detail_convert_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Calculate,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.convertThisAsset,
                    style = MaterialTheme.typography.titleSmall
                )
            }

            if (!isOilUsd && asset.priceToman > 0.0) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onSetAlertClick,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("detail_alert_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = strings.setPriceAlertButton,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun StatPillCard(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    // Numeric values are pinned to LTR so a minus sign never jumps; a localised provider label must
    // follow the ambient direction instead.
    forceLtr: Boolean = true
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(
            width = 1.dp,
            color = if (onClick != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else marketColors.hairline
        ),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(onClick = onClick)
                        .minimumInteractiveComponentSize()
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            val valueText: @Composable () -> Unit = {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("stat_pill_value_$label")
                )
            }
            if (forceLtr) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    valueText()
                }
            } else {
                valueText()
            }
        }
    }
}

@Composable
private fun ChartModeChip(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    hairline: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else hairline
        ),
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SpreadSection(
    spread: SpreadSummary,
    strings: SpreadStrings,
    usePersianDigits: Boolean,
    hairline: Color,
    lineColor: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("spread_section")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                spread.latest?.let { latest ->
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = NumberFormatters.formatPercent(latest.spreadPercent, usePersianDigits),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("spread_latest_value")
                        )
                    }
                }
            }
            if (spread.hasEnoughData && spread.minPercent != null && spread.maxPercent != null) {
                MiniSparkline(
                    points = spread.points.map { it.spreadPercent },
                    lineColor = lineColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("spread_chart")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatPillCard(
                        label = strings.lowLabel,
                        value = NumberFormatters.formatPercent(spread.minPercent, usePersianDigits),
                        modifier = Modifier.weight(1f)
                    )
                    StatPillCard(
                        label = strings.highLabel,
                        value = NumberFormatters.formatPercent(spread.maxPercent, usePersianDigits),
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text(
                    text = strings.collecting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("spread_collecting")
                )
            }
            Text(
                text = strings.hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
