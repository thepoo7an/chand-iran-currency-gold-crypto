package ir.thepoo7an.chand.model

import kotlinx.serialization.Serializable

@Serializable
enum class AssetCategory {
    ALL,
    PINNED,
    FIAT,
    GOLD,
    CRYPTO,
    OIL
}

@Serializable
enum class PriceDisplayUnit {
    TOMAN,
    USD_PER_BARREL
}

@Serializable
enum class ThemeMode {
    LIGHT,
    DARK,
    AMOLED
}

@Serializable
enum class AppLanguage {
    FA,
    EN
}

enum class TimeRange(
    val labelFa: String,
    val labelEn: String,
    val nobitexResolution: String,
    val lookbackSeconds: Long
) {
    H24("۲۴ ساعت", "24H", "60", 24L * 3600L),
    D7("۷ روز", "7D", "240", 7L * 24L * 3600L),
    M1("۱ ماه", "1M", "D", 30L * 24L * 3600L),
    Y1("۱ سال", "1Y", "D", 365L * 24L * 3600L)
}

@Serializable
enum class DataFreshness {
    LIVE,
    DELAYED,
    CACHED,
    UNAVAILABLE;

    companion object {
        /**
         * Returns the stalest freshness across inputs ("a derived price is only as fresh as its stalest input").
         */
        fun stalest(vararg inputs: DataFreshness): DataFreshness {
            if (inputs.isEmpty()) return UNAVAILABLE
            return inputs.maxBy { it.ordinal }
        }
    }
}

@Serializable
enum class CandidateStatus {
    INCLUDED,
    REJECTED
}

@Serializable
enum class CandidateExclusionReason {
    STALE,
    INVALID,
    EXCESSIVE_DISAGREEMENT,
    MISSING_DATA,
    PROVIDER_FAILURE
}

@Serializable
data class SourceCandidateRecord(
    val sourceName: String,
    val priceToman: Double? = null,
    val rawPrice: Double? = null,
    /** The provider's own observation instant, in millis. `0` means the provider published none. */
    val sourceTimestampMillis: Long = 0L,
    /**
     * Exactly what the provider published for its observation time (`"1405/09/07"`, `"2026-11-28 09:14"`,
     * `""`). Kept verbatim so a report can distinguish a real instant from a date-only value instead of
     * trusting a parsed millis that may have invented a time.
     */
    val sourceTimestampRaw: String = "",
    /**
     * When this app received a successfully parsed payload for the provider. `0` means the provider was
     * not fetched successfully in this refresh — it never means "fetched at the epoch".
     */
    val fetchedAtMillis: Long = 0L,
    val isPrimary: Boolean = false,
    val status: CandidateStatus = CandidateStatus.INCLUDED,
    val exclusionReason: CandidateExclusionReason? = null,
    val detail: String = ""
)

@Serializable
data class MarketAsset(
    val id: String,
    val symbol: String,
    val nameFa: String,
    val nameEn: String,
    val category: AssetCategory,
    val badgeText: String,
    val accentHex: Long,
    val priceToman: Double,
    val priceUsd: Double? = null,
    val change24hPercent: Double = 0.0,
    val change24hToman: Double = 0.0,
    val high24hToman: Double? = null,
    val low24hToman: Double? = null,
    val sparkline: List<Double> = emptyList(),
    val sourceLabel: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val freshness: DataFreshness = DataFreshness.CACHED,
    val sourceTimestampMillis: Long = 0L,
    val fetchedAtMillis: Long = 0L,
    val disputed: Boolean = false,
    /**
     * Set when the quote deviates more than 20% from the XAU/USD-derived benchmark, i.e. it is most
     * likely a unit mix-up (gram vs mesghal, 18K vs 24K, Rial vs Toman) rather than a real price.
     * The card surfaces a "check unit" badge instead of presenting the number as fact.
     */
    val unitMismatch: Boolean = false,
    val singleSource: Boolean = false,
    val isCalculatedPrice: Boolean = false,
    val candidates: List<SourceCandidateRecord> = emptyList(),
    /**
     * When this asset was painted from a stored snapshot instead of a revalidated fetch. Kept apart from
     * [freshness] on purpose: `freshness` describes the quotes that produced the price, this describes how
     * the price reached the screen. `0` means the value came from a fetch in this refresh.
     */
    val servedFromCacheAtMillis: Long = 0L,
    val intrinsicValueToman: Double? = null,
    val bubbleToman: Double? = null,
    val bubblePercent: Double? = null,
    val primaryUnit: PriceDisplayUnit = PriceDisplayUnit.TOMAN,
    val isChange24hAvailable: Boolean = true,
    val change24hUsd: Double? = null,
    val high24hUsd: Double? = null,
    val low24hUsd: Double? = null,
    /**
     * Where [priceUsd] came from when it is decided apart from the Toman price (crypto): a provider
     * name, `Calculated Median (…)` / `Calculated Avg (…)`, or `Calculated USD (…)` for the last-resort
     * `ASSET/TMN ÷ USDT/TMN`. Blank when the dollar price simply follows the Toman source.
     */
    val usdPriceSourceLabel: String = ""
) {
    val isUsdPerBarrel: Boolean
        get() = primaryUnit == PriceDisplayUnit.USD_PER_BARREL

    val primaryPriceValue: Double
        get() = if (isUsdPerBarrel) (priceUsd ?: 0.0) else priceToman

    val hasUsablePrimaryPrice: Boolean
        get() = primaryPriceValue.isFinite() && primaryPriceValue > 0.0

    /**
     * A dollar-pegged stablecoin quotes at ~$1. Printing that as a bare `$1` above the Toman price is
     * noise with no context, so the card labels the peg instead.
     */
    val isStablecoinPeg: Boolean
        get() = category == AssetCategory.CRYPTO && (priceUsd ?: 0.0) in 0.97..1.03
}

