package ir.thepoo7an.chand

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.share.PriceCardSharer
import ir.thepoo7an.chand.share.ShareCardBuilder
import ir.thepoo7an.chand.share.ShareCardContent
import ir.thepoo7an.chand.share.ShareCardPalette
import ir.thepoo7an.chand.share.ShareCardRenderer
import ir.thepoo7an.chand.share.ShareImageFileProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The price card renders into a real, non-empty 1080 px bitmap and is shared through the share-only provider. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareCardRenderingRobolectricTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val now = 1_796_553_900_000L // 2026-12-06 14:15 Tehran

    private fun asset(id: String, price: Double, freshness: DataFreshness, ageMinutes: Long, source: String) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = "دارایی $id",
        nameEn = "Asset $id",
        category = AssetCategory.FIAT,
        badgeText = id,
        accentHex = 0xFF2563EB,
        priceToman = price,
        change24hToman = -350.0,
        change24hPercent = -0.4,
        sourceLabel = source,
        updatedAtMillis = now - ageMinutes * 60_000L,
        fetchedAtMillis = now - ageMinutes * 60_000L,
        freshness = freshness
    )

    private fun content(language: AppLanguage, palette: ShareCardPalette): ShareCardContent = ShareCardBuilder.build(
        assets = listOf(
            asset("USD", 104_250.0, DataFreshness.LIVE, 1, "Calculated Median (Wallex+Bitpin+Nobitex)"),
            asset("EUR", 121_300.0, DataFreshness.LIVE, 4, "USD × Global FX"),
            asset("GOLD_18K", 9_850_000.0, DataFreshness.CACHED, 200, "PAXG (Nobitex) + USD")
        ),
        language = language,
        usePersianDigits = language == AppLanguage.FA,
        nowMillis = now,
        palette = palette,
        githubRepository = "thepoo7an/chand-iran-currency-gold-crypto",
        showRepositoryHint = true
    )

    private fun distinctFromBackground(bitmap: Bitmap): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val background = pixels[0]
        return pixels.count { it != background }
    }

    @Test
    fun `Persian AMOLED card renders a non-empty 1080 px bitmap`() {
        val bitmap = ShareCardRenderer.render(context, content(AppLanguage.FA, ShareCardPalette.AMOLED))
        assertEquals(ShareCardRenderer.WIDTH_PX, bitmap.width)
        assertTrue("height was ${bitmap.height}", bitmap.height in 700..4000)
        val drawn = distinctFromBackground(bitmap)
        assertTrue("only $drawn pixels differ from the background", drawn > bitmap.width * bitmap.height / 100)
    }

    @Test
    fun `English light card renders too`() {
        val bitmap = ShareCardRenderer.render(context, content(AppLanguage.EN, ShareCardPalette.LIGHT))
        assertEquals(ShareCardRenderer.WIDTH_PX, bitmap.width)
        assertTrue(distinctFromBackground(bitmap) > bitmap.width * bitmap.height / 100)
    }

    @Test
    fun `card is written as PNG and shared through the share-only provider`() {
        val bitmap = ShareCardRenderer.render(context, content(AppLanguage.FA, ShareCardPalette.DARK))
        val file = PriceCardSharer.writePng(context, bitmap)
        assertTrue(file.length() > 0L)
        assertEquals("share", file.parentFile?.name)
        assertNotNull(BitmapFactory.decodeFile(file.absolutePath))

        val uri: Uri = PriceCardSharer.contentUri(context, file)
        assertEquals("content", uri.scheme)
        assertEquals(ShareImageFileProvider.authority(context.packageName), uri.authority)

        val chooser = PriceCardSharer.chooserIntent(uri, "title", "caption")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        @Suppress("DEPRECATION")
        assertEquals(uri, send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }
}
