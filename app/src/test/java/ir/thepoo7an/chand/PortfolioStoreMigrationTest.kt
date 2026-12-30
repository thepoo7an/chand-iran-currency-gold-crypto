package ir.thepoo7an.chand

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.LocalBackupCodec
import ir.thepoo7an.chand.data.LocalBackupQuietHours
import ir.thepoo7an.chand.data.MarketCacheRepository
import ir.thepoo7an.chand.data.PortfolioRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The portfolio used to live in `chand_prefs`, the file cloud backup carries. These tests pin the move to
 * its own store (`chand_portfolio`, excluded from cloud backup) and, above all, the upgrade path: holdings
 * an older build left in the settings store must arrive intact, exactly once, and never overwrite what the
 * new build already holds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class PortfolioStoreMigrationTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }
    private val scopes = mutableListOf<CoroutineScope>()
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** The key builds up to 1.10 used inside `chand_prefs`, and the one the new store uses. */
    private val holdingsKey = stringPreferencesKey("portfolio_holdings_json")
    private val themeKey = stringPreferencesKey("theme_mode")

    @After
    fun tearDown() {
        runBlocking { scopes.forEach { scope -> scope.coroutineContext[Job]?.cancelAndJoin() } }
        scopes.clear()
    }

    private fun store(name: String): DataStore<Preferences> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        return PreferenceDataStoreFactory.create(scope = scope) {
            tmpDir.newFile("${name}_${System.nanoTime()}.preferences_pb")
        }
    }

    private fun holding(id: String, assetId: String = "USD", quantity: Double = 10.0, price: Double? = 95_000.0) =
        PortfolioHolding(
            id = id,
            assetId = assetId,
            quantity = quantity,
            note = "",
            updatedAtMillis = 1_000L,
            averageBuyPriceToman = price
        )

    private fun repo(
        settings: DataStore<Preferences>,
        portfolio: DataStore<Preferences>
    ): PreferencesRepository = PreferencesRepository(
        context = context,
        settingsStore = settings,
        marketCacheRepository = MarketCacheRepository(context, dataStore = store("cache"), legacyStore = settings),
        portfolioRepository = PortfolioRepository(context, dataStore = portfolio, legacyStore = settings)
    )

    @Test
    fun `holdings left in the settings store by an older build are moved verbatim and the old key is removed`() =
        runBlocking {
            val settings = store("settings")
            val portfolio = store("portfolio")
            val legacy = listOf(holding("h1"), holding("h2", assetId = "GOLD_18K", quantity = 4.25, price = null))
            val legacyRaw = json.encodeToString(legacy)
            settings.edit {
                it[holdingsKey] = legacyRaw
                it[themeKey] = ThemeMode.DARK.name
            }

            val prefs = repo(settings, portfolio)

            assertEquals(legacy, prefs.getPortfolioHoldings())
            assertEquals("copied byte-for-byte", legacyRaw, portfolio.data.first()[holdingsKey])
            assertNull("the settings file no longer carries the portfolio", settings.data.first()[holdingsKey])
            assertEquals("other settings are untouched", ThemeMode.DARK.name, settings.data.first()[themeKey])
        }

    @Test
    fun `the holdings flow alone triggers the migration`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        val legacy = listOf(holding("h1"))
        settings.edit { it[holdingsKey] = json.encodeToString(legacy) }

        assertEquals(legacy, repo(settings, portfolio).portfolioHoldingsFlow.first())
        assertNull(settings.data.first()[holdingsKey])
    }

    @Test
    fun `migration is idempotent across repositories and repeated calls`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        val legacy = listOf(holding("h1"), holding("h2", quantity = 2.0))
        settings.edit { it[holdingsKey] = json.encodeToString(legacy) }

        val first = PortfolioRepository(context, dataStore = portfolio, legacyStore = settings)
        val second = PortfolioRepository(context, dataStore = portfolio, legacyStore = settings)
        listOf(
            async(Dispatchers.IO) { first.ensureMigrated() },
            async(Dispatchers.IO) { second.ensureMigrated() }
        ).awaitAll()
        first.ensureMigrated()
        PortfolioRepository(context, dataStore = portfolio, legacyStore = settings).ensureMigrated()

        assertEquals("no duplicates, nothing lost", legacy, first.getHoldings())
        assertEquals(legacy, second.getHoldings())
        assertNull(settings.data.first()[holdingsKey])
    }

    @Test
    fun `a value already in the new store wins and legacy-only holdings are merged in`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        val edited = holding("h1", quantity = 99.0)
        portfolio.edit { it[holdingsKey] = json.encodeToString(listOf(edited)) }
        // e.g. a cloud backup made by an older build was restored after this build had already run.
        settings.edit {
            it[holdingsKey] = json.encodeToString(listOf(holding("h1", quantity = 1.0), holding("h3")))
        }

        val holdings = repo(settings, portfolio).getPortfolioHoldings()

        assertEquals(listOf(edited, holding("h3")), holdings)
        assertNull(settings.data.first()[holdingsKey])
    }

    @Test
    fun `an unreadable legacy value is preserved rather than dropped`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        settings.edit { it[holdingsKey] = "{not json" }

        val holdings = repo(settings, portfolio).getPortfolioHoldings()

        assertTrue(holdings.isEmpty())
        assertEquals("{not json", portfolio.data.first()[holdingsKey])
        assertNull(settings.data.first()[holdingsKey])
    }

    @Test
    fun `a fresh install with no legacy value writes nothing to either store`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")

        assertTrue(repo(settings, portfolio).getPortfolioHoldings().isEmpty())
        assertNull(portfolio.data.first()[holdingsKey])
        assertTrue(settings.data.first().asMap().isEmpty())
    }

    @Test
    fun `new writes go to the portfolio store only and settings writes never touch it`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        val prefs = repo(settings, portfolio)

        prefs.savePortfolioHoldings(listOf(holding("h1"), holding("bad", quantity = -1.0)))
        prefs.setThemeMode(ThemeMode.LIGHT)

        assertEquals(listOf(holding("h1")), prefs.getPortfolioHoldings())
        assertNull("the cloud-backed settings file carries no holdings", settings.data.first()[holdingsKey])
        assertEquals(ThemeMode.LIGHT.name, settings.data.first()[themeKey])
        assertNull(portfolio.data.first()[themeKey])
        assertTrue(portfolio.data.first().asMap().keys.all { it.name == holdingsKey.name })
    }

    @Test
    fun `a legacy value is moved again if an old backup puts it back later`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        val prefs = repo(settings, portfolio)
        prefs.savePortfolioHoldings(listOf(holding("h1")))

        settings.edit { it[holdingsKey] = json.encodeToString(listOf(holding("h9"))) }
        // A new process (new repository) sees the restored key.
        val holdings = repo(settings, portfolio).getPortfolioHoldings()

        assertEquals(listOf(holding("h1"), holding("h9")), holdings)
        assertNull(settings.data.first()[holdingsKey])
    }

    @Test
    fun `local JSON backup still exports and re-imports holdings from the separate store`() = runBlocking {
        val settings = store("settings")
        val portfolio = store("portfolio")
        settings.edit { it[holdingsKey] = json.encodeToString(listOf(holding("h1"), holding("h2", quantity = 3.0))) }
        val prefs = repo(settings, portfolio)

        val exported = LocalBackupCodec.encodeJson(
            holdings = prefs.getPortfolioHoldings(),
            alerts = prefs.getPriceAlerts(),
            pinnedIds = emptySet(),
            quietHours = LocalBackupQuietHours(enabled = false, startHour = 23, endHour = 7),
            exportedAtMillis = 2_000L
        )
        val decoded = LocalBackupCodec.decodeJson(exported).getOrThrow()
        assertEquals(listOf(holding("h1"), holding("h2", quantity = 3.0)), decoded.holdings)

        val target = repo(store("settings2"), store("portfolio2"))
        target.savePortfolioHoldings(LocalBackupCodec.mergeById(target.getPortfolioHoldings(), decoded.holdings))
        assertEquals(decoded.holdings, target.getPortfolioHoldings())
    }

    @Test
    fun `single-store mode keeps holdings in the supplied store`() = runBlocking {
        val only = store("only")
        val prefs = PreferencesRepository(context, only)

        prefs.savePortfolioHoldings(listOf(holding("h1")))

        assertEquals(listOf(holding("h1")), prefs.getPortfolioHoldings())
        assertEquals(json.encodeToString(listOf(holding("h1"))), only.data.first()[holdingsKey])
    }
}
