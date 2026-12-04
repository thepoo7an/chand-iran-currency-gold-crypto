package ir.thepoo7an.chand.widget

import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset

/**
 * Which assets each widget shows. Pure, so the choice is testable and identical in every size bucket.
 *
 * The widget has no per-instance configuration screen yet; the user's pinned assets (the app's
 * watchlist) decide the list instead. Until the user customises the watchlist, the list leads with
 * what Iranian users glance at most: the dollar, Tether, the 18K gram and the Emami coin.
 */
object WidgetAssetSelection {

    val GLANCE_DEFAULTS = listOf("USD", "USDT", "GOLD_18K", "COIN_EMAMI", "BTC", "EUR", "ETH", "COIN_HALF")
    val CRYPTO_DEFAULTS = listOf("BTC", "ETH", "USDT", "TON", "SOL")
    val TICKER_DEFAULTS = listOf("USD", "USDT", "GOLD_18K")

    fun hero(assets: List<MarketAsset>, prefs: AppPreferences): MarketAsset? =
        assets.firstOrNull { it.id == prefs.widgetHeroAssetId }
            ?: assets.firstOrNull { it.id == "USD" }
            ?: assets.firstOrNull { it.id in prefs.pinnedIds }
            ?: assets.firstOrNull()

    fun watchlist(assets: List<MarketAsset>, prefs: AppPreferences, max: Int): List<MarketAsset> {
        if (max <= 0 || assets.isEmpty()) return emptyList()
        val byId = assets.associateBy { it.id }
        val customised = prefs.pinnedIds.isNotEmpty() && prefs.pinnedIds != AppPreferences.DEFAULT_PINNED_IDS
        val order = if (customised) prefs.pinnedIds.toList() + GLANCE_DEFAULTS else GLANCE_DEFAULTS + prefs.pinnedIds
        val picked = order.distinct().mapNotNull { byId[it] }
        return (picked.ifEmpty { assets }).take(max)
    }

    fun crypto(assets: List<MarketAsset>, max: Int): List<MarketAsset> {
        if (max <= 0) return emptyList()
        val byId = assets.associateBy { it.id }
        val picked = CRYPTO_DEFAULTS.mapNotNull { byId[it] } +
            assets.filter { it.category == AssetCategory.CRYPTO && it.id !in CRYPTO_DEFAULTS }
        return picked.ifEmpty { assets }.take(max)
    }

    /** The 2x1 ticker: the user's hero asset first, then Tether and the 18K gram. */
    fun ticker(assets: List<MarketAsset>, prefs: AppPreferences, max: Int): List<MarketAsset> {
        if (max <= 0) return emptyList()
        val byId = assets.associateBy { it.id }
        val order = listOf(prefs.widgetHeroAssetId) + TICKER_DEFAULTS
        return order.distinct().mapNotNull { byId[it] }.take(max)
    }
}
