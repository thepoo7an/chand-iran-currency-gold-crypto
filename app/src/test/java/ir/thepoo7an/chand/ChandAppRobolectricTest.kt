package ir.thepoo7an.chand

import android.content.Context
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket

/**
 * Single true cold-start smoke test running the real [ChandApplication] and [MainActivity].
 *
 * Kept intentionally to this one test method: every other test that used to live here now runs
 * hermetically under [HermeticTestApplication] in [AppIdentityAndUpdateTest] and
 * [ChandThemeDirectionTest], so the real startup pipeline runs once per suite instead of nine times.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = ChandApplication::class)
class ChandAppRobolectricTest {

    /**
     * The real startup refreshes the market, syncs the live config and checks for updates, all against the
     * real providers and GitHub. On a CI runner that meant live HTTP calls (with their 25-45 s timeouts and
     * retries) still running on `Dispatchers.IO` while this test - and the classes after it in the same
     * worker - carried on, which is the one place in the suite that depended on the outside network.
     *
     * For this class only, every outgoing HTTP(S) request is routed to a local port nobody listens on, so
     * each call is refused at once and the app takes its ordinary offline path. Nothing in the app changes;
     * the previous proxy settings are restored after the class.
     */
    companion object {
        private val PROXY_PROPERTIES = listOf("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort")
        private val savedProxyProperties = mutableMapOf<String, String?>()

        @JvmStatic
        @BeforeClass
        fun routeNetworkToAClosedLocalPort() {
            val closedPort = ServerSocket(0).use { it.localPort }
            PROXY_PROPERTIES.forEach { savedProxyProperties[it] = System.getProperty(it) }
            System.setProperty("http.proxyHost", "127.0.0.1")
            System.setProperty("http.proxyPort", closedPort.toString())
            System.setProperty("https.proxyHost", "127.0.0.1")
            System.setProperty("https.proxyPort", closedPort.toString())
        }

        @JvmStatic
        @AfterClass
        fun restoreProxySettings() {
            PROXY_PROPERTIES.forEach { key ->
                val previous = savedProxyProperties[key]
                if (previous == null) System.clearProperty(key) else System.setProperty(key, previous)
            }
            savedProxyProperties.clear()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun tearDown() {
        // ChandApplication.onCreate starts the process-wide TrafficLedger writer; stop it so no
        // background IO loop outlives this cold-start smoke test.
        TrafficLedger.stop()
        // Startup also syncs the published live config into the app-level `chand_prefs` DataStore -
        // a process-wide singleton that outlives this test. Clear it so no later test (or a later
        // hydration) can pick up a config persisted here.
        runBlocking {
            runCatching {
                PreferencesRepository(ApplicationProvider.getApplicationContext<Context>())
                    .resetLiveConfig()
            }
        }
        LiveConfigRegistry.resetToDefault()
    }

    @Test
    fun `cold start launches ChandApplication and MainActivity cleanly in Persian RTL by default`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("header_title").assertExists()
        assertEquals("نرخ‌نما", FaStrings.appTitle)
        assertEquals("Nerkhnama", EnStrings.appTitle)
        composeRule.onNodeWithText(FaStrings.marketTab).assertExists()
        composeRule.onNodeWithText(FaStrings.converterTab).assertExists()

        // Quick-access Settings sits at the top-left trailing edge in RTL, strictly above the bottom dock.
        val titleBounds = composeRule.onNodeWithTag("header_title").getUnclippedBoundsInRoot()
        val watchlistBounds = composeRule.onNodeWithTag("dock_watchlist_button").getUnclippedBoundsInRoot()
        val settingsBounds = composeRule.onNodeWithTag("settings_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected top-left RTL settings ($settingsBounds) to the left of title ($titleBounds) and above dock ($watchlistBounds)",
            settingsBounds.left < titleBounds.left && settingsBounds.top < watchlistBounds.top
        )
    }
}
