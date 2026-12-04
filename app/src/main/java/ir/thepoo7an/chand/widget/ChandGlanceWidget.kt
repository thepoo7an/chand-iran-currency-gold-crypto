package ir.thepoo7an.chand.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.core.DataStore
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import ir.thepoo7an.chand.MainActivity
import ir.thepoo7an.chand.R
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.FreshnessAgeTier
import ir.thepoo7an.chand.network.FreshnessTimeFormatter
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.stringsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.floor

/**
 * Type scale and paddings of the single-asset hero widget.
 *
 * A 1x1 launcher cell is ~70dp while the default placement is 110dp, so the hero picks a scale from
 * the size the launcher actually gave it instead of guessing. `WidgetHeroFitTest` measures every string
 * against these numbers at fontScale 1.0 and 1.3, which is what "no clipping" means here.
 */
internal object WidgetHeroMetrics {

    data class HeroScale(
        val cellSize: Dp,
        val padding: Dp,
        /** A 1x1 cell spends its width on the price and the symbol; the decorative badge would eat it. */
        val showBadge: Boolean,
        val badgeSize: Dp,
        val badgeGlyphSize: TextUnit,
        val badgeTextGap: Dp,
        val nameSize: TextUnit,
        val statusSize: TextUnit,
        val priceSize: TextUnit,
        val deltaSize: TextUnit,
        val priceDeltaGap: Dp
    )

    private const val ESTIMATED_CHAR_EM = 0.55f
    private const val LINE_HEIGHT_FACTOR = 1.25f

    /** A 1x1 cell: two rows, symbol-only, no badge, nothing repeated. */
    val COMPACT = HeroScale(
        cellSize = 70.dp,
        padding = 6.dp,
        showBadge = false,
        badgeSize = 18.dp,
        badgeGlyphSize = 9.sp,
        badgeTextGap = 4.dp,
        nameSize = 8.sp,
        statusSize = 7.sp,
        priceSize = 15.sp,
        deltaSize = 8.sp,
        priceDeltaGap = 3.dp
    )

    /** The 2x2 default placement: same two rows, comfortable sizes, badge included. */
    val REGULAR = HeroScale(
        cellSize = 110.dp,
        padding = 12.dp,
        showBadge = true,
        badgeSize = 26.dp,
        badgeGlyphSize = 13.sp,
        badgeTextGap = 5.dp,
        nameSize = 10.sp,
        statusSize = 8.sp,
        priceSize = 22.sp,
        deltaSize = 10.sp,
        priceDeltaGap = 4.dp
    )

    /** Below ~80dp the launcher has given us a single cell, so the compact scale is the safe one. */
    fun forSize(size: DpSize): HeroScale =
        if (size.width <= 80.dp || size.height <= 80.dp) COMPACT else REGULAR

    /**
     * Resolves the hero price font size for the actual launcher [cellSize], active [fontScale], and
     * [priceText] length. Starts from the bold pre-compaction hero scale and auto-shrinks gently in
     * 0.5sp steps only when horizontal or vertical bounds require it so `maxLines = 1` never clips
     * at `fontScale` up to 1.3.
     */
    fun resolvePriceSize(
        scale: HeroScale,
        priceText: String,
        cellSize: DpSize = DpSize(scale.cellSize, scale.cellSize),
        fontScale: Float = 1.0f
    ): TextUnit {
        val safeFontScale = fontScale.coerceAtLeast(1.0f)
        val cellWidth = if (cellSize.width.value.isFinite() && cellSize.width > 0.dp) {
            cellSize.width.value
        } else {
            scale.cellSize.value
        }
        val cellHeight = if (cellSize.height.value.isFinite() && cellSize.height > 0.dp) {
            cellSize.height.value
        } else {
            scale.cellSize.value
        }

        val availableWidth = (cellWidth - 2f * scale.padding.value).coerceAtLeast(24f)
        val rowOneHeight = (scale.nameSize.value + scale.statusSize.value) * safeFontScale * LINE_HEIGHT_FACTOR
        val availableHeight = (cellHeight - 2f * scale.padding.value - rowOneHeight - scale.priceDeltaGap.value)
            .coerceAtLeast(12f)

        val charCount = priceText.length.coerceAtLeast(1)
        val maxHorizontalSp = availableWidth / (charCount * ESTIMATED_CHAR_EM * safeFontScale)
        val maxVerticalSp = availableHeight / (safeFontScale * LINE_HEIGHT_FACTOR)
        val ceilingSp = minOf(maxHorizontalSp, maxVerticalSp)

        val preferredSp = if (scale == REGULAR && cellWidth >= 140f && cellHeight >= 140f) {
            24f
        } else {
            scale.priceSize.value
        }

        val steppedSp = floor(minOf(preferredSp, ceilingSp) * 2f) / 2f
        return steppedSp.coerceAtLeast(6f).sp
    }
}

