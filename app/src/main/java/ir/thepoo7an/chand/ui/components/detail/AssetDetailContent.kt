package ir.thepoo7an.chand.ui.components.detail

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
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.BarChart
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.data.SpreadSummary
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.RemoteFeaturesConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.HistoryNormalizer
import ir.thepoo7an.chand.network.HistoryNormalizer.ChartDisplayMode
import ir.thepoo7an.chand.ui.components.AssetChangePresentation
import ir.thepoo7an.chand.ui.components.ChangeBasis
import ir.thepoo7an.chand.ui.components.DeferredChartPrompt
import ir.thepoo7an.chand.ui.components.InteractiveHistoryChart
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.strings.DerivedFxStrings
import ir.thepoo7an.chand.ui.strings.MarketBehaviorStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PortfolioStrings
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend
import ir.thepoo7an.chand.ui.components.NumberDirection

@Composable
fun AssetDetailContent(
    asset: MarketAsset,
    isPinned: Boolean,
    historyPoints: List<AssetHistoryPoint>,
    historySourceLabel: String,
    historyDailyPoints: Boolean = false,
    historyRangeHigh: Double? = null,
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
    onAddToPortfolioClick: (() -> Unit)? = null,
    spread: SpreadSummary? = null,
    isHistoryDeferred: Boolean = false,
    onLoadDeferredHistory: () -> Unit = onRetryHistory,
    onShareClick: (() -> Unit)? = null,
    onCloseClick: (() -> Unit)? = null,
    comparisonAssets: List<MarketAsset> = emptyList(),
    comparisonAssetId: String? = null,
    comparisonHistoryPoints: List<AssetHistoryPoint> = emptyList(),
    isComparisonLoading: Boolean = false,
    onSelectComparison: (MarketAsset?) -> Unit = {},
    modifier: Modifier = Modifier
) {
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

    val change = remember(
        preparedSeries,
        selectedRange,
        scrubbedIndex,
        asset.change24hToman,
        asset.change24hUsd,
        asset.change24hPercent,
        asset.isChange24hAvailable,
        isOilUsd
    ) {
        AssetChangePresentation.forDetailSheet(
            asset = asset,
            selectedRange = selectedRange,
            hasSufficientHistory = preparedSeries.hasSufficientHistory,
            isScrubbing = scrubbedIndex != null,
            chartOpenPrice = preparedSeries.openPrice,
            chartTargetPrice = activePoint?.priceToman ?: preparedSeries.closePrice
        )
    }
    val deltaPrimaryValue = change.amount
    val deltaPctValue = change.percent
    val hasChangeBool = change.isAvailable
    val isPeriodDelta = change.isPeriodChange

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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
    ) {
        AssetDetailHeader(
            asset = asset,
            isFa = isFa,
            isPinned = isPinned,
            strings = strings,
            onTogglePin = onTogglePin,
            onShareClick = onShareClick,
            onCloseClick = onCloseClick
        )

        Spacer(modifier = Modifier.height(6.dp))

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
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val isUnavailablePrice = activePoint == null &&
                        (asset.freshness == DataFreshness.UNAVAILABLE || displayPrimaryPrice <= 0.0)
                    val formattedPrimaryPrice = when {
                        isUnavailablePrice -> "—"
                        isOilUsd -> NumberFormatters.formatUsd(displayPrimaryPrice, prefs.usePersianDigits)
                        else -> NumberFormatters.formatToman(displayPrimaryPrice, prefs.usePersianDigits)
                    }
                    val heroFontSize = when {
                        formattedPrimaryPrice.length <= 10 -> MaterialTheme.typography.displaySmall.fontSize
                        formattedPrimaryPrice.length <= 14 -> 28.sp
                        else -> 22.sp
                    }
                    Box(modifier = Modifier.weight(1f, fill = false)) {
                        NumberDirection(usePersianDigits = prefs.usePersianDigits) {
                            Text(
                                text = formattedPrimaryPrice,
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = heroFontSize,
                                    lineHeight = heroFontSize * 1.15f
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!isUnavailablePrice) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isOilUsd) strings.usdPerBarrelUnit else strings.tomanUnit,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                        val context = LocalContext.current
                        val haptic = LocalHapticFeedback.current
                        val uStrings = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa)
                        var copied by remember(displayPrimaryPrice) { mutableStateOf(false) }
                        LaunchedEffect(copied) {
                            if (copied) {
                                delay(1_500L)
                                copied = false
                            }
                        }
                        IconButton(
                            onClick = {
                                val textToCopy = if (isOilUsd) {
                                    NumberFormatters.formatUsd(displayPrimaryPrice, false)
                                } else {
                                    NumberFormatters.formatToman(displayPrimaryPrice, false)
                                }
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(asset.symbol, textToCopy))
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                copied = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("detail_copy_price_button")
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = if (copied) uStrings.priceCopiedMessage else uStrings.copyPriceAction,
                                tint = if (copied) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                val subtitleText = when {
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
                    val rangeLabelText = when {
                        change.basis == ChangeBasis.CHART_POINT -> strings.chartPointChangeLabel
                        isPeriodDelta ->
                            "${strings.periodChangeLabel} (${if (isFa) selectedRange.labelFa else selectedRange.labelEn})"
                        else -> strings.change24hLabel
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
                        } else {
                            AssetChangePresentation.badgeText(asset, change, prefs.usePersianDigits)
                                ?: strings.change24hUnavailable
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

        AssetDetailChartCard(
            preparedSeries = preparedSeries,
            selectedRange = selectedRange,
            chartMode = chartMode,
            scrubbedIndex = scrubbedIndex,
            historyDailyPoints = historyDailyPoints,
            isHistoryLoading = isHistoryLoading,
            isHistoryDeferred = isHistoryDeferred,
            isOilUsd = isOilUsd,
            trendColor = trendColor,
            isFa = isFa,
            prefs = prefs,
            strings = strings,
            features = features,
            onChartModeChange = { chartMode = it },
            onScrubIndexChange = { scrubbedIndex = it },
            onRetryHistory = onRetryHistory,
            onLoadDeferredHistory = onLoadDeferredHistory
        )

        if (features.enableHistoricalCharts && !isOilUsd && comparisonAssets.isNotEmpty() && !isHistoryDeferred) {
            Spacer(modifier = Modifier.height(8.dp))
            ChartComparisonCard(
                primaryAsset = asset,
                primaryPoints = preparedSeries.points,
                comparisonAssetId = comparisonAssetId,
                comparisonPoints = comparisonHistoryPoints,
                isComparisonLoading = isComparisonLoading,
                candidateAssets = comparisonAssets,
                isFa = isFa,
                usePersianDigits = prefs.usePersianDigits,
                onSelectComparison = onSelectComparison
            )
        }

        val showDayOneHint = features.enableHistoricalCharts &&
            selectedRange == TimeRange.H24 &&
            !preparedSeries.hasSufficientHistory &&
            !isHistoryLoading &&
            !isHistoryDeferred &&
            !isOilUsd &&
            (asset.category == AssetCategory.GOLD ||
                asset.id.startsWith("COIN_") ||
                (asset.category == AssetCategory.FIAT && asset.id != "USD"))
        if (showDayOneHint) {
            Spacer(modifier = Modifier.height(8.dp))
            DayOneChartNotice(strings = MarketBehaviorStrings.forLanguage(isFa))
        }

        Spacer(modifier = Modifier.height(8.dp))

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

        val baseSource = ProviderLabels.short(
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
            if (onAddToPortfolioClick != null) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onAddToPortfolioClick,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("detail_portfolio_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AccountBalanceWallet,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = PortfolioStrings.forLanguage(isFa).addToPortfolioAction,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
    }
}
