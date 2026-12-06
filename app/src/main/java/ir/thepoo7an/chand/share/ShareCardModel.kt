package ir.thepoo7an.chand.share

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.network.FreshnessAgeTier
import ir.thepoo7an.chand.network.FreshnessTimeFormatter
import ir.thepoo7an.chand.ui.components.AssetTrendPresentation
import ir.thepoo7an.chand.ui.strings.DerivedFxStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import ir.thepoo7an.chand.ui.strings.ShareCardStrings
import ir.thepoo7an.chand.ui.strings.stringsFor
import ir.thepoo7an.chand.ui.theme.PriceTrendDirection
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend

/** Colour scheme of the shared image; follows the app theme. */
enum class ShareCardPalette {
    LIGHT,
    DARK,
    AMOLED;

    companion object {
        fun forTheme(themeMode: ThemeMode): ShareCardPalette = when (themeMode) {
            ThemeMode.LIGHT -> LIGHT
            ThemeMode.DARK -> DARK
            ThemeMode.AMOLED -> AMOLED
        }
    }
}

/** One asset on the shared card. Every text is final: the renderer only lays it out. */
data class ShareCardRow(
    val assetId: String,
    val name: String,
    val symbol: String,
    /** Price number, e.g. `۱۰۴,۲۵۰`. */
    val priceText: String,
    /** Unit next to the price, e.g. `تومان`. */
    val unitText: String,
    /** 24h change chip text, or `null` when there is no honest change to show. */
    val changeText: String?,
    val changeDirection: PriceTrendDirection,
    /** Short source name, blank when a [labels] entry already says where the price came from. */
    val sourceText: String,
    /** When this price was received, e.g. `قیمت ساعت ۱۴:۱۰` (plus `(۳ ساعت پیش)` when it is old). Never blank. */
    val ageText: String,
    /** Honesty labels: cached, delayed, derived, disputed, check unit. */
    val labels: List<String>,
    /** True when the price is not fresh (older than 30 minutes, delayed or cached). */
    val isStale: Boolean,
    val isDerived: Boolean
)

data class ShareCardContent(
    val isRtl: Boolean,
    val palette: ShareCardPalette,
    val appName: String,
    val subtitle: String,
    /** Full Jalali date on Tehran's clock. */
    val dateText: String,
    /** `ساعت ۱۴:۱۵ به وقت تهران`. */
    val timeText: String,
    val rows: List<ShareCardRow>,
    /** `+۳ دارایی دیگر در برنامه`, or `null` when every selected row fits. */
    val moreRowsText: String?,
    /** Shown when any row is stale, `null` otherwise. */
    val staleNotice: String?,
    val footerTitle: String,
    val footerTagline: String,
    val footerHint: String
)

/**
 * Builds the content of the shareable price card from the assets on screen. Pure Kotlin so the
 * honesty rules are unit-tested without rendering:
 *
 * - a row is only shared with the time its price was received; an asset without a receive time,
 *   without a usable price or marked unavailable is left out instead of being shown without its age;
 * - a stale, delayed or cached price carries its label and a relative age;
 * - fiats derived from the dollar and the daily global cross rate carry [DerivedFxStrings.label].
 */
object ShareCardBuilder {

    const val MAX_ROWS: Int = 8

    /**
     * The assets the feed's share button shares: the pinned (favourite) assets in feed order, or, with
     * nothing pinned, the assets currently listed by the feed.
     */
    fun selectFeedAssets(
        allAssets: List<MarketAsset>,
        pinnedIds: Set<String>,
        visibleAssets: List<MarketAsset>
    ): List<MarketAsset> {
        val pinned = allAssets.filter { it.id in pinnedIds && isShareable(it) }
        return if (pinned.isNotEmpty()) pinned else visibleAssets.filter(::isShareable)
    }

    /** A row can be shared honestly: it has a price and a known receive time. */
    fun isShareable(asset: MarketAsset): Boolean =
        asset.freshness != DataFreshness.UNAVAILABLE &&
            asset.hasUsablePrimaryPrice &&
            FreshnessTimeFormatter.lastSuccessfulFetchMillis(asset) > 0L

