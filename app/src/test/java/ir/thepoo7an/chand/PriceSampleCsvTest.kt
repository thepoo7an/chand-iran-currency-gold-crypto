package ir.thepoo7an.chand

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.PriceSample
import ir.thepoo7an.chand.data.PriceSampleCsv
import ir.thepoo7an.chand.data.PriceSampleCsvExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The CSV is the only way these recorded prices leave the app, so its shape is pinned: stable ordering, real
 * timestamps only, and no invented rows. The exporter is checked against a real (Robolectric) cache directory,
 * because "the file was written where the FileProvider can read it" is half of the feature.
 */
@RunWith(RobolectricTestRunner::class)
class PriceSampleCsvTest {

    @Test
    fun `an empty store produces only the header`() {
        assertEquals(PriceSampleCsv.HEADER + "\n", PriceSampleCsv.encode(emptyMap()))
    }

    @Test
    fun `rows are sorted by asset id and then by time, with UTC timestamps`() {
        val csv = PriceSampleCsv.encode(
            mapOf(
                "USD" to listOf(PriceSample(1_700_000_120L, 100_000.0), PriceSample(1_700_000_000L, 99_000.0)),
                "BTC" to listOf(PriceSample(1_700_000_000L, 4_000_000_000.0))
            )
        )
        val lines = csv.trim().lines()
        assertEquals(PriceSampleCsv.HEADER, lines[0])
        assertEquals("BTC,1700000000,2023-11-14T22:13:20Z,4.0E9", lines[1])
        assertEquals("USD,1700000000,2023-11-14T22:13:20Z,99000.0", lines[2])
        assertEquals("USD,1700000120,2023-11-14T22:15:20Z,100000.0", lines[3])
    }

    @Test
    fun `rows the store would never accept are skipped`() {
        val csv = PriceSampleCsv.encode(
            mapOf(
                "USD" to listOf(
                    PriceSample(0L, 100_000.0),
                    PriceSample(1_700_000_000L, Double.NaN),
                    PriceSample(1_700_000_060L, 0.0),
                    PriceSample(1_700_000_120L, -5.0),
                    PriceSample(1_700_000_180L, 110_000.0)
                )
            )
        )
        val lines = csv.trim().lines()
        assertEquals(2, lines.size)
        assertEquals("USD,1700000180,2023-11-14T22:16:20Z,110000.0", lines[1])
    }

    @Test
    fun `an asset id with a comma or a quote stays inside its column`() {
        val csv = PriceSampleCsv.encode(
            mapOf(
                "A,B" to listOf(PriceSample(1_700_000_000L, 1.0)),
                "Q\"T" to listOf(PriceSample(1_700_000_000L, 2.0))
            )
        )
        val lines = csv.trim().lines()
        assertEquals("\"A,B\",1700000000,2023-11-14T22:13:20Z,1.0", lines[1])
        assertEquals("\"Q\"\"T\",1700000000,2023-11-14T22:13:20Z,2.0", lines[2])
    }

    @Test
    fun `the file name is UTC and sorts by time`() {
        assertEquals("price-samples-19700101-0000Z.csv", PriceSampleCsvExporter.fileName(0L))
        assertEquals("price-samples-20231114-2213Z.csv", PriceSampleCsvExporter.fileName(1_700_000_000_000L))
    }

    @Test
    fun `nothing usable means no file rather than a header-only export`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val onlyBadRows = mapOf("USD" to listOf(PriceSample(0L, 1.0), PriceSample(1L, Double.NaN)))
        assertNull(PriceSampleCsvExporter.export(context, emptyMap(), nowMillis = 0L))
        assertNull(PriceSampleCsvExporter.export(context, onlyBadRows, nowMillis = 0L))
    }

    @Test
    fun `the exporter writes the CSV into the shared cache directory`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val samples = mapOf("USD" to listOf(PriceSample(1_700_000_000L, 99_500.0)))
        val file = PriceSampleCsvExporter.export(context, samples, nowMillis = 1_700_000_000_000L)
        assertNotNull(file)
        assertEquals("price-samples-20231114-2213Z.csv", file?.name)
        // The only directory the diagnostics FileProvider exposes; a file outside it could not be shared.
        assertEquals("traffic-reports", file?.parentFile?.name)
        val text = file?.readText().orEmpty()
        assertTrue(text.startsWith(PriceSampleCsv.HEADER + "\n"))
        assertTrue(text.contains("USD,1700000000,2023-11-14T22:13:20Z,99500.0"))
    }
}
