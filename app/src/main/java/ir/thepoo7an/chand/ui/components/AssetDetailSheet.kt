package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.data.SpreadSummary
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.RemoteFeaturesConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.ui.components.detail.AssetDetailContent
import ir.thepoo7an.chand.ui.strings.ChandStrings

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
    onAddToPortfolioClick: (() -> Unit)? = null,
    spread: SpreadSummary? = null,
    /** The data saver held this long-range chart back (nothing cached); offer [onLoadDeferredHistory]. */
    isHistoryDeferred: Boolean = false,
    onLoadDeferredHistory: () -> Unit = onRetryHistory,
    /** Shares this asset's price as an image; `null` hides the button. */
    onShareClick: (() -> Unit)? = null,
    comparisonAssets: List<MarketAsset> = emptyList(),
    comparisonAssetId: String? = null,
    comparisonHistoryPoints: List<AssetHistoryPoint> = emptyList(),
    isComparisonLoading: Boolean = false,
    onSelectComparison: (MarketAsset?) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    ) {
        AssetDetailContent(
            asset = asset,
            isPinned = isPinned,
            historyPoints = historyPoints,
            historySourceLabel = historySourceLabel,
            historyDailyPoints = historyDailyPoints,
            historyRangeHigh = historyRangeHigh,
            historyRangeLow = historyRangeLow,
            isHistoryLoading = isHistoryLoading,
            selectedRange = selectedRange,
            prefs = prefs,
            strings = strings,
            features = features,
            onSelectRange = onSelectRange,
            onRetryHistory = onRetryHistory,
            onTogglePin = onTogglePin,
            onConvertClick = onConvertClick,
            onSourceBreakdownClick = onSourceBreakdownClick,
            onSetAlertClick = onSetAlertClick,
            onAddToPortfolioClick = onAddToPortfolioClick,
            spread = spread,
            isHistoryDeferred = isHistoryDeferred,
            onLoadDeferredHistory = onLoadDeferredHistory,
            onShareClick = onShareClick,
            comparisonAssets = comparisonAssets,
            comparisonAssetId = comparisonAssetId,
            comparisonHistoryPoints = comparisonHistoryPoints,
            isComparisonLoading = isComparisonLoading,
            onSelectComparison = onSelectComparison
        )
    }
}
