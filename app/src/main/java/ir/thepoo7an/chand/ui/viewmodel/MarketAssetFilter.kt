package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState

/**
 * The market list the screen shows for a category and a search query, extracted from
 * [MarketViewModel.filteredAssets]. Pure: the same inputs always give the same list.
 */
internal object MarketAssetFilter {

    fun filter(
        state: MarketUiState,
        prefs: AppPreferences,
        category: AssetCategory,
        query: String
    ): List<MarketAsset> {
        val ready = state as? MarketUiState.Ready ?: return emptyList()
        val q = query.trim().lowercase()
        val hiddenCategories = if (prefs.hideUnpricedCategories && q.isEmpty()) {
            ready.assets
                .groupBy { it.category }
                .filterValues { group ->
                    group.none { it.hasUsablePrimaryPrice && it.freshness != DataFreshness.UNAVAILABLE }
                }
                .keys
        } else {
            emptySet()
        }
        return ready.assets
            .filter { asset ->
                val matchesCat = when (category) {
                    AssetCategory.ALL -> asset.category !in hiddenCategories
                    AssetCategory.PINNED -> asset.id in prefs.pinnedIds
                    else -> asset.category == category
                }
                val matchesQuery = q.isEmpty() ||
                    asset.nameFa.lowercase().contains(q) ||
                    asset.nameEn.lowercase().contains(q) ||
                    asset.symbol.lowercase().contains(q) ||
                    asset.id.lowercase().contains(q)
                matchesCat && matchesQuery
            }
            .sortedByDescending { it.id in prefs.pinnedIds }
    }
}
