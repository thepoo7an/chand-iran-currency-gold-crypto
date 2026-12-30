package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The converter state and actions moved out of MarketViewModel. Everything here runs on the test scheduler:
 * the controller only reads the market state, so no repository or Android framework is involved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MarketConverterControllerTest {

    private val toman = MarketViewModel.TOMAN_ASSET_ID
    private val market = MutableStateFlow<MarketUiState>(MarketUiState.Loading)

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
    }

    /**
     * The controller gets its own scope on the test scheduler (not `backgroundScope`, whose tasks
     * `advanceUntilIdle` does not wait for), so every step below runs its collectors deterministically.
     */
    private fun TestScope.controller(): MarketConverterController {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        scopes += scope
        return MarketConverterController(scope = scope, uiState = market).also { it.observeSelection() }
    }

    @Test
    fun `starts on dollar to toman with 100 and passes the saved pair through while loading`() = runTest {
        val converter = controller()
        advanceUntilIdle()

        assertEquals("USD", converter.fromAssetId.value)
        assertEquals(toman, converter.toAssetId.value)
        assertEquals("100", converter.converterInput.value)
        assertEquals(ConverterAssetIds("USD", toman), converter.converterAssetIds.value)
    }

    @Test
    fun `choosing the other side's asset swaps the two sides`() = runTest {
        val converter = controller()
        market.value = ready(listOf(asset("USD"), asset("EUR")))
        advanceUntilIdle()

        converter.setFromAsset(toman)
        assertEquals(toman, converter.fromAssetId.value)
        assertEquals("USD", converter.toAssetId.value)

        converter.setToAsset(toman)
        assertEquals("USD", converter.fromAssetId.value)
        assertEquals(toman, converter.toAssetId.value)

        converter.setToAsset("EUR")
        assertEquals("USD", converter.fromAssetId.value)
        assertEquals("EUR", converter.toAssetId.value)

        converter.swapAssets()
        assertEquals("EUR", converter.fromAssetId.value)
        assertEquals("USD", converter.toAssetId.value)
    }

    @Test
    fun `preparing for an asset converts one unit of it into toman`() = runTest {
        val converter = controller()

        converter.prepareForAsset("BTC")

        assertEquals("BTC", converter.fromAssetId.value)
        assertEquals(toman, converter.toAssetId.value)
        assertEquals("1", converter.converterInput.value)
    }

    @Test
    fun `presets and keypad edit the typed amount`() = runTest {
        val converter = controller()

        converter.setPreset("250")
        assertEquals("250", converter.converterInput.value)
        converter.onKeypadPress("5")
        assertEquals("2505", converter.converterInput.value)
        converter.onKeypadPress("not a key")
        assertEquals("2505", converter.converterInput.value)
        converter.onKeypadPress("C")
        assertEquals("0", converter.converterInput.value)
    }

    @Test
    fun `a saved side that is no longer priced is rewritten only once the prices settle`() = runTest {
        val converter = controller()

        // Mid-refresh: the shown pair already resolves, but the saved ids are left alone.
        market.value = ready(listOf(asset("EUR"), asset("BTC")), isRefreshing = true)
        advanceUntilIdle()
        assertEquals(ConverterAssetIds("EUR", toman), converter.converterAssetIds.value)
        assertEquals("USD", converter.fromAssetId.value)

        market.value = ready(listOf(asset("EUR"), asset("BTC")), isRefreshing = false)
        advanceUntilIdle()
        assertEquals("EUR", converter.fromAssetId.value)
        assertEquals(toman, converter.toAssetId.value)
    }

    private fun ready(assets: List<MarketAsset>, isRefreshing: Boolean = false) =
        MarketUiState.Ready(assets = assets, lastUpdatedMillis = 1L, isRefreshing = isRefreshing)

    private fun asset(id: String) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = AssetCategory.FIAT,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = 100.0,
        freshness = DataFreshness.LIVE,
        updatedAtMillis = 1L
    )
}
