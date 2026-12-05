package ir.thepoo7an.chand

import ir.thepoo7an.chand.ui.viewmodel.ConverterAssetIds
import ir.thepoo7an.chand.ui.viewmodel.ConverterAssetResolver
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConverterAssetResolverTest {

    private val irt = MarketViewModel.TOMAN_ASSET_ID

    @Test
    fun `nothing usable yet keeps the saved choice untouched`() {
        assertNull(ConverterAssetResolver.resolve("USD", irt, emptyList()))
    }

    @Test
    fun `valid saved pair is returned as is`() {
        assertEquals(
            ConverterAssetIds("USD", irt),
            ConverterAssetResolver.resolve("USD", irt, listOf("USD", "EUR"))
        )
        assertEquals(
            ConverterAssetIds(irt, "BTC"),
            ConverterAssetResolver.resolve(irt, "BTC", listOf("USD", "BTC"))
        )
    }

    @Test
    fun `missing from falls back to the first usable asset that is not the to side`() {
        assertEquals(
            ConverterAssetIds("EUR", irt),
            ConverterAssetResolver.resolve("GONE", irt, listOf("EUR", "BTC"))
        )
        assertEquals(
            ConverterAssetIds("USD", "BTC"),
            ConverterAssetResolver.resolve("GONE", "BTC", listOf("BTC", "USD"))
        )
    }

    @Test
    fun `missing to falls back to Toman, or to another asset when from is Toman`() {
        assertEquals(
            ConverterAssetIds("USD", irt),
            ConverterAssetResolver.resolve("USD", "GONE", listOf("USD"))
        )
        assertEquals(
            ConverterAssetIds(irt, "USD"),
            ConverterAssetResolver.resolve(irt, "GONE", listOf("USD", "EUR"))
        )
    }

    @Test
    fun `both sides missing with a single usable asset never yields the same id twice`() {
        assertEquals(
            ConverterAssetIds("USD", irt),
            ConverterAssetResolver.resolve("GONE1", "GONE2", listOf("USD"))
        )
        assertEquals(
            ConverterAssetIds(irt, "USD"),
            ConverterAssetResolver.resolve("GONE", "USD", listOf("USD"))
        )
    }

    @Test
    fun `resolution is idempotent so the screen and the view model always agree`() {
        val usable = listOf("EUR", "BTC")
        val once = ConverterAssetResolver.resolve("GONE", "ALSO_GONE", usable)!!
        assertEquals(once, ConverterAssetResolver.resolve(once.fromId, once.toId, usable))
    }
}
