package ir.thepoo7an.chand.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * The market cache — the price snapshot and the provider health — in **its own DataStore**.
 *
 * Why it is separate from [PreferencesRepository]'s `chand_prefs`: those two values are rewritten every
 * refresh cycle (every 30 s in the foreground, 15 min in the background), while settings change when a user
 * taps something. In one store, every snapshot write re-emitted the whole preferences blob, so the theme
 * flow, the live config, the alerts and the widget all re-decoded a megabyte-ish JSON document several
 * times a minute for no reason, and the settings file grew with data that is worthless after six hours.
 *
 * The public API mirrors what [PreferencesRepository] exposed, so callers did not change. Two behaviours are
 * preserved deliberately:
 * - an empty or unusable snapshot is **never** written (a failed refresh must not erase the last good one);
 * - a snapshot with no usable price is not written either.
 *
 * **Migration**: an upgraded install has those values in `chand_prefs`. [ensureMigrated] copies them once,
 * only into keys that are still absent (so a fresh value written before the migration can never be
 * overwritten), then removes them from the settings store so the hot path stops carrying them.
 */
val Context.chandMarketCacheDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "chand_market_cache",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class MarketCacheRepository(
    context: Context,
    private val dataStore: DataStore<Preferences> = context.chandMarketCacheDataStore,
    /** Where the pre-split build kept the same values; only read once, by the migration. */
    private val legacyStore: DataStore<Preferences> = context.chandDataStore
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val migrationMutex = Mutex()

    @Volatile
    private var migrationChecked = false

    private object Keys {
        val CACHED_SNAPSHOT = stringPreferencesKey("cached_snapshot_json")
        val CACHED_UPDATED_AT = longPreferencesKey("cached_updated_at")
        val PROVIDER_HEALTH_JSON = stringPreferencesKey("provider_health_json")
        val MIGRATED = booleanPreferencesKey("market_cache_migrated")
    }

    /** The names [PreferencesRepository] used before the split; kept here so the migration can find them. */
    private object LegacyKeys {
        val CACHED_SNAPSHOT = stringPreferencesKey("cached_snapshot_json")
        val PROVIDER_HEALTH_JSON = stringPreferencesKey("provider_health_json")
    }

    private val safeDataFlow: Flow<Preferences> = dataStore.data.catch { throwable ->
        if (throwable is IOException) {
            emit(emptyPreferences())
        } else {
            throw throwable
        }
    }

    /**
     * Copies the pre-split values out of the settings store, once. Idempotent and cheap after the first call
     * (a flag in this store, plus an in-process boolean), and every read below awaits it, so no caller has to
     * know about the migration.
     */
    suspend fun ensureMigrated() {
        if (migrationChecked) return
        migrationMutex.withLock {
            if (migrationChecked) return
            runCatching {
                val current = safeDataFlow.first()
                if (current[Keys.MIGRATED] == true) {
                    migrationChecked = true
                    return@withLock
                }
                if (dataStore === legacyStore) {
                    // Single-store mode (a caller supplied its own settings store): the values are already
                    // where this class reads them, so there is nothing to copy and nothing to remove.
                    dataStore.edit { prefs -> prefs[Keys.MIGRATED] = true }
                    migrationChecked = true
                    return@withLock
                }
                val legacy = legacyStore.data.catch { throwable ->
                    if (throwable is IOException) emit(emptyPreferences()) else throw throwable
                }.first()
                val legacySnapshot = legacy[LegacyKeys.CACHED_SNAPSHOT]
                val legacyHealth = legacy[LegacyKeys.PROVIDER_HEALTH_JSON]

                dataStore.edit { prefs ->
                    // Only fill gaps: a value written by this build must win over the old one.
                    if (legacySnapshot != null && prefs[Keys.CACHED_SNAPSHOT] == null) {
                        prefs[Keys.CACHED_SNAPSHOT] = legacySnapshot
                    }
                    if (legacyHealth != null && prefs[Keys.PROVIDER_HEALTH_JSON] == null) {
                        prefs[Keys.PROVIDER_HEALTH_JSON] = legacyHealth
                    }
                    prefs[Keys.MIGRATED] = true
                }
                if (legacySnapshot != null || legacyHealth != null) {
                    legacyStore.edit { prefs ->
                        prefs.remove(LegacyKeys.CACHED_SNAPSHOT)
                        prefs.remove(LegacyKeys.PROVIDER_HEALTH_JSON)
                    }
                    AppLog.d("Moved the market cache out of the settings store")
                }
            }.onFailure { AppLog.w("Could not migrate the market cache", it) }
            // A failed migration is retried next process; the reads below still work from this store.
            migrationChecked = true
        }
    }

    /** The stored snapshot, decoded lazily; emits when it changes and never re-emits identical bytes. */
    val cachedSnapshotFlow: Flow<CachedMarketSnapshot?> = safeDataFlow
        .onStart { ensureMigrated() }
        .map { prefs -> prefs[Keys.CACHED_SNAPSHOT] }
        .distinctUntilChanged()
        .map { raw -> decodeSnapshot(raw) }

    /** When the snapshot was written; `0` when there is none. */
    val cachedUpdatedAtFlow: Flow<Long> = safeDataFlow
        .map { prefs -> prefs[Keys.CACHED_UPDATED_AT] ?: 0L }
        .distinctUntilChanged()

    /** The persisted provider health (last success, last failure, cooldown); the sources sheet reads it. */
    val providerHealthFlow: Flow<List<ProviderHealthRecord>> = safeDataFlow
        .onStart { ensureMigrated() }
        .map { prefs -> prefs[Keys.PROVIDER_HEALTH_JSON] }
        .distinctUntilChanged()
        .map { raw -> decodeProviderHealth(raw) }

    suspend fun loadCachedSnapshot(): CachedMarketSnapshot? {
        ensureMigrated()
        val raw = runCatching { safeDataFlow.first()[Keys.CACHED_SNAPSHOT] }.getOrNull() ?: return null
        return decodeSnapshot(raw)
    }

    suspend fun saveCachedSnapshot(snapshot: CachedMarketSnapshot) {
        if (snapshot.freshness == DataFreshness.UNAVAILABLE ||
            snapshot.assets.none { it.hasUsablePrimaryPrice && it.freshness != DataFreshness.UNAVAILABLE }
        ) {
            return
        }
        ensureMigrated()
        val encoded = json.encodeToString(snapshot)
        dataStore.edit { prefs ->
            prefs[Keys.CACHED_SNAPSHOT] = encoded
            prefs[Keys.CACHED_UPDATED_AT] = snapshot.updatedAtMillis
        }
    }

    suspend fun loadProviderHealth(): List<ProviderHealthRecord> {
        ensureMigrated()
        val raw = runCatching { safeDataFlow.first()[Keys.PROVIDER_HEALTH_JSON] }.getOrNull()
        return decodeProviderHealth(raw)
    }

    suspend fun saveProviderHealth(records: List<ProviderHealthRecord>) {
        if (records.isEmpty()) return
        ensureMigrated()
        val encoded = json.encodeToString(records)
        dataStore.edit { prefs -> prefs[Keys.PROVIDER_HEALTH_JSON] = encoded }
    }

    /** Forgets the cache (settings, alerts and the live config are untouched). */
    suspend fun clear() {
        dataStore.edit { prefs -> prefs.clear() }
    }

    private fun decodeSnapshot(raw: String?): CachedMarketSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<CachedMarketSnapshot>(raw) }.getOrNull()
    }

    private fun decodeProviderHealth(raw: String?): List<ProviderHealthRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ProviderHealthRecord>>(raw) }
            .getOrDefault(emptyList())
    }
}