internal object WidgetStatusHelper {
    fun resolveFreshness(
        displayedAssets: List<MarketAsset>,
        snapshotFreshness: DataFreshness,
        updatedAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): DataFreshness {
        if (updatedAtMillis <= 0L) return DataFreshness.UNAVAILABLE
        val validAssets = displayedAssets.filter {
            it.hasUsablePrimaryPrice && it.freshness != DataFreshness.UNAVAILABLE
        }
        if (validAssets.isEmpty()) return DataFreshness.UNAVAILABLE

        val recorded = DataFreshness.stalest(
            snapshotFreshness,
            DataFreshness.stalest(*validAssets.map { it.freshness }.toTypedArray())
        )
        if (recorded == DataFreshness.UNAVAILABLE) return DataFreshness.UNAVAILABLE
        if (recorded == DataFreshness.CACHED) return DataFreshness.CACHED

        val maxLiveAgeMs = if (validAssets.any { it.category == AssetCategory.CRYPTO }) {
            MarketValidationConfig.CRYPTO_LIVE_MAX_AGE_MILLIS
        } else {
            MarketValidationConfig.FIAT_GOLD_LIVE_MAX_AGE_MILLIS
        }
        val snapshotAgeMs = (nowMillis - updatedAtMillis).coerceAtLeast(0L)
        return if (snapshotAgeMs > maxLiveAgeMs) {
            DataFreshness.CACHED
        } else {
            recorded
        }
    }

    fun formatStatusLabel(
        freshness: DataFreshness,
        updatedAtMillis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val strings = stringsFor(language)
        val badge = when (freshness) {
            DataFreshness.LIVE -> strings.liveBadge
            DataFreshness.DELAYED -> strings.delayedBadge
            DataFreshness.CACHED -> strings.cachedBadge
            DataFreshness.UNAVAILABLE -> strings.unavailableBadge
        }
        val timeTag = NumberFormatters.formatTime(updatedAtMillis, usePersianDigits)
        if (freshness == DataFreshness.UNAVAILABLE || timeTag.isBlank()) {
            return badge
        }
        return "$badge • $timeTag"
    }

    fun formatHeroSubLine(
        symbol: String,
        freshness: DataFreshness,
        updatedAtMillis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val status = formatStatusLabel(freshness, updatedAtMillis, language, usePersianDigits)
        return "$symbol • $status"
    }

