package ir.thepoo7an.chand.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import ir.thepoo7an.chand.MainActivity
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.strings.WidgetStrings
import ir.thepoo7an.chand.ui.strings.widgetStringsFor
import androidx.glance.appwidget.action.actionStartActivity as actionStartActivityIntent

/** What every redesigned layout needs besides its assets, resolved once per composition. */
internal class WidgetFrame(
    val prefs: AppPreferences,
    val palette: WidgetPalette,
    val strings: WidgetStrings,
    val refreshing: Boolean,
    val snapshotFreshness: DataFreshness,
    val updatedAtMillis: Long,
    val nowMillis: Long
) {
    fun row(asset: MarketAsset): WidgetRowModel = WidgetRowPresenter.build(
        asset = asset,
        prefs = prefs,
        snapshotFreshness = snapshotFreshness,
        updatedAtMillis = updatedAtMillis,
        nowMillis = nowMillis
    )

    fun freshness(assets: List<MarketAsset>): WidgetFreshnessModel = WidgetFreshnessPresenter.build(
        displayedAssets = assets,
        snapshotFreshness = snapshotFreshness,
        updatedAtMillis = updatedAtMillis,
        language = prefs.language,
        usePersianDigits = prefs.usePersianDigits,
        nowMillis = nowMillis
    )
}

@Composable
internal fun rememberWidgetFrame(state: ChandWidgetState): WidgetFrame {
    val now = System.currentTimeMillis()
    return WidgetFrame(
        prefs = state.prefs,
        palette = widgetPalette(state.prefs),
        strings = widgetStringsFor(state.prefs.language),
        refreshing = WidgetRefreshState.isVisible(state.refreshStartedAtMillis, now),
        snapshotFreshness = state.snapshot?.freshness ?: DataFreshness.UNAVAILABLE,
        updatedAtMillis = state.snapshot?.updatedAtMillis ?: 0L,
        nowMillis = now
    )
}

@Composable
private fun openAssetAction(assetId: String): Action =
    actionStartActivityIntent(WidgetDeepLink.intentFor(LocalContext.current, assetId))

private fun priceColor(row: WidgetRowModel, palette: WidgetPalette) =
    if (row.isStale || row.isUnavailable) palette.sub else palette.title

// ---------------------------------------------------------------------------------------------------
// Watchlist (4x2 list and 2x2 crypto): responsive hero / list / rich.
// ---------------------------------------------------------------------------------------------------

@Composable
internal fun WatchlistWidgetContent(
    state: ChandWidgetState,
    appWidgetId: Int? = null,
    select: (List<MarketAsset>, AppPreferences, Int, List<String>?) -> List<MarketAsset>
) {
    val frame = rememberWidgetFrame(state)
    val spec = WidgetLayoutSpec.listSpecFor(LocalSize.current)
    val customIds = appWidgetId?.let { state.prefs.widgetInstanceAssets[it] }
    val assets = select(state.snapshot?.assets.orEmpty(), state.prefs, spec.maxRows, customIds)
    Box(
        modifier = widgetRootModifier(frame.prefs, frame.palette)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        when {
            assets.isEmpty() -> WidgetEmptyState(frame)
            spec.tier == WidgetListTier.HERO -> HeroStrip(assets.first(), frame)
            else -> WatchlistBody(assets, spec, frame)
        }
    }
}

@Composable
private fun WatchlistBody(assets: List<MarketAsset>, spec: WidgetListSpec, frame: WidgetFrame) {
    val freshness = frame.freshness(assets)
    val rows = assets.map { frame.row(it) }
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(WidgetLayoutSpec.HEADER_HEIGHT_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (spec.showBadge) {
                Text(
                    text = frame.strings.appName,
                    style = TextStyle(color = frame.palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
            }
            Box(modifier = GlanceModifier.defaultWeight()) {
                FreshnessLine(freshness, frame.palette, 9.sp)
            }
            RefreshButton(frame.refreshing, frame.palette, frame.strings, touchSize = 22.dp)
        }
        rows.forEachIndexed { index, row ->
            if (spec.tier == WidgetListTier.RICH) RichRow(row, spec, frame) else CompactRow(row, spec, frame)
            if (index < rows.lastIndex) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(frame.palette.divider)
                ) {}
            }
        }
    }
}