    fun build(
        assets: List<MarketAsset>,
        language: AppLanguage,
        usePersianDigits: Boolean,
        nowMillis: Long,
        palette: ShareCardPalette,
        githubRepository: String,
        showRepositoryHint: Boolean,
        maxRows: Int = MAX_ROWS
    ): ShareCardContent {
        val isFa = language == AppLanguage.FA
        val app = stringsFor(language)
        val share = ShareCardStrings.forLanguage(isFa)
        val shareable = assets.filter(::isShareable).distinctBy { it.id }
        val rows = shareable.take(maxRows).map { buildRow(it, language, usePersianDigits, nowMillis) }
        val hidden = shareable.size - rows.size
        val time = NumberFormatters.formatTime(nowMillis, usePersianDigits)
        return ShareCardContent(
            isRtl = isFa,
            palette = palette,
            appName = app.appTitle,
            subtitle = share.cardSubtitle,
            dateText = NumberFormatters.formatShareCardDate(nowMillis, language, usePersianDigits),
            timeText = listOf(share.timePrefix, time, share.timeSuffix).filter { it.isNotBlank() }.joinToString(" "),
            rows = rows,
            moreRowsText = if (hidden > 0) {
                "+${NumberFormatters.applyDigits(hidden.toString(), usePersianDigits)} ${share.moreRowsSuffix}"
            } else {
                null
            },
            staleNotice = if (rows.any { it.isStale }) share.staleNotice else null,
            footerTitle = if (isFa) "${app.appTitle} · Nerkhnama" else app.appTitle,
            footerTagline = share.footerTagline,
            footerHint = if (showRepositoryHint && githubRepository.isNotBlank()) {
                "${share.footerRepoPrefix} $githubRepository"
            } else {
                share.footerStoreHint
            }
        )
    }

    fun buildRow(
        asset: MarketAsset,
        language: AppLanguage,
        usePersianDigits: Boolean,
        nowMillis: Long
    ): ShareCardRow {
        val isFa = language == AppLanguage.FA
        val app = stringsFor(language)
        val share = ShareCardStrings.forLanguage(isFa)
        val isDerived = ProviderLabels.isDerivedFx(asset.sourceLabel)

        val isOilUsd = asset.isUsdPerBarrel
        val priceText = if (isOilUsd) {
            NumberFormatters.formatUsd(asset.priceUsd ?: 0.0, usePersianDigits)
        } else {
            NumberFormatters.formatToman(asset.priceToman, usePersianDigits)
        }
        val unitText = if (isOilUsd) app.usdPerBarrelShortUnit else app.tomanUnit

        val hasChange = !isOilUsd || asset.isChange24hAvailable
        val changeText = AssetTrendPresentation.deltaLabel(asset, usePersianDigits, hasChange)
        val direction = if (changeText == null) {
            PriceTrendDirection.NEUTRAL
        } else {
            resolvePriceTrend(
                changeAmount = if (isOilUsd) asset.change24hUsd else asset.change24hToman,
                changePct = asset.change24hPercent,
                hasChangeData = true
            )
        }

        val receivedAt = FreshnessTimeFormatter.lastSuccessfulFetchMillis(asset)
        val tier = FreshnessTimeFormatter.resolveAssetTier(asset, nowMillis)
        val isCached = asset.freshness == DataFreshness.CACHED || asset.servedFromCacheAtMillis > 0L
        val isDelayed = asset.freshness == DataFreshness.DELAYED
        val isStale = tier != FreshnessAgeTier.NORMAL || isCached || isDelayed

        val clock = NumberFormatters.formatTime(receivedAt, usePersianDigits)
        val whenText = if (NumberFormatters.isSameTehranDay(receivedAt, nowMillis)) {
            clock
        } else {
            "${NumberFormatters.formatShareCardDayMonth(receivedAt, language, usePersianDigits)}، $clock"
                .let { if (isFa) it else it.replace("،", ",") }
        }
        val relative = if (tier != FreshnessAgeTier.NORMAL) {
            " (${FreshnessTimeFormatter.formatCompactDuration(receivedAt, nowMillis, app, usePersianDigits)})"
        } else {
            ""
        }
        val ageText = "${share.priceAtPrefix} $whenText$relative"

        val labels = buildList {
            if (asset.unitMismatch) add(app.checkUnitLabel)
            if (asset.disputed) add(app.disputedLabel)
            if (isDelayed) add(app.delayedBadge)
            if (isCached) add(app.cachedBadge)
            if (isDerived) add(DerivedFxStrings.forLanguage(isFa).label)
        }

        return ShareCardRow(
            assetId = asset.id,
            name = if (isFa) asset.nameFa else asset.nameEn,
            symbol = asset.symbol,
            priceText = priceText,
            unitText = unitText,
            changeText = changeText,
            changeDirection = direction,
            sourceText = if (isDerived) "" else ProviderLabels.short(asset.sourceLabel, isFa),
            ageText = ageText,
            labels = labels,
            isStale = isStale,
            isDerived = isDerived
        )
    }
}