    fun formatLockScreenStatusPill(
        freshness: DataFreshness,
        updatedAtMillis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String = formatStatusLabel(freshness, updatedAtMillis, language, usePersianDigits)

    fun resolveFreshnessAgeTier(
        displayedAssets: List<MarketAsset>,
        updatedAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): FreshnessAgeTier {
        val assetFetch = displayedAssets
            .mapNotNull { FreshnessTimeFormatter.lastSuccessfulFetchMillis(it).takeIf { ts -> ts > 0L } }
            .minOrNull()
        val effectiveFetch = assetFetch ?: updatedAtMillis.takeIf { it > 0L } ?: 0L
        val unavailable = displayedAssets.isEmpty() ||
            displayedAssets.all { it.freshness == DataFreshness.UNAVAILABLE || !it.hasUsablePrimaryPrice }
        return FreshnessTimeFormatter.resolveAgeTier(
            lastFetchMillis = effectiveFetch,
            nowMillis = nowMillis,
            isUnavailable = unavailable
        )
    }

    fun formatCompactAgeSuffix(
        displayedAssets: List<MarketAsset>,
        updatedAtMillis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val assetFetch = displayedAssets
            .mapNotNull { FreshnessTimeFormatter.lastSuccessfulFetchMillis(it).takeIf { ts -> ts > 0L } }
            .minOrNull()
        val effectiveFetch = assetFetch ?: updatedAtMillis.takeIf { it > 0L } ?: 0L
        val unavailable = displayedAssets.isEmpty() ||
            displayedAssets.all { it.freshness == DataFreshness.UNAVAILABLE || !it.hasUsablePrimaryPrice }
        return FreshnessTimeFormatter.formatCompactDuration(
            lastFetchMillis = effectiveFetch,
            nowMillis = nowMillis,
            language = language,
            usePersianDigits = usePersianDigits,
            isUnavailable = unavailable
        )
    }

    fun formatWidgetStatusWithAge(
        freshness: DataFreshness,
        displayedAssets: List<MarketAsset>,
        updatedAtMillis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val base = formatStatusLabel(freshness, updatedAtMillis, language, usePersianDigits)
        if (freshness == DataFreshness.UNAVAILABLE || updatedAtMillis <= 0L) return base
        val age = formatCompactAgeSuffix(displayedAssets, updatedAtMillis, language, usePersianDigits, nowMillis)
        return if (age.isNotBlank()) "$base · $age" else base
    }
}

data class ChandWidgetState(
    val prefs: AppPreferences = AppPreferences(),
    val snapshot: CachedMarketSnapshot? = null,
    /** When a refresh the user started from a widget began; 0 when none is running (see [WidgetRefreshState]). */
    val refreshStartedAtMillis: Long = 0L
)

/**
 * Glance state definition backed by [PreferencesRepository] (`chand_prefs`).
 * Using Glance's native state pipeline avoids launching infinite Flow collectors inside
 * `provideContent` (which would block `GlanceRemoteViews.compose()`), while guaranteeing that
 * calling `widget.update(context, glanceId)` refreshes active `SessionWorker` sessions immediately.
 */
object ChandWidgetStateDefinition : GlanceStateDefinition<ChandWidgetState> {
    override fun getLocation(context: Context, fileKey: String): File =
        File(context.applicationContext.filesDir, "datastore/chand_widget_state_$fileKey.meta")

    override suspend fun getDataStore(
        context: Context,
        fileKey: String
    ): DataStore<ChandWidgetState> {
        val appContext = context.applicationContext
        val prefsRepo = PreferencesRepository(appContext)
        return object : DataStore<ChandWidgetState> {
            override val data: Flow<ChandWidgetState> = combine(
                prefsRepo.preferencesFlow,
                prefsRepo.cachedSnapshotFlow,
                WidgetRefreshState.startedAtMillis
            ) { prefs, snapshot, refreshStartedAt ->
                ChandWidgetState(prefs = prefs, snapshot = snapshot, refreshStartedAtMillis = refreshStartedAt)
            }

            override suspend fun updateData(
                transform: suspend (t: ChandWidgetState) -> ChandWidgetState
            ): ChandWidgetState {
                val current = ChandWidgetState(
                    prefs = prefsRepo.getPreferences(),
                    snapshot = prefsRepo.loadCachedSnapshot(),
                    refreshStartedAtMillis = WidgetRefreshState.startedAtMillis.value
                )
                return transform(current)
            }
        }
    }
}

/**
 * Shared base widget that:
 * 1) Uses [ChandWidgetStateDefinition] so active Glance `SessionWorker` sessions update cleanly
 *    on `widget.update(...)` without blocking one-shot `GlanceRemoteViews` compositions,
 * 2) Safely preloads initial state with fallback defaults,
 * 3) Publishes a clickable branded fallback RemoteViews layout if composition ever throws.
 */
abstract class BaseChandGlanceWidget : GlanceAppWidget(
    errorUiLayout = R.layout.widget_fallback_layout
) {
    override val stateDefinition: GlanceStateDefinition<ChandWidgetState> = ChandWidgetStateDefinition

    final override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appContext = context.applicationContext
        val prefsRepo = PreferencesRepository(appContext)
        val fallbackState = ChandWidgetState(
            prefs = runCatching { prefsRepo.getPreferences() }.getOrDefault(AppPreferences()),
            snapshot = runCatching { prefsRepo.loadCachedSnapshot() }.getOrNull(),
            refreshStartedAtMillis = WidgetRefreshState.startedAtMillis.value
        )

        provideContent {
            val state = currentState<ChandWidgetState?>() ?: fallbackState
            Content(state)
        }
    }

