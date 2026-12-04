package ir.thepoo7an.chand.widget

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.FreshnessAgeTier
import ir.thepoo7an.chand.network.FreshnessTimeFormatter
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.WidgetStrings
import ir.thepoo7an.chand.ui.strings.widgetStringsFor

/** Direction of a change the widget is allowed to show; [NONE] means there is no honest change to show. */
enum class WidgetTrend { UP, DOWN, NONE }

/** How much the widget may trust the prices it draws. Never shown by colour alone. */
enum class WidgetFreshnessLevel {
    /** Fetched recently from a live quote. */
    LIVE,

    /** Recent, but the source itself publishes with a delay. */
    DELAYED,

    /** Older than a live quote may be, or served from the cache: prices are drawn muted, no change chip. */
    STALE,

    /** No displayed source has a usable price. */
    OFFLINE
}

/**
 * The freshness line of a widget: a glyph that differs per level (so the state never depends on colour),
 * plus a short relative age such as «۲ دقیقه پیش».
 */
data class WidgetFreshnessModel(
    val level: WidgetFreshnessLevel,
    val glyph: String,
    /** The full line: marker (when not live) and the relative age, e.g. «قدیمی · ۳ ساعت پیش». */
    val text: String,
    /** The relative age alone (`همین حالا`, `2 min ago`), or empty when there is none. */
    val ageText: String
) {
    val isStale: Boolean
        get() = level == WidgetFreshnessLevel.STALE || level == WidgetFreshnessLevel.OFFLINE

    companion object {
        const val GLYPH_LIVE = "●"
        const val GLYPH_DELAYED = "◐"
        const val GLYPH_STALE = "⚠"
        const val GLYPH_OFFLINE = "⊘"
    }
}

object WidgetFreshnessPresenter {

    fun build(
        displayedAssets: List<MarketAsset>,
        snapshotFreshness: DataFreshness,
        updatedAtMillis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): WidgetFreshnessModel {
        val strings = widgetStringsFor(language)
        val effective = WidgetStatusHelper.resolveFreshness(
            displayedAssets = displayedAssets,
            snapshotFreshness = snapshotFreshness,
            updatedAtMillis = updatedAtMillis,
            nowMillis = nowMillis
        )
        val tier = WidgetStatusHelper.resolveFreshnessAgeTier(
            displayedAssets = displayedAssets,
            updatedAtMillis = updatedAtMillis,
            nowMillis = nowMillis
        )
        if (effective == DataFreshness.UNAVAILABLE || tier == FreshnessAgeTier.UNAVAILABLE) {
            return WidgetFreshnessModel(
                level = WidgetFreshnessLevel.OFFLINE,
                glyph = WidgetFreshnessModel.GLYPH_OFFLINE,
                text = strings.offline,
                ageText = ""
            )
        }
        val fetchMillis = oldestFetchMillis(displayedAssets, updatedAtMillis)
        val age = relativeAge(nowMillis - fetchMillis, strings, usePersianDigits)
        val level = when {
            effective == DataFreshness.CACHED -> WidgetFreshnessLevel.STALE
            tier != FreshnessAgeTier.NORMAL -> WidgetFreshnessLevel.STALE
            effective == DataFreshness.DELAYED -> WidgetFreshnessLevel.DELAYED
            else -> WidgetFreshnessLevel.LIVE
        }
        return when (level) {
            WidgetFreshnessLevel.LIVE -> WidgetFreshnessModel(level, WidgetFreshnessModel.GLYPH_LIVE, age, age)
            WidgetFreshnessLevel.DELAYED -> WidgetFreshnessModel(
                level,
                WidgetFreshnessModel.GLYPH_DELAYED,
                "${strings.delayedMarker} · $age",
                age
            )
            else -> WidgetFreshnessModel(
                level,
                WidgetFreshnessModel.GLYPH_STALE,
                "${strings.staleMarker} · $age",
                age
            )
        }
    }

    /** The oldest real fetch among the displayed assets: the line must describe the stalest price shown. */
    fun oldestFetchMillis(displayedAssets: List<MarketAsset>, updatedAtMillis: Long): Long =
        displayedAssets
            .mapNotNull { FreshnessTimeFormatter.lastSuccessfulFetchMillis(it).takeIf { ts -> ts > 0L } }
            .minOrNull()
            ?: updatedAtMillis.coerceAtLeast(0L)

