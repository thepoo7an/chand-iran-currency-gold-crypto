package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.PORTFOLIO_DATASTORE_NAME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pins what Android backup may copy. Rules select whole files, so the sensitive portfolio lives in its own
 * DataStore file, and these rules decide where that file may go:
 * - cloud backup (Google Drive): settings only, never the portfolio;
 * - device-to-device transfer: settings and the portfolio;
 * - Android 7.0–8.1 (no `requireFlags`): settings only;
 * - Android 9–11: the portfolio only with `requireFlags="deviceToDeviceTransfer"`.
 */
class BackupRulesTest {

    private val settingsPath = "datastore/chand_prefs.preferences_pb"
    private val portfolioPath = "datastore/$PORTFOLIO_DATASTORE_NAME.preferences_pb"

    private val resRoot: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private data class Rule(val tag: String, val domain: String, val path: String, val requireFlags: String)

    private fun rules(file: File, section: String? = null): List<Rule> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val root = factory.newDocumentBuilder().parse(file).documentElement
        val scope: Element = if (section == null) {
            root
        } else {
            val nodes = root.getElementsByTagName(section)
            assertEquals("exactly one <$section> in ${file.name}", 1, nodes.length)
            nodes.item(0) as Element
        }
        val out = mutableListOf<Rule>()
        for (tag in listOf("include", "exclude")) {
            val nodes = scope.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as Element
                out += Rule(tag, e.getAttribute("domain"), e.getAttribute("path"), e.getAttribute("requireFlags"))
            }
        }
        return out
    }

    private fun List<Rule>.includes(path: String) = any { it.tag == "include" && it.domain == "file" && it.path == path }

    /** True when a rule would sweep the portfolio file in through a parent directory. */
    private fun List<Rule>.includesByDirectory(path: String) = any {
        it.tag == "include" && it.domain == "file" && it.path != path &&
            (it.path == "." || it.path == "./" || path.startsWith(it.path.trimEnd('/') + "/"))
    }

    @Test
    fun `cloud backup carries the settings but never the portfolio`() {
        val cloud = rules(File(resRoot, "xml/data_extraction_rules.xml"), "cloud-backup")
        assertTrue(cloud.includes(settingsPath))
        assertFalse("portfolio must not go to cloud backup", cloud.includes(portfolioPath))
        assertFalse("no directory include may sweep the portfolio in", cloud.includesByDirectory(portfolioPath))
        assertFalse("an empty rule set would mean 'back up everything'", cloud.none { it.tag == "include" })
    }

    @Test
    fun `device-to-device transfer carries settings and the portfolio`() {
        val transfer = rules(File(resRoot, "xml/data_extraction_rules.xml"), "device-transfer")
        assertTrue(transfer.includes(settingsPath))
        assertTrue(transfer.includes(portfolioPath))
    }

    @Test
    fun `Android 7 to 8_1 rules back up settings and leave the portfolio out`() {
        val legacy = rules(File(resRoot, "xml/backup_rules.xml"))
        assertTrue(legacy.includes(settingsPath))
        assertFalse(legacy.includes(portfolioPath))
        assertFalse(legacy.includesByDirectory(portfolioPath))
        assertTrue("requireFlags does not exist before API 28", legacy.all { it.requireFlags.isEmpty() })
    }

    @Test
    fun `Android 9 to 11 rules include the portfolio only for device-to-device transfer`() {
        val v28 = rules(File(resRoot, "xml-v28/backup_rules.xml"))
        assertTrue(v28.includes(settingsPath))
        assertFalse(v28.includesByDirectory(portfolioPath))
        val portfolioRules = v28.filter { it.path == portfolioPath }
        assertEquals(1, portfolioRules.size)
        assertEquals("deviceToDeviceTransfer", portfolioRules.single().requireFlags)
    }
}
