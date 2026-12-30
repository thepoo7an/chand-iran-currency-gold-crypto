package ir.thepoo7an.chand.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ir.thepoo7an.chand.model.PortfolioHolding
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
 * File name of the portfolio DataStore (`files/datastore/chand_portfolio.preferences_pb`).
 *
 * It is referenced by name from `res/xml/data_extraction_rules.xml`, `res/xml/backup_rules.xml` and
 * `res/xml-v28/backup_rules.xml`; `BackupRulesTest` keeps the three in step with this constant.
 */
const val PORTFOLIO_DATASTORE_NAME = "chand_portfolio"

val Context.chandPortfolioDataStore: DataStore<Preferences> by preferencesDataStore(
    name = PORTFOLIO_DATASTORE_NAME,
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * The user's portfolio holdings (asset, quantity, average buy price, note) in **their own DataStore**.
 *
 * Why it is separate from `chand_prefs`: Android backup rules select whole files, not keys. The settings
 * file is in Google cloud backup on purpose (theme, language, pins, watchlist and alerts come back after a
 * reinstall), and while the holdings lived in it, the user's financial position went to the cloud with
 * it. Here they sit in a file that cloud backup never includes, while device-to-device transfer still
 * carries it (`data_extraction_rules.xml`, and `requireFlags="deviceToDeviceTransfer"` on Android 9–11).
 * The local JSON/CSV backup in Settings reads and writes through this class, so it is unaffected.
 *
 * **Migration** ([ensureMigrated]): an upgraded install — or a cloud restore of a backup made by an
 * older build — has the holdings under `portfolio_holdings_json` in `chand_prefs`. The migration
 * 1. copies the old value **verbatim** when this store has none (byte-for-byte, so even a value this
 *    build cannot parse is kept rather than dropped);
 * 2. otherwise merges by holding id, the value already in this store winning (nothing is lost, and a
 *    holding edited by this build is never overwritten by the stale copy);
 * 3. only then removes the old key, and only if it still holds the value that was copied.
 * Every step is safe to repeat, so a crash between 2 and 3 just merges the same ids again next time.
 * There is deliberately no "migrated" flag: an old backup restored later puts the key back, and the
 * next read moves it again. Reads and writes all await the migration, under one process-wide lock.
 */
class PortfolioRepository(
    context: Context,
    private val dataStore: DataStore<Preferences> = context.chandPortfolioDataStore,
    /** Where builds up to 1.10 kept the holdings (`chand_prefs`); only the migration touches it. */
    private val legacyStore: DataStore<Preferences> = context.chandDataStore
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var migrationChecked = false

    private object Keys {
        val HOLDINGS_JSON = stringPreferencesKey("portfolio_holdings_json")
    }

    private val safeDataFlow: Flow<Preferences> = dataStore.data.catch { throwable ->
        if (throwable is IOException) emit(emptyPreferences()) else throw throwable
    }

    val holdingsFlow: Flow<List<PortfolioHolding>> = safeDataFlow
        .onStart { ensureMigrated() }
        .map { prefs -> prefs[Keys.HOLDINGS_JSON] }
        .distinctUntilChanged()
        .map { raw -> decode(raw) }

    suspend fun getHoldings(): List<PortfolioHolding> {
        ensureMigrated()
        return runCatching { decode(safeDataFlow.first()[Keys.HOLDINGS_JSON]) }.getOrDefault(emptyList())
    }

    suspend fun saveHoldings(holdings: List<PortfolioHolding>) {
        ensureMigrated()
        val encoded = json.encodeToString(holdings.filter(::isValid))
        dataStore.edit { it[Keys.HOLDINGS_JSON] = encoded }
    }

    /**
     * Moves holdings left in the settings store by an older build into this store. Idempotent; cheap after
     * the first successful call in a process. A failure is logged and retried on the next read or write.
     */
    suspend fun ensureMigrated() {
        if (migrationChecked) return
        MIGRATION_LOCK.withLock {
            if (migrationChecked) return
            if (dataStore === legacyStore) {
                // Single-store mode (a caller supplied one store for everything): nothing to move.
                migrationChecked = true
                return
            }
            runCatching { migrateOnce() }
                .onSuccess { migrationChecked = true }
                .onFailure { AppLog.w("Could not move the portfolio out of the settings store", it) }
        }
    }

    private suspend fun migrateOnce() {
        val legacyRaw = legacyStore.data
            .catch { throwable -> if (throwable is IOException) emit(emptyPreferences()) else throw throwable }
            .first()[Keys.HOLDINGS_JSON]
            ?: return

        dataStore.edit { prefs ->
            val currentRaw = prefs[Keys.HOLDINGS_JSON]
            if (currentRaw == null) {
                prefs[Keys.HOLDINGS_JSON] = legacyRaw
            } else {
                val current = decode(currentRaw)
                val currentIds = current.mapTo(HashSet()) { it.id }
                val missing = decode(legacyRaw).filter { it.id !in currentIds }
                if (missing.isNotEmpty()) {
                    prefs[Keys.HOLDINGS_JSON] = json.encodeToString(current + missing)
                }
            }
        }
        legacyStore.edit { prefs ->
            // Compare-and-remove: only drop exactly what was just copied.
            if (prefs[Keys.HOLDINGS_JSON] == legacyRaw) prefs.remove(Keys.HOLDINGS_JSON)
        }
        AppLog.d("Moved the portfolio out of the settings store")
    }

    private fun decode(raw: String?): List<PortfolioHolding> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PortfolioHolding>>(raw) }
            .getOrDefault(emptyList())
            .filter(::isValid)
    }

    private fun isValid(holding: PortfolioHolding): Boolean =
        holding.id.isNotBlank() && holding.assetId.isNotBlank() &&
            holding.quantity.isFinite() && holding.quantity > 0.0

    private companion object {
        /** One lock for the whole process: several repositories (app, widget, worker) share the same files. */
        val MIGRATION_LOCK = Mutex()
    }
}