    /** «همین حالا», «۲ دقیقه پیش», «۳ ساعت پیش», «۲ روز پیش» (or the English equivalents). */
    fun relativeAge(ageMillis: Long, strings: WidgetStrings, usePersianDigits: Boolean): String {
        val minutes = ageMillis.coerceAtLeast(0L) / 60_000L
        fun digits(n: Long) = NumberFormatters.applyDigits(n.toString(), usePersianDigits)
        return when {
            minutes < 1L -> strings.justNow
            minutes < 60L -> strings.minutesAgo(digits(minutes))
            minutes < 24L * 60L -> strings.hoursAgo(digits(minutes / 60L))
            else -> strings.daysAgo(digits(minutes / (24L * 60L)))
        }
    }
}

/** Everything one widget row draws, decided in one place so the rows can never contradict the header. */
data class WidgetRowModel(
    val assetId: String,
    val label: String,
    val symbol: String,
    val badge: String,
    val priceText: String,
    /** «تومان» for a Toman price, empty for a dollar-quoted one (its price already carries `$`). */
    val unitText: String,
    /** `▲ +1.2%` / `▼ -0.4%`, or null when there is no honest change to show. */
    val changeText: String?,
    val trend: WidgetTrend,
    val isStale: Boolean,
    val isUnavailable: Boolean,
    /** Spoken by TalkBack: label, price, unit and the change in words. */
    val contentDescription: String,
    val sparkline: List<Double>
)

object WidgetRowPresenter {

    const val ARROW_UP = "▲"
    const val ARROW_DOWN = "▼"

    fun build(
        asset: MarketAsset,
        prefs: AppPreferences,
        snapshotFreshness: DataFreshness,
        updatedAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): WidgetRowModel {
        val strings = widgetStringsFor(prefs.language)
        // The hero rules (no 0.0%, no change on a stale quote, length-bounded price) apply to every row.
        val hero = WidgetHeroPresentation.build(
            asset = asset,
            prefs = prefs,
            snapshotFreshness = snapshotFreshness,
            updatedAtMillis = updatedAtMillis,
            nowMillis = nowMillis
        )
        val isUnavailable = asset.freshness == DataFreshness.UNAVAILABLE || !asset.hasUsablePrimaryPrice
        val trend = when {
            hero.deltaText == null -> WidgetTrend.NONE
            asset.change24hPercent > 0.0 -> WidgetTrend.UP
            asset.change24hPercent < 0.0 -> WidgetTrend.DOWN
            else -> WidgetTrend.NONE
        }
        val changeText = when (trend) {
            WidgetTrend.UP -> "$ARROW_UP ${hero.deltaText}"
            WidgetTrend.DOWN -> "$ARROW_DOWN ${hero.deltaText}"
            WidgetTrend.NONE -> null
        }
        val label = shortLabel(asset, prefs.language)
        val unitText = if (asset.isUsdPerBarrel || isUnavailable) "" else strings.tomanUnit
        val description = buildString {
            append(label)
            append(strings.listSeparator)
            if (isUnavailable) {
                append(strings.offline)
            } else {
                append(hero.priceText)
                if (unitText.isNotEmpty()) append(" ").append(unitText)
                when (trend) {
                    WidgetTrend.UP -> append(strings.listSeparator).append(strings.trendUp).append(" ").append(hero.deltaText)
                    WidgetTrend.DOWN -> append(strings.listSeparator).append(strings.trendDown).append(" ").append(hero.deltaText)
                    WidgetTrend.NONE -> Unit
                }
                if (hero.isStale) append(strings.listSeparator).append(strings.staleMarker)
            }
        }
        return WidgetRowModel(
            assetId = asset.id,
            label = label,
            symbol = asset.symbol,
            badge = asset.badgeText,
            priceText = hero.priceText,
            unitText = unitText,
            changeText = changeText,
            trend = trend,
            isStale = hero.isStale,
            isUnavailable = isUnavailable,
            contentDescription = description,
            sparkline = if (hero.isStale) emptyList() else asset.sparkline
        )
    }

    /** «دلار», «تتر», «طلای ۱۸»… in Persian; short English names otherwise; the symbol as a last resort. */
    fun shortLabel(asset: MarketAsset, language: AppLanguage): String {
        val strings = widgetStringsFor(language)
        strings.shortNames[asset.id]?.let { return it }
        val name = if (language == AppLanguage.FA) asset.nameFa else asset.nameEn
        return name.takeIf { it.isNotBlank() && it.length <= 12 } ?: asset.symbol
    }
}
