package ir.thepoo7an.chand

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.widget.ChandCompact2x1WidgetReceiver
import ir.thepoo7an.chand.widget.ChandCryptoWidgetReceiver
import ir.thepoo7an.chand.widget.ChandLockScreenWidgetReceiver
import ir.thepoo7an.chand.widget.ChandSamsungPanelWidgetReceiver
import ir.thepoo7an.chand.widget.ChandSamsungWideRowWidgetReceiver
import ir.thepoo7an.chand.widget.ChandSingleWidgetReceiver
import ir.thepoo7an.chand.widget.ChandWidgetReceiver
import ir.thepoo7an.chand.widget.WidgetAssetSelection
import ir.thepoo7an.chand.widget.WidgetConfigureActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class WidgetInstanceConfigTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private fun asset(id: String, category: AssetCategory = AssetCategory.FIAT) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = category,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = 100_000.0
    )

    @Test
    fun `WidgetAssetSelection prioritizes custom instance IDs and falls back to global defaults`() {
        val assets = listOf(
            asset("USD"),
            asset("EUR"),
            asset("GOLD_18K", AssetCategory.GOLD),
            asset("USDT", AssetCategory.CRYPTO),
            asset("BTC", AssetCategory.CRYPTO),
            asset("ETH", AssetCategory.CRYPTO),
            asset("SOL", AssetCategory.CRYPTO)
        )
        val prefs = AppPreferences(widgetHeroAssetId = "USD")

        // Hero override vs global
        assertEquals("GOLD_18K", WidgetAssetSelection.hero(assets, prefs, listOf("GOLD_18K"))?.id)
        assertEquals("USD", WidgetAssetSelection.hero(assets, prefs, null)?.id)
        assertEquals("USD", WidgetAssetSelection.hero(assets, prefs, listOf("UNKNOWN_ID"))?.id)

        // Watchlist override vs fallback
        assertEquals(
            listOf("EUR", "BTC"),
            WidgetAssetSelection.watchlist(assets, prefs, max = 4, customAssetIds = listOf("EUR", "BTC", "EUR")).map { it.id }
        )

        // Crypto override vs default
        assertEquals(
            listOf("SOL", "USDT"),
            WidgetAssetSelection.crypto(assets, max = 3, customAssetIds = listOf("SOL", "USDT")).map { it.id }
        )

        // Ticker override
        assertEquals(
            listOf("GOLD_18K", "EUR"),
            WidgetAssetSelection.ticker(assets, prefs, max = 3, customAssetIds = listOf("GOLD_18K", "EUR")).map { it.id }
        )

        // Lock screen custom pair vs fallback
        val (lockHero, lockSecondary) = WidgetAssetSelection.lockScreen(
            assets,
            prefs,
            customAssetIds = listOf("GOLD_18K", "BTC", "EUR")
        )
        assertEquals("GOLD_18K", lockHero?.id)
        assertEquals(listOf("BTC", "EUR"), lockSecondary.map { it.id })
    }

    @Test
    fun `PreferencesRepository persists clears and prunes deleted per-widget asset configs`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = PreferenceDataStoreFactory.create { tmpDir.newFile("widget_prefs_${System.nanoTime()}.preferences_pb") }
        val repo = PreferencesRepository(context, dataStore)

        repo.setWidgetInstanceAssets(101, listOf("GOLD_18K", "GOLD_18K"))
        repo.setWidgetInstanceAssets(102, listOf("EUR", "GBP"))
        repo.setWidgetInstanceAssets(-1, listOf("USD"))

        val afterSet = repo.getPreferences().widgetInstanceAssets
        assertEquals(listOf("GOLD_18K"), afterSet[101])
        assertEquals(listOf("EUR", "GBP"), afterSet[102])
        assertFalse(afterSet.containsKey(-1))

        repo.removeDeletedWidgetIds(intArrayOf(101))
        val afterDelete = repo.getPreferences().widgetInstanceAssets
        assertFalse(afterDelete.containsKey(101))
        assertEquals(listOf("EUR", "GBP"), afterDelete[102])

        repo.clearWidgetInstanceAssets(102)
        assertTrue(repo.getPreferences().widgetInstanceAssets.isEmpty())
    }

    @Test
    fun `WidgetConfigureActivity resolves distinct max selection and crypto filter per receiver`() {
        val single = WidgetConfigureActivity.resolveProfile(ChandSingleWidgetReceiver::class.java.name)
        assertEquals(1, single.maxSelection)
        assertFalse(single.cryptoOnly)

        val ticker = WidgetConfigureActivity.resolveProfile(ChandCompact2x1WidgetReceiver::class.java.name)
        assertEquals(3, ticker.maxSelection)

        val crypto = WidgetConfigureActivity.resolveProfile(ChandCryptoWidgetReceiver::class.java.name)
        assertEquals(4, crypto.maxSelection)
        assertTrue(crypto.cryptoOnly)

        val lock = WidgetConfigureActivity.resolveProfile(ChandLockScreenWidgetReceiver::class.java.name)
        assertEquals(3, lock.maxSelection)

        val wide = WidgetConfigureActivity.resolveProfile(ChandWidgetReceiver::class.java.name)
        assertEquals(8, wide.maxSelection)

        // The full-width pair: a row of three and a panel of six, neither restricted to crypto.
        val samsungRow = WidgetConfigureActivity.resolveProfile(ChandSamsungWideRowWidgetReceiver::class.java.name)
        assertEquals(3, samsungRow.maxSelection)
        assertFalse(samsungRow.cryptoOnly)

        val samsungPanel = WidgetConfigureActivity.resolveProfile(ChandSamsungPanelWidgetReceiver::class.java.name)
        assertEquals(6, samsungPanel.maxSelection)
        assertFalse(samsungPanel.cryptoOnly)

        // An unknown provider is not the watchlist profile any more: it gets the narrowest one.
        val unknown = WidgetConfigureActivity.resolveProfile("ir.thepoo7an.chand.widget.NotAWidget")
        assertEquals(1, unknown.maxSelection)
        assertEquals(1, WidgetConfigureActivity.resolveProfile(null).maxSelection)
    }

    @Test
    fun `BaseChandWidgetReceiver onDeleted cleans up per-widget preferences asynchronously`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)
        repo.setWidgetInstanceAssets(777, listOf("BTC"))
        repo.setWidgetInstanceAssets(778, listOf("ETH"))
        assertEquals(listOf("BTC"), repo.getPreferences().widgetInstanceAssets[777])

        ChandSingleWidgetReceiver().onDeleted(context, intArrayOf(777))

        withTimeout(5_000L) {
            while (repo.getPreferences().widgetInstanceAssets.containsKey(777)) {
                delay(50L)
            }
        }
        assertFalse(repo.getPreferences().widgetInstanceAssets.containsKey(777))
        assertEquals(listOf("ETH"), repo.getPreferences().widgetInstanceAssets[778])
        repo.clearWidgetInstanceAssets(778)
    }
}
