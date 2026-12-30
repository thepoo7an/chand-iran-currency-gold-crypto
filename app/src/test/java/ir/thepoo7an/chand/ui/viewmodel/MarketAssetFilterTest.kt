package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The market list filter, moved out of MarketViewModel.filteredAssets unchanged. */
class MarketAssetFilterTest {

    private val usd = asset("USD", "دلار", "US Dollar", AssetCategory.FIAT)
    private val eur = asset("EUR", "یورو", "Euro", AssetCategory.FIAT)
    private val btc = asset("BTC", "بیت‌کوین", "Bitcoin", AssetCategory.CRYPTO)
    private val brent = asset("BRENT", "برنت", "Brent", AssetCategory.OIL, price = 0.0, freshness = DataFreshness.UNAVAILABLE)
    private val ready = MarketUiState.Ready(assets = listOf(usd, eur, btc, brent), lastUpdatedMillis = 1L)
    private val prefs = AppPreferences(pinnedIds = setOf("BTC"))

    private fun ids(state: MarketUiState, prefs: AppPreferences, category: AssetCategory, query: String = "") =
        MarketAssetFilter.filter(state, prefs, category, query).map { it.id }

    @Test
    fun `nothing is listed until the market is ready`() {
        assertTrue(MarketAssetFilter.filter(MarketUiState.Loading, prefs, AssetCategory.ALL, "").isEmpty())
        assertTrue(MarketAssetFilter.filter(MarketUiState.Error("x"), prefs, AssetCategory.ALL, "").isEmpty())
    }

    @Test
    fun `ALL lists everything with pinned assets first, keeping the list order otherwise`() {
        assertEquals(listOf("BTC", "USD", "EUR", "BRENT"), ids(ready, prefs, AssetCategory.ALL))
    }

    @Test
    fun `a category and the pinned tab list only their assets`() {
        assertEquals(listOf("USD", "EUR"), ids(ready, prefs, AssetCategory.FIAT))
        assertEquals(listOf("BTC"), ids(ready, prefs, AssetCategory.PINNED))
    }

    @Test
    fun `the query matches Persian and English names, symbol and id, ignoring case and spaces`() {
        assertEquals(listOf("EUR"), ids(ready, prefs, AssetCategory.ALL, "  euro "))
        assertEquals(listOf("USD"), ids(ready, prefs, AssetCategory.ALL, "دلار"))
        assertEquals(listOf("BTC"), ids(ready, prefs, AssetCategory.ALL, "btc"))
    }

    @Test
    fun `unpriced categories hide from ALL only when the setting is on and nobody is searching`() {
        val hiding = prefs.copy(hideUnpricedCategories = true)
        assertEquals(listOf("BTC", "USD", "EUR"), ids(ready, hiding, AssetCategory.ALL))
        assertEquals("a search still finds it", listOf("BRENT"), ids(ready, hiding, AssetCategory.ALL, "brent"))
        assertEquals("its own tab still lists it", listOf("BRENT"), ids(ready, hiding, AssetCategory.OIL))
    }

    private fun asset(
        id: String,
        nameFa: String,
        nameEn: String,
        category: AssetCategory,
        price: Double = 100.0,
        freshness: DataFreshness = DataFreshness.LIVE
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = nameFa,
        nameEn = nameEn,
        category = category,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = price,
        freshness = freshness,
        updatedAtMillis = 1L
    )
}
