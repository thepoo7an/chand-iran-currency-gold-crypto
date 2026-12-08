package ir.thepoo7an.chand

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.MarketCacheRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.ProviderHealthRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The price snapshot and the provider health were stored in the same DataStore as the theme, the language and
 * the alerts, and they are rewritten every refresh cycle (30 s in the foreground). Every one of those writes
 * re-emitted the whole settings blob, so the theme, the live config, the alerts and the widget re-decoded it
 * too — several times a minute, for data that is worthless six hours later.
 *
 * These tests pin the split and, just as importantly, the upgrade path: an install that already has a cache
 * in `chand_prefs` must keep it and must not be clobbered by a value the new build wrote first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class MarketCacheSplitTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }
    private val scopes = mutableListOf<CoroutineScope>()

    /** Keys the pre-split build used inside `chand_prefs`. */
    private val legacySnapshotKey = stringPreferencesKey("cached_snapshot_json")
    private val legacyHealthKey = stringPreferencesKey("provider_health_json")

    @After
    fun tearDown() {
        runBlocking {
            scopes.forEach { scope -> scope.coroutineContext[Job]?.cancelAndJoin() }
        }
        scopes.clear()
    }

    private fun store(name: String): DataStore<Preferences> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        return PreferenceDataStoreFactory.create(scope = scope) {
            tmpDir.newFile("${name}_${System.nanoTime()}.preferences_pb")
        }
    }

    private fun snapshot(price: Double = 1_500_000.0, freshness: DataFreshness = DataFreshness.LIVE) =
        CachedMarketSnapshot(
            assets = listOf(
                MarketAsset(
                    id = "USD",
                    symbol = "USD",
                    nameFa = "دلار",
                    nameEn = "Dollar",
                    category = AssetCategory.FIAT,
                    badgeText = "💵",
                    accentHex = 0xFF22C55E,
                    priceToman = price,
                    freshness = freshness
                )
            ),
            updatedAtMillis = 1_796_000_000_000L,
            sourceSummary = "Wallex",
            freshness = freshness
        )

    private fun repo(settings: DataStore<Preferences>, cache: DataStore<Preferences>): PreferencesRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PreferencesRepository(
            context = context,
            settingsStore = settings,
            marketCacheRepository = MarketCacheRepository(context, dataStore = cache, legacyStore = settings)
        )
    }

    @Test
    fun `a snapshot is written to the cache store and never to the settings store`() = runTest {
        val settings = store("settings")
        val cache = store("cache")
        val prefs = repo(settings, cache)

        prefs.saveCachedSnapshot(snapshot())

        assertNotNull("the snapshot round-trips through the repository", prefs.loadCachedSnapshot())
        assertNull(
            "the settings store must not carry market data",
            settings.data.first()[legacySnapshotKey]
        )
        assertNotNull(
            "the cache store holds it",
            cache.data.first()[stringPreferencesKey("cached_snapshot_json")]
        )
    }

    @Test
    fun `a refresh that writes the cache does not re-emit the settings flows`() = runBlocking {
        val prefs = repo(store("settings"), store("cache"))

        // The first emission is the current value; nothing should follow because of a cache write.
        val next = withTimeoutOrNull(500) {
            prefs.remoteConfigFlow.drop(1).first()
        }
        assertNull("no live-config re-decode was triggered by the market cache", next)

        prefs.saveCachedSnapshot(snapshot())

        val afterWrite = withTimeoutOrNull(500) {
            prefs.remoteConfigFlow.drop(1).first()
        }
        assertNull("saving a snapshot must not wake the settings flows", afterWrite)
    }

    @Test
    fun `provider health lives in the cache store too`() = runTest {
        val settings = store("settings")
        val cache = store("cache")
        val prefs = repo(settings, cache)
        val records = listOf(
            ProviderHealthRecord(providerId = "Wallex", lastSuccessAtMillis = 1_796_000_000_000L)
        )

        prefs.saveProviderHealth(records)

        assertEquals("Wallex", prefs.loadProviderHealth().single().providerId)
        assertNull("no provider health in the settings store", settings.data.first()[legacyHealthKey])
    }

    @Test
    fun `the pre-split cache is migrated out of the settings store on first read`() = runTest {
        val settings = store("settings")
        val oldSnapshot = snapshot(price = 1_234_567.0)
        settings.edit { prefs ->
            prefs[legacySnapshotKey] = json.encodeToString(oldSnapshot)
            prefs[legacyHealthKey] = """[{"providerId":"Bitpin","lastSuccessAtMillis":1}]"""
        }
        val cache = store("cache")

        // A plain repository over the same stores: the migration is triggered by the read itself, so no
        // start-up path has to remember to call it.
        val prefs = repo(settings, cache)
        val migrated = prefs.loadCachedSnapshot()

        assertEquals("the last good price survived the upgrade", 1_234_567.0, migrated?.assets?.single()?.priceToman ?: 0.0, 0.001)
        assertEquals("Bitpin", prefs.loadProviderHealth().single().providerId)
        assertNull(
            "the settings store no longer carries the hot data",
            settings.data.first()[legacySnapshotKey]
        )
        assertNull(
            "nor the provider health",
            settings.data.first()[legacyHealthKey]
        )
    }

    @Test
    fun `a value the new build already wrote is never overwritten by the migration`() = runTest {
        val settings = store("settings")
        settings.edit { prefs ->
            prefs[legacySnapshotKey] = json.encodeToString(snapshot(price = 1_000_000.0))
        }
        // The cache store already holds a newer snapshot (written before the migration ran).
        val cache = store("cache")
        cache.edit { prefs ->
            prefs[stringPreferencesKey("cached_snapshot_json")] = json.encodeToString(snapshot(price = 2_000_000.0))
        }
        val prefs = repo(settings, cache)

        val value = prefs.loadCachedSnapshot()

        assertEquals(
            "the migration fills gaps only",
            2_000_000.0,
            value?.assets?.single()?.priceToman ?: 0.0,
            0.001
        )
    }

    @Test
    fun `a snapshot without a usable price is never stored`() = runTest {
        val prefs = repo(store("settings"), store("cache"))

        prefs.saveCachedSnapshot(snapshot(freshness = DataFreshness.UNAVAILABLE))

        assertNull("a failed refresh must not erase the last good snapshot", prefs.loadCachedSnapshot())
    }

    @Test
    fun `the data saver mode is read from its own key`() = runTest {
        val prefs = repo(store("settings"), store("cache"))

        // A fresh install answers with the default without decoding the rest of the settings.
        assertEquals(DataSaverMode.DEFAULT, prefs.getDataSaverMode())

        prefs.hydrateDataSaverMode()
        assertEquals(
            "the schedulers read the holder synchronously, so hydration publishes the same value",
            DataSaverMode.DEFAULT,
            DataSaverModeHolder.lastKnown
        )
    }
}
