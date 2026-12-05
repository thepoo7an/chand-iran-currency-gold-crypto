package ir.thepoo7an.chand.ui.viewmodel

/** The converter's two sides, as asset ids (the virtual Toman side is [MarketViewModel.TOMAN_ASSET_ID]). */
data class ConverterAssetIds(val fromId: String, val toId: String)

/**
 * Picks the pair the converter actually shows when a saved id is no longer usable (the asset left
 * the list or has no price). It is the one place this choice is made: the view model renders and
 * acts on its result, so swap, presets and equivalents never operate on an id the screen hides.
 */
object ConverterAssetResolver {

    /**
     * @param usableIds ids of assets that have a real price (`priceToman > 0`), in list order.
     * @return the resolved pair, or `null` when there is nothing usable yet (loading, error, empty
     *   list) — callers then keep the saved ids untouched instead of overwriting the user's choice.
     */
    fun resolve(fromId: String, toId: String, usableIds: List<String>): ConverterAssetIds? {
        if (usableIds.isEmpty()) return null
        val toman = MarketViewModel.TOMAN_ASSET_ID
        fun isValid(id: String) = id == toman || id in usableIds

        val from = if (isValid(fromId)) fromId else usableIds.firstOrNull { it != toId } ?: toman
        val to = when {
            isValid(toId) && toId != from -> toId
            from != toman -> toman
            else -> usableIds.firstOrNull { it != from } ?: toman
        }
        return ConverterAssetIds(from, to)
    }
}