@Composable
private fun ColumnScope.CompactRow(row: WidgetRowModel, spec: WidgetListSpec, frame: WidgetFrame) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .defaultWeight()
            .clickable(openAssetAction(row.assetId))
            .semantics { contentDescription = row.contentDescription },
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (spec.showBadge) {
            AssetBadge(row.badge, frame.palette, size = 18.dp, glyphSize = 10.sp)
            Spacer(modifier = GlanceModifier.width(6.dp))
        }
        Text(
            text = row.label,
            style = TextStyle(color = frame.palette.title, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.defaultWeight())
        ChangeChip(row, frame.palette, 9.sp)
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = row.priceText,
            style = TextStyle(color = priceColor(row, frame.palette), fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}

@Composable
private fun ColumnScope.RichRow(row: WidgetRowModel, spec: WidgetListSpec, frame: WidgetFrame) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .defaultWeight()
            .clickable(openAssetAction(row.assetId))
            .semantics { contentDescription = row.contentDescription },
        verticalAlignment = Alignment.CenterVertically
    ) {
        AssetBadge(row.badge, frame.palette, size = 24.dp, glyphSize = 12.sp)
        Spacer(modifier = GlanceModifier.width(8.dp))
        Column {
            Text(
                text = row.label,
                style = TextStyle(color = frame.palette.title, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
            Text(
                text = row.symbol,
                style = TextStyle(color = frame.palette.sub, fontSize = 9.sp),
                maxLines = 1
            )
        }
        Spacer(modifier = GlanceModifier.defaultWeight())
        if (spec.showSparkline) {
            Sparkline(row, width = 44.dp, height = 16.dp)
            Spacer(modifier = GlanceModifier.width(8.dp))
        }
        Column(horizontalAlignment = Alignment.End) {
            PriceWithUnit(row, frame, priceSize = 14.sp, unitSize = 8.sp)
            ChangeChip(row, frame.palette, 9.sp)
        }
    }
}

@Composable
private fun PriceWithUnit(row: WidgetRowModel, frame: WidgetFrame, priceSize: TextUnit, unitSize: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = row.priceText,
            style = TextStyle(color = priceColor(row, frame.palette), fontSize = priceSize, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        if (row.unitText.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.width(3.dp))
            Text(
                text = row.unitText,
                style = TextStyle(color = frame.palette.sub, fontSize = unitSize),
                maxLines = 1
            )
        }
    }
}

/** One asset across a short strip: name and freshness on one side, price over its change chip on the other. */
@Composable
private fun HeroStrip(asset: MarketAsset, frame: WidgetFrame) {
    val row = frame.row(asset)
    val freshness = frame.freshness(listOf(asset))
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(openAssetAction(row.assetId))
            .semantics { contentDescription = row.contentDescription },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = row.label,
                style = TextStyle(color = frame.palette.title, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            FreshnessLine(freshness, frame.palette, 9.sp)
        }
        Spacer(modifier = GlanceModifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            PriceWithUnit(row, frame, priceSize = 17.sp, unitSize = 8.sp)
            ChangeChip(row, frame.palette, 9.sp)
        }
    }
}

