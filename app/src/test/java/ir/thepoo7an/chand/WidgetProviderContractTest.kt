package ir.thepoo7an.chand

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the widget declarations that no compiler and no behavioural test can check: the shape of every
 * `appwidget-provider` XML, the exact set of exported components, and the agreement between the code
 * that repaints widgets ([ir.thepoo7an.chand.widget.WidgetBindings]), the manifest, and the configure
 * activity's profile table.
 *
 * Why this exists: these are declarations that only matter at runtime. A missing `android:minResizeWidth`,
 * a dropped `resizeMode`, or an `android:exported="true"` copied onto a receiver would all ship silently -
 * and on One UI Home, which sizes widgets from `minWidth`/`minHeight` in its own grid instead of honouring
 * `targetCell*`, those declarations are exactly what decides whether a widget appears at the intended size
 * and whether it can be resized at all.
 *
 * Deliberately textual: it reads the same files a reviewer would, so it needs no Android runtime and
 * cannot be fooled by a class that loads but declares nothing.
 */
class WidgetProviderContractTest {

    private val mainDir: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val manifest: String = File(mainDir, "AndroidManifest.xml").readText()
    private val widgetPackageDir: File = File(
        mainDir,
        "java/ir/thepoo7an/chand/widget"
    )

    /** The `<receiver …>…</receiver>` blocks that declare an `appwidget-provider` meta-data. */
    private fun widgetProviderBlocks(): List<String> =
        Regex("<receiver\\b.*?</receiver>", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(manifest)
            .map { it.value }
            .filter { it.contains("android.appwidget.provider") }
            .toList()

    private fun receiverNameOf(block: String): String? =
        Regex("android:name=\"\\.widget\\.([A-Za-z0-9_]+)\"").find(block)?.groupValues?.get(1)

    private fun widgetInfoFiles(): List<File> =
        File(mainDir, "res/xml").listFiles()
            .orEmpty()
            .filter { it.name.startsWith("chand_widget") && it.name.endsWith("_info.xml") }
            .sortedBy { it.name }

    private fun infoFileOf(block: String): File? =
        Regex("android:resource=\"@xml/([A-Za-z0-9_]+)\"").find(block)
            ?.groupValues?.get(1)
            ?.let { File(mainDir, "res/xml/$it.xml") }

    private fun configureActivitySource(): String =
        File(widgetPackageDir, "WidgetConfigureActivity.kt").readText()

    private fun bindingsSource(): String = File(widgetPackageDir, "WidgetBindings.kt").readText()

    // 1. One widget = one receiver + one binding + one profile. Adding one must move all three.
    @Test
    fun `the manifest, the repaint bindings and the configure profiles agree on the widget inventory`() {
        val providers = widgetProviderBlocks().mapNotNull { receiverNameOf(it) }
        assertEquals("seven widgets: five standard sizes plus the two full-width ones", 7, providers.size)
        assertEquals("no receiver is declared twice", providers.size, providers.toSet().size)

        val bindings = bindingsSource()
        val configure = configureActivitySource()
        providers.forEach { receiver ->
            assertTrue(
                "$receiver is registered in WidgetBindings.all",
                bindings.contains("    WidgetBinding(\n        $receiver::class.java,")
            )
            assertTrue(
                "$receiver has a profile in WidgetConfigureActivity.resolveProfile",
                configure.contains("$receiver::class.java.name -> WidgetConfigureProfile(")
            )
        }
    }

    // 2. The full-width providers are what Samsung-style launchers place, so their footprint is pinned.
    @Test
    fun `the full-width providers declare a five-cell footprint with an explicit resize floor`() {
        val row = File(mainDir, "res/xml/chand_widget_samsung_row_info.xml").readText()
        val panel = File(mainDir, "res/xml/chand_widget_samsung_panel_info.xml").readText()
        listOf("row" to row, "panel" to panel).forEach { (name, xml) ->
            assertTrue("$name: five cells wide", xml.contains("android:targetCellWidth=\"5\""))
            assertTrue("$name: five cells of width in dp", xml.contains("android:minWidth=\"320dp\""))
            assertTrue("$name: resizable both ways", xml.contains("android:resizeMode=\"horizontal|vertical\""))
            assertTrue("$name: explicit resize floor", xml.contains("android:minResizeWidth="))
            assertTrue("$name: configure activity declared", xml.contains("WidgetConfigureActivity"))
            assertTrue("$name: reconfigurable from the home screen", xml.contains("reconfigurable"))
        }
        assertTrue("the row is one cell tall", row.contains("android:targetCellHeight=\"1\""))
        assertTrue("the panel is two cells tall", panel.contains("android:targetCellHeight=\"2\""))
    }

    // 3. Every provider: not exported, resizable, configurable, and pointing at a file that exists.
    @Test
    fun `every widget provider is unexported, resizable and points at a real info file`() {
        val blocks = widgetProviderBlocks()
        val infoNames = widgetInfoFiles().map { it.name }.toSet()
        assertTrue("widget providers are declared", blocks.isNotEmpty())
        blocks.forEach { block ->
            val receiver = receiverNameOf(block)
            assertNotNull("receiver name parsed in: $block", receiver)
            assertTrue("$receiver is explicitly not exported", block.contains("android:exported=\"false\""))
            assertFalse("$receiver must not be exported", block.contains("android:exported=\"true\""))

            val info = infoFileOf(block)
            assertNotNull("$receiver points at an info file", info)
            if (info == null) return@forEach
            assertTrue("${info.name} exists", infoNames.contains(info.name))

            val xml = info.readText()
            assertTrue("${info.name} is resizable", xml.contains("android:resizeMode=\"horizontal|vertical\""))
            assertTrue("${info.name} has a resize floor", xml.contains("android:minResizeWidth="))
            assertTrue("${info.name} has a vertical resize floor", xml.contains("android:minResizeHeight="))
            assertTrue("${info.name} can be configured", xml.contains("WidgetConfigureActivity"))
            // A missing update period makes some launchers request updates far too often; 30 min is the floor.
            assertTrue("${info.name} states its update period", xml.contains("android:updatePeriodMillis=\"1800000\""))
            // One UI Home reads the category to decide where the widget may be placed.
            assertTrue("${info.name} declares a widget category", xml.contains("android:widgetCategory="))
        }
        assertEquals("one info file per provider, no orphans", blocks.size, infoNames.size)
    }

    // 4. The exported surface stays exactly two components; the configure activity is one of them on purpose.
    @Test
    fun `only the launcher entry point and the widget configure activity are exported`() {
        val exported = Regex(
            "<(activity|receiver|service|provider)\\b[^>]*android:exported=\"true\"",
            setOf(RegexOption.DOT_MATCHES_ALL)
        ).findAll(manifest)
            .map { match -> Regex("android:name=\"([^\"]+)\"").find(match.value)?.groupValues?.get(1) }
            .toList()
        assertEquals(
            "the exported components are MainActivity and the widget configure activity, nothing else",
            listOf(".MainActivity", ".widget.WidgetConfigureActivity"),
            exported
        )
        // Restated here because these flags live a few lines from the exported ones and are equally
        // invisible in review.
        assertFalse("no cleartext traffic flag", manifest.contains("usesCleartextTraffic"))
        assertFalse("no debuggable flag", manifest.contains("android:debuggable"))
    }

    // 5. The configure activity must not trust the caller: the widget id is resolved from the platform.
    @Test
    fun `the configure activity resolves ownership from AppWidgetManager instead of an intent extra`() {
        val source = configureActivitySource()
        assertTrue("the platform is asked which widget this is", source.contains("getAppWidgetInfo(appWidgetId)"))
        assertTrue("only providers this app ships are accepted", source.contains("WidgetBindings.all.any"))
        assertFalse("no receiver class is read from the intent", source.contains("EXTRA_RECEIVER_CLASS"))
        assertFalse("no receiver class is read from the intent", source.contains("getStringExtra"))
        assertTrue("an unknown id finishes without writing", source.contains("if (receiverClassName == null)"))
    }
}