    @Composable
    protected abstract fun Content(state: ChandWidgetState)

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        runCatching {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val fallback = RemoteViews(context.packageName, R.layout.widget_fallback_layout).apply {
                setOnClickPendingIntent(R.id.widget_fallback_root, pendingIntent)
            }
            AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
        }
    }
}

/**
 * Hero widget (1x1 / 2x2): one asset, chosen in Settings (US dollar by default).
 * `SizeMode.Exact` because the 1x1 type scale is chosen from the real cell size.
 */
class ChandSingleAssetWidget : BaseChandGlanceWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    @Composable
    override fun Content(state: ChandWidgetState) {
        HeroWidgetContent(state)
    }
}

/**
 * Watchlist widget (4x2, resizable): a hero price on a 2x1 strip, a compact list at 3x2, and rich rows
 * (badge, name + symbol, sparkline, price over its change chip) from 4x3. Shows the pinned assets, or
 * dollar / Tether / 18K gold / Emami coin until the watchlist is customised.
 */
class ChandWideListWidget : BaseChandGlanceWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(WidgetLayoutSpec.RESPONSIVE_SIZES)

    @Composable
    override fun Content(state: ChandWidgetState) {
        WatchlistWidgetContent(state) { assets, prefs, max -> WidgetAssetSelection.watchlist(assets, prefs, max) }
    }
}

/** Crypto widget (2x2, resizable): BTC / ETH / USDT / TON / SOL in the same responsive layouts. */
class ChandCompactCryptoWidget : BaseChandGlanceWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(WidgetLayoutSpec.RESPONSIVE_SIZES)

    @Composable
    override fun Content(state: ChandWidgetState) {
        WatchlistWidgetContent(state) { assets, _, max -> WidgetAssetSelection.crypto(assets, max) }
    }
}

/** 2x1 ticker: one, two or three price tiles by width (hero asset, Tether, 18K gold); a list once tall. */
class ChandCompact2x1Widget : BaseChandGlanceWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    @Composable
    override fun Content(state: ChandWidgetState) {
        TickerWidgetContent(state)
    }
}

/**
 * The widgets' refresh button. Marks the refresh as running (the widgets draw a spinner), runs the same
 * sync the periodic worker runs, then always clears the marker and repaints - even when the sync fails
 * or is cancelled - so the spinner cannot outlive the refresh.
 */
class RefreshAllWidgetsAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val appContext = context.applicationContext
        WidgetRefreshState.markStarted()
        try {
            WidgetSyncCoordinator.registerConnectivityMonitor(appContext)
            runCatching { WidgetSyncCoordinator.updateAllWidgets(appContext) }
            WidgetSyncCoordinator.syncWidgetsNow(appContext, force = true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // The finally block repaints with whatever the cache holds.
        } finally {
            WidgetRefreshState.markFinished()
            withContext(NonCancellable) {
                runCatching { WidgetSyncCoordinator.updateAllWidgets(appContext) }
            }
        }
    }
}

private object LockWidgetColors {
    val pureWhite = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFFFFFFFF))
    val softWhite = ColorProvider(day = Color(0xD9FFFFFF), night = Color(0xD9FFFFFF))
    val mutedWhite = ColorProvider(day = Color(0x99FFFFFF), night = Color(0x99FFFFFF))
    val pureBlack = ColorProvider(day = Color(0xFF000000), night = Color(0xFF000000))
}

/**
 * Widget 5 (Lock Screen / Transparent): Background-free monochrome pill aesthetic inspired by
 * Nothing OS lock-screen typography (high-contrast white text, solid white pills, outlined capsules).
 */