@Composable
internal fun WidgetEmptyState(frame: WidgetFrame) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionRunCallback<RefreshAllWidgetsAction>()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = frame.strings.appName,
            style = TextStyle(color = frame.palette.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.height(3.dp))
        if (frame.refreshing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = GlanceModifier.size(12.dp), color = frame.palette.accent)
                Spacer(modifier = GlanceModifier.width(4.dp))
                Text(
                    text = frame.strings.refreshing,
                    style = TextStyle(color = frame.palette.sub, fontSize = 10.sp),
                    maxLines = 1
                )
            }
        } else {
            Text(
                text = frame.strings.tapToLoad,
                style = TextStyle(color = frame.palette.sub, fontSize = 10.sp),
                maxLines = 1
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------
// Hero (1x1 / 2x2 single asset), SizeMode.Exact.
// ---------------------------------------------------------------------------------------------------

@Composable
internal fun HeroWidgetContent(
    state: ChandWidgetState,
    appWidgetId: Int? = null
) {
    val frame = rememberWidgetFrame(state)
    val context = LocalContext.current
    val cellSize = LocalSize.current
    val customIds = appWidgetId?.let { state.prefs.widgetInstanceAssets[it] }
    val asset = WidgetAssetSelection.hero(state.snapshot?.assets.orEmpty(), state.prefs, customIds)
    val scale = WidgetHeroMetrics.forSize(cellSize)
    val rootAction = if (asset != null) openAssetAction(asset.id) else actionStartActivity<MainActivity>()

    Box(
        modifier = widgetRootModifier(frame.prefs, frame.palette)
            .clickable(rootAction)
            .padding(scale.padding)
    ) {
        if (asset == null) {
            WidgetEmptyState(frame)
        } else {
            val hero = WidgetHeroPresentation.build(
                asset = asset,
                prefs = frame.prefs,
                snapshotFreshness = frame.snapshotFreshness,
                updatedAtMillis = frame.updatedAtMillis,
                nowMillis = frame.nowMillis
            )
            val row = frame.row(asset)
            val freshness = frame.freshness(listOf(asset))
            val priceSize = WidgetHeroMetrics.resolvePriceSize(
                scale = scale,
                priceText = hero.priceText,
                cellSize = cellSize,
                fontScale = context.resources.configuration.fontScale.coerceAtLeast(1.0f)
            )
            if (scale == WidgetHeroMetrics.COMPACT) {
                CompactHero(hero, row, freshness, scale, priceSize, frame)
            } else {
                RegularHero(row, freshness, scale, priceSize, cellSize.height, cellSize.width, frame)
            }
        }
    }
}

/**
 * 1x1: the symbol, one status token (the change with its arrow, or the relative age, or the stale
 * marker) and the price alone on its own line, so nothing clips at fontScale 1.3.
 */
@Composable
private fun CompactHero(
    hero: WidgetHeroModel,
    row: WidgetRowModel,
    freshness: WidgetFreshnessModel,
    scale: WidgetHeroMetrics.HeroScale,
    priceSize: TextUnit,
    frame: WidgetFrame
) {
    val change = row.changeText
    val status = when {
        change != null -> change
        freshness.level == WidgetFreshnessLevel.OFFLINE -> "${freshness.glyph} —"
        freshness.isStale -> "${freshness.glyph} ${frame.strings.staleMarker}"
        else -> freshness.ageText.ifBlank { freshness.text }
    }
    val statusColor = when {
        change != null -> WidgetColors.trendColor(row.trend)
        freshness.level == WidgetFreshnessLevel.LIVE -> frame.palette.sub
        else -> WidgetColors.levelColor(freshness.level)
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .semantics { contentDescription = row.contentDescription }
    ) {
        Text(
            text = hero.assetLabel,
            style = TextStyle(color = frame.palette.title, fontSize = scale.nameSize, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        Text(
            text = status,
            style = TextStyle(color = statusColor, fontSize = scale.statusSize, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.defaultWeight())
        Text(
            text = hero.priceText,
            style = TextStyle(color = priceColor(row, frame.palette), fontSize = priceSize, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}

/**
 * 2x2 and larger: badge, Persian name and freshness (or the change chip on a short cell) with the
 * refresh button; then, on a tall cell, a sparkline; then the big price with its unit and chip.
 */
@Composable
private fun RegularHero(
    row: WidgetRowModel,
    freshness: WidgetFreshnessModel,
    scale: WidgetHeroMetrics.HeroScale,
    priceSize: TextUnit,
    cellHeight: Dp,
    cellWidth: Dp,
    frame: WidgetFrame
) {
    val tall = cellHeight >= 140.dp
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .semantics { contentDescription = row.contentDescription }
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (scale.showBadge) {
                AssetBadge(row.badge, frame.palette, scale.badgeSize, scale.badgeGlyphSize)
                Spacer(modifier = GlanceModifier.width(scale.badgeTextGap))
            }
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = row.label,
                    style = TextStyle(
                        color = frame.palette.title,
                        fontSize = (scale.nameSize.value + 2f).sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                if (tall || row.changeText == null) {
                    FreshnessLine(freshness, frame.palette, scale.statusSize)
                } else {
                    ChangeChip(row, frame.palette, scale.deltaSize)
                }
            }
            RefreshButton(frame.refreshing, frame.palette, frame.strings, touchSize = 26.dp)
        }
        Spacer(modifier = GlanceModifier.defaultWeight())
        if (tall && cellWidth >= 150.dp && !row.isStale && row.sparkline.isNotEmpty()) {
            Sparkline(row, width = cellWidth - scale.padding * 2, height = 22.dp)
            Spacer(modifier = GlanceModifier.height(4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.priceText,
                style = TextStyle(color = priceColor(row, frame.palette), fontSize = priceSize, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            if (tall && row.unitText.isNotEmpty()) {
                Spacer(modifier = GlanceModifier.width(4.dp))
                Text(
                    text = row.unitText,
                    style = TextStyle(color = frame.palette.sub, fontSize = 9.sp),
                    maxLines = 1
                )
            }
        }
        if (tall) {
            Spacer(modifier = GlanceModifier.height(3.dp))
            ChangeChip(row, frame.palette, scale.deltaSize)
        }
    }
}

// ---------------------------------------------------------------------------------------------------
// 2x1 ticker, SizeMode.Exact: one, two or three tiles by width; the list layout once it is tall.
// ---------------------------------------------------------------------------------------------------

@Composable
internal fun TickerWidgetContent(
    state: ChandWidgetState,
    appWidgetId: Int? = null
) {
    val size = LocalSize.current
    if (WidgetLayoutSpec.tickerUsesList(size)) {
        WatchlistWidgetContent(state, appWidgetId) { assets, prefs, max, custom ->
            WidgetAssetSelection.ticker(assets, prefs, max, custom)
        }
        return
    }
    val frame = rememberWidgetFrame(state)
    val count = WidgetLayoutSpec.tickerTileCount(size)
    val customIds = appWidgetId?.let { state.prefs.widgetInstanceAssets[it] }
    val assets = WidgetAssetSelection.ticker(state.snapshot?.assets.orEmpty(), state.prefs, count, customIds)
    Box(
        modifier = widgetRootModifier(frame.prefs, frame.palette)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        when {
            assets.isEmpty() -> WidgetEmptyState(frame)
            assets.size == 1 -> HeroStrip(assets.first(), frame)
            else -> Row(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                assets.forEachIndexed { index, asset ->
                    TickerTile(frame.row(asset), frame)
                    if (index < assets.lastIndex) {
                        Box(
                            modifier = GlanceModifier
                                .width(1.dp)
                                .height(24.dp)
                                .background(frame.palette.divider)
                        ) {}
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.TickerTile(row: WidgetRowModel, frame: WidgetFrame) {
    Column(
        modifier = GlanceModifier
            .defaultWeight()
            .fillMaxHeight()
            .clickable(openAssetAction(row.assetId))
            .semantics { contentDescription = row.contentDescription },
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (row.isStale && !row.isUnavailable) "${WidgetFreshnessModel.GLYPH_STALE} ${row.label}" else row.label,
                style = TextStyle(
                    color = if (row.isStale) WidgetColors.warn else frame.palette.sub,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
            val change = row.changeText
            if (change != null) {
                Spacer(modifier = GlanceModifier.width(3.dp))
                Text(
                    text = change,
                    style = TextStyle(color = WidgetColors.trendColor(row.trend), fontSize = 8.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
        }
        Text(
            text = row.priceText,
            style = TextStyle(color = priceColor(row, frame.palette), fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}
