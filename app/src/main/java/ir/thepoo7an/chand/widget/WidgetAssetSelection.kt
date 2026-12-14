package ir.thepoo7an.chand.widget

import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset

/**
 * Pure per-widget and global asset selection rules shared between widget layouts, preview cards,
 * and unit tests. When [customAssetIds] is non-null/non-empty for a specific placed widget
 * instance, its valid selections take priority; otherwise global defaults and pinned assets apply.
 */
object WidgetAssetSelection {

    val GLANCE_DEFAULTS = listOf("USD", "USDT", "GOLD_18K", "COIN_EMAMI", "BTC", "EUR", "ETH", "COIN_HALF")
    val CRYPTO_DEFAULTS = listOf("BTC", "ETH", "USDT", "SOL")
    val TICKER_DEFAULTS = listOf("USD", "USDT", "GOLD_18K")
    val LOCK_SECONDARY_DEFAULTS = listOf("EUR", "GOLD_18K", "GBP", "AED", "BTC")

    fun hero(
        assets: List<MarketAsset>,
        prefs: AppPreferences,
        customAssetIds: List<String>? = null
    ): MarketAsset? {
        val byId = assets.associateBy { it.id }
        val customHero = customAssetIds?.firstNotNullOfOrNull { byId[it] }
        return customHero
            ?: byId[prefs.widgetHeroAssetId]
            ?: byId["USD"]
            ?: assets.firstOrNull { it.id in prefs.pinnedIds }
            ?: assets.firstOrNull()
    }

    fun watchlist(
        assets: List<MarketAsset>,
        prefs: AppPreferences,
        max: Int,
        customAssetIds: List<String>? = null
    ): List<MarketAsset> {
        if (max <= 0 || assets.isEmpty()) return emptyList()
        val byId = assets.associateBy { it.id }
        val customPicked = customAssetIds.orEmpty().distinct().mapNotNull { byId[it] }
        if (customPicked.isNotEmpty()) {
            return customPicked.take(max)
        }
        val customised = prefs.pinnedIds.isNotEmpty() && prefs.pinnedIds != AppPreferences.DEFAULT_PINNED_IDS
        val order = if (customised) prefs.pinnedIds.toList() + GLANCE_DEFAULTS else GLANCE_DEFAULTS + prefs.pinnedIds
        val picked = order.distinct().mapNotNull { byId[it] }
        return (picked.ifEmpty { assets }).take(max)
    }

    fun crypto(
        assets: List<MarketAsset>,
        max: Int,
        customAssetIds: List<String>? = null
    ): List<MarketAsset> {
        if (max <= 0 || assets.isEmpty()) return emptyList()
        val byId = assets.associateBy { it.id }
        val customPicked = customAssetIds.orEmpty().distinct().mapNotNull { byId[it] }
        if (customPicked.isNotEmpty()) {
            return customPicked.take(max)
        }
        val picked = CRYPTO_DEFAULTS.mapNotNull { byId[it] } +
            assets.filter { it.category == AssetCategory.CRYPTO && it.id !in CRYPTO_DEFAULTS }
        return picked.ifEmpty { assets }.take(max)
    }

    /** The 2x1 ticker: custom IDs first if configured, else user's hero asset, Tether, and 18K gram. */
    fun ticker(
        assets: List<MarketAsset>,
        prefs: AppPreferences,
        max: Int,
        customAssetIds: List<String>? = null
    ): List<MarketAsset> {
        if (max <= 0 || assets.isEmpty()) return emptyList()
        val byId = assets.associateBy { it.id }
        val customPicked = customAssetIds.orEmpty().distinct().mapNotNull { byId[it] }
        if (customPicked.isNotEmpty()) {
            return customPicked.take(max)
        }
        val order = listOf(prefs.widgetHeroAssetId) + TICKER_DEFAULTS
        return order.distinct().mapNotNull { byId[it] }.take(max)
    }

    /** Lock screen widget: hero + up to 2 secondary tickers. */
    fun lockScreen(
        assets: List<MarketAsset>,
        prefs: AppPreferences,
        customAssetIds: List<String>? = null
    ): Pair<MarketAsset?, List<MarketAsset>> {
        if (assets.isEmpty()) return null to emptyList()
        val byId = assets.associateBy { it.id }
        val customPicked = customAssetIds.orEmpty().distinct().mapNotNull { byId[it] }
        if (customPicked.isNotEmpty()) {
            return customPicked.first() to customPicked.drop(1).take(2)
        }
        val hero = byId["USD"]
            ?: assets.firstOrNull { it.id in prefs.pinnedIds }
            ?: assets.firstOrNull()
        val secondary = LOCK_SECONDARY_DEFAULTS
            .filter { it != hero?.id }
            .mapNotNull { byId[it] }
            .take(2)
        return hero to secondary
    }
}