class ChandLockScreenWidget : BaseChandGlanceWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    @Composable
    override fun Content(state: ChandWidgetState) {
        val prefs = state.prefs
        val snapshot = state.snapshot
        val allAssets = snapshot?.assets.orEmpty()
        val hero = allAssets.firstOrNull { it.id == "USD" }
            ?: allAssets.firstOrNull { it.id in prefs.pinnedIds }
            ?: allAssets.firstOrNull()

        val secondaryTargets = listOf("EUR", "GOLD_18K", "GBP", "AED", "BTC")
        val secondary = secondaryTargets
            .filter { it != hero?.id }
            .mapNotNull { targetId -> allAssets.firstOrNull { it.id == targetId } }
            .take(2)

        LockScreenWidgetContent(
            hero = hero,
            secondary = secondary,
            snapshotFreshness = snapshot?.freshness ?: DataFreshness.UNAVAILABLE,
            updatedAtMillis = snapshot?.updatedAtMillis ?: 0L,
            prefs = prefs
        )
    }
}

@Composable
private fun LockScreenWidgetContent(
    hero: MarketAsset?,
    secondary: List<MarketAsset>,
    snapshotFreshness: DataFreshness,
    updatedAtMillis: Long,
    prefs: AppPreferences
) {
    val size = LocalSize.current
    val isTall = size.height >= 84.dp
    val isWide = size.width >= 215.dp
    val isFa = prefs.language == AppLanguage.FA
    val displayedAssets = buildList {
        if (hero != null) add(hero)
        addAll(secondary)
    }
    val effectiveFreshness = WidgetStatusHelper.resolveFreshness(
        displayedAssets = displayedAssets,
        snapshotFreshness = snapshotFreshness,
        updatedAtMillis = updatedAtMillis
    )
    val lockAgeTier = WidgetStatusHelper.resolveFreshnessAgeTier(
        displayedAssets = displayedAssets,
        updatedAtMillis = updatedAtMillis
    )
    val baseLockStatusPill = WidgetStatusHelper.formatLockScreenStatusPill(
        freshness = effectiveFreshness,
        updatedAtMillis = updatedAtMillis,
        language = prefs.language,
        usePersianDigits = prefs.usePersianDigits
    )
    val lockAgeSuffix = WidgetStatusHelper.formatCompactAgeSuffix(
        displayedAssets = displayedAssets,
        updatedAtMillis = updatedAtMillis,
        language = prefs.language,
        usePersianDigits = prefs.usePersianDigits
    )
    val statusPillText = if (effectiveFreshness == DataFreshness.UNAVAILABLE || lockAgeSuffix.isBlank()) {
        baseLockStatusPill
    } else if (lockAgeTier == FreshnessAgeTier.CRITICAL_RED) {
        "$baseLockStatusPill · $lockAgeSuffix !"
    } else {
        "$baseLockStatusPill · $lockAgeSuffix"
    }

    // Root Box intentionally has NO background so the lock screen / home wallpaper shines through.
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = if (isTall) 6.dp else 4.dp)
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.CenterStart
    ) {
        if (hero == null) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionRunCallback<RefreshAllWidgetsAction>()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isFa) "نرخ‌نما" else "NERKHNAMA",
                    style = TextStyle(
                        color = LockWidgetColors.pureWhite,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                    )
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .background(ImageProvider(R.drawable.widget_lock_pill_solid))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFa) "لمس برای نرخ" else "TAP TO SYNC",
                        style = TextStyle(
                            color = LockWidgetColors.pureBlack,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(
                    text = "✳",
                    style = TextStyle(
                        color = LockWidgetColors.pureWhite,
                        fontSize = 15.sp
                    )
                )
            }
        } else {
            val heroUnavailable = hero.freshness == DataFreshness.UNAVAILABLE || hero.priceToman <= 0.0
            val deltaText = if (heroUnavailable) {
                "—"
            } else {
                NumberFormatters.formatDeltaWithArrow(
                    hero.change24hToman,
                    hero.change24hPercent,
                    prefs.usePersianDigits
                )
            }
            val pctText = if (heroUnavailable) {
                ""
            } else {
                NumberFormatters.formatPercent(hero.change24hPercent, prefs.usePersianDigits)
            }
            val statusBadgeText = if (!heroUnavailable && isWide && isTall) "$deltaText • $pctText" else deltaText

            Column(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Row 1: Monochrome pill header inspired by [20] (NOV) LIVE • 21:45 ▮  ✳
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isFa) "نرخ‌نما" else "NERKHNAMA",
                        style = TextStyle(
                            color = LockWidgetColors.softWhite,
                            fontSize = if (isTall) 11.sp else 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.width(5.dp))
                    Box(
                        modifier = GlanceModifier
                            .background(ImageProvider(R.drawable.widget_lock_pill_solid))
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = hero.symbol,
                            style = TextStyle(
                                color = LockWidgetColors.pureBlack,
                                fontSize = if (isTall) 10.sp else 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Box(
                        modifier = GlanceModifier
                            .background(ImageProvider(R.drawable.widget_lock_pill_outline))
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = statusPillText,
                            style = TextStyle(
                                color = LockWidgetColors.pureWhite,
                                fontSize = if (isTall) 10.sp else 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                    if (isWide) {
                        Spacer(modifier = GlanceModifier.width(5.dp))
                        Box(
                            modifier = GlanceModifier
                                .width(4.dp)
                                .height(10.dp)
                                .background(LockWidgetColors.pureWhite)
                        ) {}
                    }
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Box(
                        modifier = GlanceModifier
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                            .clickable(actionRunCallback<RefreshAllWidgetsAction>()),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "✳",
                            style = TextStyle(
                                color = LockWidgetColors.pureWhite,
                                fontSize = if (isTall) 15.sp else 13.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.height(if (isTall) 5.dp else 3.dp))

                // Row 2: Hero rate + inverted solid white delta pill (like CLEAR NIGHT)
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (heroUnavailable) "—" else NumberFormatters.formatCardPrice(hero.priceToman, prefs.usePersianDigits),
                        style = TextStyle(
                            color = LockWidgetColors.pureWhite,
                            fontSize = if (isTall) 25.sp else 19.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.width(5.dp))
                    Text(
                        text = "TMN",
                        style = TextStyle(
                            color = LockWidgetColors.mutedWhite,
                            fontSize = if (isTall) 10.sp else 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Box(
                        modifier = GlanceModifier
                            .background(ImageProvider(R.drawable.widget_lock_pill_solid))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = statusBadgeText,
                            style = TextStyle(
                                color = LockWidgetColors.pureBlack,
                                fontSize = if (isTall) 10.sp else 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }

                // Row 3 (Tall lock screen layout): Outlined EUR + 18K Gold sub-tickers without background
                if (isTall && secondary.isNotEmpty()) {
                    Spacer(modifier = GlanceModifier.height(6.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        secondary.forEachIndexed { idx, item ->
                            val itemUnavailable = item.freshness == DataFreshness.UNAVAILABLE || item.priceToman <= 0.0
                            val shortCode = when (item.id) {
                                "GOLD_18K" -> "18K"
                                else -> item.symbol
                            }
                            val arrow = when {
                                itemUnavailable -> ""
                                item.change24hToman > 0.001 || item.change24hPercent > 0.005 -> "↑"
                                item.change24hToman < -0.001 || item.change24hPercent < -0.005 -> "↓"
                                else -> "•"
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = GlanceModifier
                                        .background(ImageProvider(R.drawable.widget_lock_pill_outline))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = shortCode,
                                        style = TextStyle(
                                            color = LockWidgetColors.pureWhite,
                                            fontSize = 9.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = GlanceModifier.width(5.dp))
                                Text(
                                    text = if (itemUnavailable) {
                                        "—"
                                    } else {
                                        NumberFormatters.formatCardPrice(
                                            item.priceToman,
                                            prefs.usePersianDigits
                                        )
                                    },
                                    style = TextStyle(
                                        color = LockWidgetColors.pureWhite,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                                if (isWide && arrow.isNotEmpty()) {
                                    Spacer(modifier = GlanceModifier.width(3.dp))
                                    Text(
                                        text = arrow,
                                        style = TextStyle(
                                            color = LockWidgetColors.mutedWhite,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }

                            if (idx < secondary.lastIndex) {
                                Spacer(modifier = GlanceModifier.defaultWeight())
                            }
                        }
                    }
                }
            }
        }
    }
}
