package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteExtraAsset
import ir.thepoo7an.chand.network.AssetCatalog
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.UserCurrencyRegistry
import ir.thepoo7an.chand.network.UserFiatCatalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserFiatCatalogTest {

    private val sample = """
        [
          {"code":"ALL","nameFa":"لک آلبانی","nameEn":"Albanian Lek","symbol":"ALL","flag":"🇦🇱"},
          {"code":"azn","nameFa":"منات","nameEn":"Azerbaijani Manat","symbol":"AZN","flag":"🇦🇿"},
          {"code":"ALL","nameFa":"duplicate","nameEn":"dup","symbol":"ALL","flag":"x"},
          {"code":"bad code","nameFa":"x","nameEn":"x","symbol":"x","flag":"x"},
          {"nameFa":"no code"}
        ]
    """.trimIndent()

    @After
    fun reset() {
        UserFiatCatalog.install(emptyList())
        UserCurrencyRegistry.setCodes(emptySet())
        UserCurrencyRegistry.setPricedCodes(emptySet())
    }

    @Test
    fun parseKeepsValidUniqueRowsAndUppercasesCodes() {
        val rows = UserFiatCatalog.parse(sample)
        assertEquals(listOf("ALL", "AZN"), rows.map { it.code })
        assertEquals("Azerbaijani Manat", rows[1].nameEn)
    }

    @Test
    fun malformedJsonGivesAnEmptyCatalogNotAnException() {
        assertTrue(UserFiatCatalog.parse("not json").isEmpty())
    }

    @Test
    fun bundledCatalogExcludesBuiltInsAndUsdAndIran() {
        val json = java.io.File("src/main/res/raw/fiat_catalog.json").readText()
        val codes = UserFiatCatalog.parse(json).map { it.code }.toSet()
        assertTrue(codes.size > 100)
        assertFalse(codes.any { it in MarketPriceMapper.SUPPORTED_FIATS.map { f -> f.id } })
        assertFalse("USD" in codes)
        assertFalse("IRR" in codes)
    }

    @Test
    fun cleanDropsBuiltInsUnknownCodesAndCapsTheList() {
        UserFiatCatalog.install(UserFiatCatalog.parse(sample))
        val cleaned = UserCurrencyRegistry.clean(setOf("azn", "EUR", "USD", "ZZZ", " all "))
        assertEquals(setOf("AZN", "ALL"), cleaned)
    }

    @Test
    fun withUserFiatsAddsFiatExtrasOnlyWhenChosen() {
        UserFiatCatalog.install(UserFiatCatalog.parse(sample))
        val base = RemoteAppConfig()
        assertEquals(base, UserCurrencyRegistry.withUserFiats(base))

        UserCurrencyRegistry.setCodes(setOf("AZN"))
        val withAzn = UserCurrencyRegistry.withUserFiats(base)
        val extra = withAzn.extraAssets.single()
        assertEquals("AZN", extra.id)
        assertEquals(AssetCategory.FIAT, extra.category)
        assertEquals("AZN", extra.fxCode)
        assertTrue(AssetCatalog.fiats(withAzn).any { it.id == "AZN" && it.fxCode == "AZN" })
    }

    @Test
    fun withUserFiatsDoesNotDuplicateAnExistingExtra() {
        UserFiatCatalog.install(UserFiatCatalog.parse(sample))
        UserCurrencyRegistry.setCodes(setOf("AZN"))
        val cfg = RemoteAppConfig(
            extraAssets = listOf(
                RemoteExtraAsset(id = "AZN", symbol = "AZN", nameFa = "f", nameEn = "e", category = AssetCategory.FIAT)
            )
        )
        assertEquals(1, UserCurrencyRegistry.withUserFiats(cfg).extraAssets.size)
    }

    @Test
    fun pricedCodesKeepOnlyCatalogCodesTheTablePrices() {
        UserFiatCatalog.install(UserFiatCatalog.parse(sample))
        // EUR is a built-in (not in the catalog), ZZZ is not in the catalog, USD is not in the catalog either.
        UserCurrencyRegistry.setPricedCodes(setOf("AZN", "EUR", "ZZZ", "usd"))
        assertEquals(setOf("AZN"), UserCurrencyRegistry.pricedCodes())
    }

    @Test
    fun unknownCodeHasNoCatalogRow() {
        UserFiatCatalog.install(UserFiatCatalog.parse(sample))
        assertNull(UserFiatCatalog.find("ZZZ"))
    }
}