@Serializable
data class AssetHistoryPoint(
    val timestampSec: Long,
    val priceToman: Double
)

@Serializable
data class AssetHistoryResult(
    val points: List<AssetHistoryPoint>,
    val sourceLabel: String = "",
    val isRealData: Boolean = true,
    val cachedAtMillis: Long = System.currentTimeMillis(),
    /**
     * True when every point is a daily close (1D candles): the point's clock time is a
     * stamping convention, so the chart shows only its date.
     */
    val dailyPoints: Boolean = false,
    /** Highest price the source recorded over the points' period (bar/day highs), `null` when not published. */
    val rangeHigh: Double? = null,
    /** Lowest price the source recorded over the points' period (bar/day lows), `null` when not published. */
    val rangeLow: Double? = null
)

@Serializable
data class CachedMarketSnapshot(
    val assets: List<MarketAsset>,
    val updatedAtMillis: Long,
    val sourceSummary: String,
    val freshness: DataFreshness = DataFreshness.CACHED
)

@Serializable
data class PortfolioHolding(
    val id: String,
    val assetId: String,
    val quantity: Double,
    val note: String = "",
    val updatedAtMillis: Long = 0L,
    val averageBuyPriceToman: Double? = null
)

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.AMOLED,
    val language: AppLanguage = AppLanguage.FA,
    val usePersianDigits: Boolean = (language == AppLanguage.FA),
    val isGridView: Boolean = true,
    val pinnedIds: Set<String> = DEFAULT_PINNED_IDS,
    val refreshIntervalSeconds: Int = 30,
    val widgetTranslucent: Boolean = true,
    val widgetOpacityPercent: Int = 70,
    val widgetHeroAssetId: String = "USD",
    val githubRepoSlug: String = ir.thepoo7an.chand.BuildConfig.GITHUB_REPOSITORY,
    val liveConfigUrl: String = "",
    val liveConfigLastSyncMillis: Long = 0L,
    val dismissedLiveNoticeId: String = "",
    val dismissedUpdateTag: String = "",
    val showSupportCard: Boolean = false,
    val comparisonAssetIds: Set<String> = DEFAULT_COMPARISON_ASSET_IDS,
    /** Data saver setting (see [ir.thepoo7an.chand.network.DataSaverPolicy]); automatic on metered networks by default. */
    val dataSaverMode: ir.thepoo7an.chand.network.DataSaverMode = ir.thepoo7an.chand.network.DataSaverMode.DEFAULT,
    val hideUnpricedCategories: Boolean = false,
    /** Optional per-widget custom asset list keyed by Android `appWidgetId`. */
    val widgetInstanceAssets: Map<Int, List<String>> = emptyMap(),
    /** Alert quiet-hours window in Tehran wall-clock hours (0..23). */
    val alertQuietHoursEnabled: Boolean = false,
    val alertQuietStartHour: Int = 23,
    val alertQuietEndHour: Int = 8,
    /** Epoch millis until which price-alert notifications are snoozed (0 = not snoozed). */
    val alertsSnoozedUntilMillis: Long = 0L,
    /**
     * Epoch millis of the last background alert check that actually fetched fresh prices (0 = never).
     * Stored so the alerts screen can say how old the newest check is instead of only promising an interval.
     */
    val alertLastCheckAtMillis: Long = 0L,
    /** Persists the Portfolio screen privacy eye toggle across tabs and restarts. */
    val portfolioHideBalances: Boolean = false,
    /** Persisted defaults for the gold purchase calculator (wage/profit/tax/karat). */
    val goldCalcWageInput: String = "",
    val goldCalcProfitInput: String = "",
    val goldCalcTaxInput: String = "",
    val goldCalcIs24K: Boolean = false,
    /** Fiats the user added from the searchable list (uppercase ISO codes, see UserCurrencyRegistry). */
    val userFiatCodes: Set<String> = emptySet()
) {
    companion object {
        val DEFAULT_PINNED_IDS = setOf("USD", "EUR", "AED", "GBP", "GOLD_18K", "COIN_QUARTER", "COIN_HALF", "USDT", "BTC", "ETH")
        val DEFAULT_COMPARISON_ASSET_IDS = setOf("USD", "USDT", "EUR", "GOLD_18K")
        val CONFIGURABLE_COMPARISON_IDS = listOf("USD", "USDT", "EUR", "GOLD_18K")
    }
}

sealed interface MarketUiState {
    data object Loading : MarketUiState
    data class Ready(
        val assets: List<MarketAsset>,
        val lastUpdatedMillis: Long,
        val isRefreshing: Boolean = false,
        val sourceSummary: String = "",
        val errorBanner: String? = null,
        val freshness: DataFreshness = DataFreshness.CACHED
    ) : MarketUiState

    data class Error(val message: String) : MarketUiState
}
