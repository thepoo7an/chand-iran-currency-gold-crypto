package ir.thepoo7an.chand.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

val Context.chandDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "chand_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class PreferencesRepository(
    context: Context,
    /**
     * The settings store. `null` (the default) means the app's own `chand_prefs`; anything else means a
     * caller supplied its own store (tests, and any future import/export path).
     */
    settingsStore: DataStore<Preferences>? = null,
    marketCacheRepository: MarketCacheRepository? = null,
    portfolioRepository: PortfolioRepository? = null
) {

    private val dataStore: DataStore<Preferences> = settingsStore ?: context.chandDataStore

    /**
     * The price snapshot and the provider health live in their own DataStore: they are rewritten every
     * refresh cycle while settings change when a user taps something, and one store means every snapshot
     * write re-emits (and re-decodes) the whole settings blob.
     *
     * When a caller supplies its own settings store, the market cache stays **in that store**: a caller who
     * controls the store also controls its isolation, and quietly writing to the app-wide cache from a
     * test-scoped store is how one test's snapshot ends up in another test's assertion.
     */
    private val marketCache: MarketCacheRepository = marketCacheRepository ?: run {
        val supplied = settingsStore
        if (supplied != null) {
            MarketCacheRepository(context, dataStore = supplied, legacyStore = supplied)
        } else {
            MarketCacheRepository(context)
        }
    }

    /**
     * The portfolio holdings live in their own DataStore (`chand_portfolio`) so that cloud backup, which
     * takes whole files, can carry the settings without the user's financial position; see
     * [PortfolioRepository]. As with the market cache, a caller that supplies its own settings store keeps
     * the holdings in that store too.
     */
    private val portfolio: PortfolioRepository = portfolioRepository ?: run {
        val supplied = settingsStore
        if (supplied != null) {
            PortfolioRepository(context, dataStore = supplied, legacyStore = supplied)
        } else {
            PortfolioRepository(context)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val USE_PERSIAN_DIGITS = booleanPreferencesKey("use_persian_digits")
        val USE_PERSIAN_DIGITS_EXPLICIT = booleanPreferencesKey("use_persian_digits_explicit")
        val IS_GRID_VIEW = booleanPreferencesKey("is_grid_view")
        val PINNED_IDS = stringSetPreferencesKey("pinned_ids")
        val REFRESH_INTERVAL = intPreferencesKey("refresh_interval_seconds")
        val WIDGET_TRANSLUCENT = booleanPreferencesKey("widget_translucent")
        val WIDGET_OPACITY_PERCENT = intPreferencesKey("widget_opacity_percent")
        val WIDGET_HERO_ASSET_ID = stringPreferencesKey("widget_hero_asset_id")
        val GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        val LIVE_CONFIG_URL = stringPreferencesKey("live_config_url")
        val LIVE_CONFIG_JSON = stringPreferencesKey("live_config_json")
        val LIVE_CONFIG_LAST_SYNC = longPreferencesKey("live_config_last_sync")
        val DISMISSED_LIVE_NOTICE_ID = stringPreferencesKey("dismissed_live_notice_id")
        val DISMISSED_UPDATE_TAG = stringPreferencesKey("dismissed_update_tag")
        val SHOW_SUPPORT_CARD = booleanPreferencesKey("show_support_card")
        val COMPARISON_ASSET_IDS = stringSetPreferencesKey("comparison_asset_ids")
        val PRICE_ALERTS_JSON = stringPreferencesKey("price_alerts_json")
        val LIVE_CONFIG_FAILURE_STREAK = intPreferencesKey("live_config_failure_streak")
        val LIVE_CONFIG_REVERTED_VERSION = intPreferencesKey("live_config_reverted_version")
        val DATA_SAVER_MODE = stringPreferencesKey("data_saver_mode")
        val HIDE_UNPRICED_CATEGORIES = booleanPreferencesKey("hide_unpriced_categories")
        val WIDGET_INSTANCE_ASSETS_JSON = stringPreferencesKey("widget_instance_assets_json")
        val ALERT_QUIET_HOURS_ENABLED = booleanPreferencesKey("alert_quiet_hours_enabled")
        val ALERT_QUIET_START_HOUR = intPreferencesKey("alert_quiet_start_hour")
        val ALERT_QUIET_END_HOUR = intPreferencesKey("alert_quiet_end_hour")
        val ALERTS_SNOOZED_UNTIL = longPreferencesKey("alerts_snoozed_until_millis")
        val ALERT_LAST_CHECK_AT = longPreferencesKey("alert_last_check_at_millis")
        val PORTFOLIO_HIDE_BALANCES = booleanPreferencesKey("portfolio_hide_balances")
        val GOLD_CALC_WAGE = stringPreferencesKey("gold_calc_wage_input")
        val GOLD_CALC_PROFIT = stringPreferencesKey("gold_calc_profit_input")
        val GOLD_CALC_TAX = stringPreferencesKey("gold_calc_tax_input")
        val GOLD_CALC_IS_24K = booleanPreferencesKey("gold_calc_is_24k")
        val USER_FIAT_CODES = stringSetPreferencesKey("user_fiat_codes")
    }

    /**
     * Number of consecutive fully-failed market refreshes tolerated before a remote live config is
     * rolled back to the built-in defaults.
     */
    private val liveConfigFailureThreshold = 3

    private val safeDataFlow: Flow<Preferences> = dataStore.data.catch { throwable ->
        if (throwable is IOException) {
            emit(emptyPreferences())
        } else {
            throw throwable
        }
    }

    val preferencesFlow: Flow<AppPreferences> = safeDataFlow.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        } ?: ThemeMode.AMOLED

        val language = prefs[Keys.LANGUAGE]?.let { name ->
            AppLanguage.entries.firstOrNull { it.name == name }
        } ?: AppLanguage.FA

        val usePersianDigits = prefs[Keys.USE_PERSIAN_DIGITS] ?: (language == AppLanguage.FA)
        val isGridView = prefs[Keys.IS_GRID_VIEW] ?: true
        val pinnedIds = prefs[Keys.PINNED_IDS] ?: AppPreferences.DEFAULT_PINNED_IDS
        val refreshInterval = prefs[Keys.REFRESH_INTERVAL] ?: 30
        val widgetTranslucent = prefs[Keys.WIDGET_TRANSLUCENT] ?: true
        val widgetOpacityPercent = prefs[Keys.WIDGET_OPACITY_PERCENT] ?: 70
        val widgetHeroAssetId = prefs[Keys.WIDGET_HERO_ASSET_ID]?.takeIf { it.isNotBlank() } ?: "USD"
        val githubRepoSlug = prefs[Keys.GITHUB_REPO_SLUG]?.takeIf { it.isNotBlank() }
            ?: ir.thepoo7an.chand.BuildConfig.GITHUB_REPOSITORY
        val liveConfigUrl = prefs[Keys.LIVE_CONFIG_URL].orEmpty()
        val liveConfigLastSync = prefs[Keys.LIVE_CONFIG_LAST_SYNC] ?: 0L
        val dismissedLiveNoticeId = prefs[Keys.DISMISSED_LIVE_NOTICE_ID].orEmpty()
        val dismissedUpdateTag = prefs[Keys.DISMISSED_UPDATE_TAG].orEmpty()
        val showSupportCard = prefs[Keys.SHOW_SUPPORT_CARD] ?: false
        val comparisonAssetIds = prefs[Keys.COMPARISON_ASSET_IDS] ?: AppPreferences.DEFAULT_COMPARISON_ASSET_IDS
        val dataSaverMode = DataSaverMode.fromStored(prefs[Keys.DATA_SAVER_MODE])
        val hideUnpricedCategories = prefs[Keys.HIDE_UNPRICED_CATEGORIES] ?: false
        val widgetInstanceAssets = decodeWidgetInstanceAssets(prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON])
        val alertQuietHoursEnabled = prefs[Keys.ALERT_QUIET_HOURS_ENABLED] ?: false
        val alertQuietStartHour = (prefs[Keys.ALERT_QUIET_START_HOUR] ?: 23).coerceIn(0, 23)
        val alertQuietEndHour = (prefs[Keys.ALERT_QUIET_END_HOUR] ?: 8).coerceIn(0, 23)
        val alertsSnoozedUntilMillis = prefs[Keys.ALERTS_SNOOZED_UNTIL] ?: 0L
        val alertLastCheckAtMillis = prefs[Keys.ALERT_LAST_CHECK_AT] ?: 0L
        val portfolioHideBalances = prefs[Keys.PORTFOLIO_HIDE_BALANCES] ?: false
        val goldCalcWageInput = prefs[Keys.GOLD_CALC_WAGE].orEmpty()
        val goldCalcProfitInput = prefs[Keys.GOLD_CALC_PROFIT].orEmpty()
        val goldCalcTaxInput = prefs[Keys.GOLD_CALC_TAX].orEmpty()
        val goldCalcIs24K = prefs[Keys.GOLD_CALC_IS_24K] ?: false
        val userFiatCodes = prefs[Keys.USER_FIAT_CODES].orEmpty()

        AppPreferences(
            themeMode = theme,
            language = language,
            usePersianDigits = usePersianDigits,
            isGridView = isGridView,
            pinnedIds = pinnedIds,
            refreshIntervalSeconds = refreshInterval,
            widgetTranslucent = widgetTranslucent,
            widgetOpacityPercent = widgetOpacityPercent,
            widgetHeroAssetId = widgetHeroAssetId,
            githubRepoSlug = githubRepoSlug,
            liveConfigUrl = liveConfigUrl,
            liveConfigLastSyncMillis = liveConfigLastSync,
            dismissedLiveNoticeId = dismissedLiveNoticeId,
            dismissedUpdateTag = dismissedUpdateTag,
            showSupportCard = showSupportCard,
            comparisonAssetIds = comparisonAssetIds,
            dataSaverMode = dataSaverMode,
            hideUnpricedCategories = hideUnpricedCategories,
            widgetInstanceAssets = widgetInstanceAssets,
            alertQuietHoursEnabled = alertQuietHoursEnabled,
            alertQuietStartHour = alertQuietStartHour,
            alertQuietEndHour = alertQuietEndHour,
            alertsSnoozedUntilMillis = alertsSnoozedUntilMillis,
            alertLastCheckAtMillis = alertLastCheckAtMillis,
            portfolioHideBalances = portfolioHideBalances,
            goldCalcWageInput = goldCalcWageInput,
            goldCalcProfitInput = goldCalcProfitInput,
            goldCalcTaxInput = goldCalcTaxInput,
            goldCalcIs24K = goldCalcIs24K,
            userFiatCodes = userFiatCodes
        )
    }

    private fun decodeWidgetInstanceAssets(raw: String?): Map<Int, List<String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<Int, List<String>>>(raw)
                .mapValues { (_, list) -> list.map { it.trim() }.filter { it.isNotEmpty() }.distinct() }
                .filterKeys { it > 0 }
        }.getOrDefault(emptyMap())
    }

    val remoteConfigFlow: Flow<RemoteAppConfig> = safeDataFlow
        .map { prefs -> prefs[Keys.LIVE_CONFIG_JSON] }
        .distinctUntilChanged()
        .map { raw -> decodeAndSanitizeConfig(raw) ?: RemoteAppConfig() }

    private fun decodeAndSanitizeConfig(raw: String?): RemoteAppConfig? {
        if (raw.isNullOrBlank()) return null
        val decoded = runCatching { json.decodeFromString<RemoteAppConfig>(raw) }.getOrNull() ?: return null
        if (!LiveConfigRegistry.isCompatible(decoded)) return null
        return LiveConfigRegistry.sanitizeConfig(decoded)
    }

    /** The last good price snapshot; stored in [MarketCacheRepository], not with the settings. */
    val cachedSnapshotFlow: Flow<CachedMarketSnapshot?> = marketCache.cachedSnapshotFlow

    suspend fun getPreferences(): AppPreferences =
        runCatching { preferencesFlow.first() }.getOrDefault(AppPreferences())

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { prefs ->
            val previousLanguage = prefs[Keys.LANGUAGE]
                ?.let { name -> runCatching { AppLanguage.valueOf(name) }.getOrNull() }
                ?: AppLanguage.FA
            val storedDigits = prefs[Keys.USE_PERSIAN_DIGITS]
            // The digit preference only *defaults* to the UI language. Once the user has chosen
            // explicitly a language switch must not silently undo that choice. Older installs
            // have no marker, so a stored value that already deviates from the language default
            // is treated as an explicit choice and promoted to one.
            val isExplicit = prefs[Keys.USE_PERSIAN_DIGITS_EXPLICIT] == true ||
                (storedDigits != null && storedDigits != (previousLanguage == AppLanguage.FA))

            prefs[Keys.LANGUAGE] = language.name
            if (isExplicit) {
                prefs[Keys.USE_PERSIAN_DIGITS_EXPLICIT] = true
            } else {
                prefs[Keys.USE_PERSIAN_DIGITS] = (language == AppLanguage.FA)
            }
        }
    }

    suspend fun setUsePersianDigits(enabled: Boolean) {
        dataStore.edit {
            it[Keys.USE_PERSIAN_DIGITS] = enabled
            it[Keys.USE_PERSIAN_DIGITS_EXPLICIT] = true
        }
    }

    suspend fun setIsGridView(isGrid: Boolean) {
        dataStore.edit { it[Keys.IS_GRID_VIEW] = isGrid }
    }

    suspend fun setRefreshInterval(seconds: Int) {
        dataStore.edit { it[Keys.REFRESH_INTERVAL] = seconds }
    }

    suspend fun setWidgetTranslucent(enabled: Boolean) {
        dataStore.edit { it[Keys.WIDGET_TRANSLUCENT] = enabled }
    }

    suspend fun setWidgetOpacityPercent(percent: Int) {
        dataStore.edit { it[Keys.WIDGET_OPACITY_PERCENT] = percent }
    }

    suspend fun setWidgetHeroAssetId(assetId: String) {
        dataStore.edit { it[Keys.WIDGET_HERO_ASSET_ID] = assetId }
    }

    suspend fun setGithubRepoSlug(slug: String) {
        dataStore.edit { it[Keys.GITHUB_REPO_SLUG] = slug.trim() }
    }

    suspend fun setLiveConfigUrl(url: String) {
        dataStore.edit { it[Keys.LIVE_CONFIG_URL] = url.trim() }
    }

    suspend fun setDismissedLiveNoticeId(id: String) {
        dataStore.edit { it[Keys.DISMISSED_LIVE_NOTICE_ID] = id.trim() }
    }

    suspend fun setDismissedUpdateTag(tag: String) {
        dataStore.edit { it[Keys.DISMISSED_UPDATE_TAG] = tag.trim() }
    }

    suspend fun setDataSaverMode(mode: DataSaverMode) {
        dataStore.edit { it[Keys.DATA_SAVER_MODE] = mode.name }
    }

    suspend fun setShowSupportCard(enabled: Boolean) {
        dataStore.edit { it[Keys.SHOW_SUPPORT_CARD] = enabled }
    }

    suspend fun toggleComparisonAsset(assetId: String): Set<String> {
        var updated: Set<String> = AppPreferences.DEFAULT_COMPARISON_ASSET_IDS
        dataStore.edit { prefs ->
            val current = prefs[Keys.COMPARISON_ASSET_IDS] ?: AppPreferences.DEFAULT_COMPARISON_ASSET_IDS
            updated = if (assetId in current) current - assetId else current + assetId
            prefs[Keys.COMPARISON_ASSET_IDS] = updated
        }
        return updated
    }

    val priceAlertsFlow: Flow<List<PriceAlert>> = safeDataFlow
        .map { prefs -> prefs[Keys.PRICE_ALERTS_JSON] }
        .distinctUntilChanged()
        .map { raw -> decodePriceAlerts(raw) }

    private fun decodePriceAlerts(raw: String?): List<PriceAlert> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PriceAlert>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun getPriceAlerts(): List<PriceAlert> =
        runCatching { priceAlertsFlow.first() }.getOrDefault(emptyList())

    suspend fun savePriceAlerts(alerts: List<PriceAlert>) {
        val encoded = json.encodeToString(alerts)
        dataStore.edit { it[Keys.PRICE_ALERTS_JSON] = encoded }
    }

    suspend fun setHideUnpricedCategories(enabled: Boolean) {
        dataStore.edit { it[Keys.HIDE_UNPRICED_CATEGORIES] = enabled }
    }

    suspend fun setPortfolioHideBalances(hidden: Boolean) {
        dataStore.edit { it[Keys.PORTFOLIO_HIDE_BALANCES] = hidden }
    }

    suspend fun setGoldCalcDefaults(
        wage: String,
        profit: String,
        tax: String,
        is24K: Boolean
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.GOLD_CALC_WAGE] = wage.trim()
            prefs[Keys.GOLD_CALC_PROFIT] = profit.trim()
            prefs[Keys.GOLD_CALC_TAX] = tax.trim()
            prefs[Keys.GOLD_CALC_IS_24K] = is24K
        }
    }

    suspend fun setWidgetInstanceAssets(appWidgetId: Int, assetIds: List<String>) {
        if (appWidgetId <= 0) return
        val cleanIds = assetIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        dataStore.edit { prefs ->
            val current = decodeWidgetInstanceAssets(prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON]).toMutableMap()
            if (cleanIds.isEmpty()) {
                current.remove(appWidgetId)
            } else {
                current[appWidgetId] = cleanIds
            }
            if (current.isEmpty()) {
                prefs.remove(Keys.WIDGET_INSTANCE_ASSETS_JSON)
            } else {
                prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON] = json.encodeToString(current)
            }
        }
    }

    suspend fun clearWidgetInstanceAssets(appWidgetId: Int) {
        if (appWidgetId <= 0) return
        dataStore.edit { prefs ->
            val current = decodeWidgetInstanceAssets(prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON]).toMutableMap()
            if (current.remove(appWidgetId) != null) {
                if (current.isEmpty()) {
                    prefs.remove(Keys.WIDGET_INSTANCE_ASSETS_JSON)
                } else {
                    prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON] = json.encodeToString(current)
                }
            }
        }
    }

    suspend fun removeDeletedWidgetIds(deletedIds: IntArray) {
        if (deletedIds.isEmpty()) return
        val removed = deletedIds.toSet()
        dataStore.edit { prefs ->
            val current = decodeWidgetInstanceAssets(prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON])
            if (current.keys.none { it in removed }) return@edit
            val filtered = current.filterKeys { it !in removed }
            if (filtered.isEmpty()) {
                prefs.remove(Keys.WIDGET_INSTANCE_ASSETS_JSON)
            } else {
                prefs[Keys.WIDGET_INSTANCE_ASSETS_JSON] = json.encodeToString(filtered)
            }
        }
    }

    /** Holdings, from their own store (moved out of `chand_prefs` on first use; see [PortfolioRepository]). */
    val portfolioHoldingsFlow: Flow<List<PortfolioHolding>> = portfolio.holdingsFlow

    suspend fun getPortfolioHoldings(): List<PortfolioHolding> =
        runCatching { portfolio.getHoldings() }.getOrDefault(emptyList())

    suspend fun savePortfolioHoldings(holdings: List<PortfolioHolding>) {
        portfolio.saveHoldings(holdings)
    }

    /**
     * Last known health of every provider (last success, last failure kind, cooldown). Persisted so a
     * 30-minute cooldown outlives the process and the widget worker does not re-probe a provider that
     * blocked us, and so the breakdown sheet can state when a source last answered.
     */
    suspend fun loadProviderHealth(): List<ProviderHealthRecord> = marketCache.loadProviderHealth()

    /** The persisted provider health as it changes; the sources sheet reads outages from it. */
    val providerHealthFlow: Flow<List<ProviderHealthRecord>> = marketCache.providerHealthFlow

    suspend fun saveProviderHealth(records: List<ProviderHealthRecord>) = marketCache.saveProviderHealth(records)

    suspend fun hydrateLiveConfig(nowMillis: Long = System.currentTimeMillis()): RemoteAppConfig {
        val raw = runCatching { safeDataFlow.first()[Keys.LIVE_CONFIG_JSON] }.getOrNull()
        val parsed = decodeAndSanitizeConfig(raw)
        if (parsed != null && LiveConfigRegistry.isExpired(parsed, nowMillis)) {
            // Expired publication: forget it instead of keeping stale endpoints alive forever.
            AppLog.w("Discarding expired live config v${parsed.configVersion}")
            dataStore.edit { prefs ->
                prefs.remove(Keys.LIVE_CONFIG_JSON)
                prefs.remove(Keys.LIVE_CONFIG_LAST_SYNC)
            }
            LiveConfigRegistry.resetToDefault()
            return LiveConfigRegistry.currentConfig()
        }
        if (parsed != null) {
            LiveConfigRegistry.applyConfig(parsed)
            return parsed
        }
        return LiveConfigRegistry.currentConfig()
    }

    /**
     * Persists and applies [config]. Returns `false` when the config was deliberately suppressed:
     * a version that already caused a self-healing rollback is never re-applied, so a mirror still
     * serving the broken document cannot undo the recovery. Bump `configVersion` after fixing it.
     */
    suspend fun saveLiveConfig(config: RemoteAppConfig, syncedAtMillis: Long): Boolean {
        val clean = LiveConfigRegistry.sanitizeConfig(config)
        if (LiveConfigRegistry.isExpired(clean)) {
            AppLog.w("Refusing to persist expired live config v${clean.configVersion}")
            return false
        }
        val revertedVersion = currentRevertedVersion()
        if (clean.configVersion <= revertedVersion) {
            AppLog.w(
                "Suppressing live config v${clean.configVersion}; v$revertedVersion was rolled back"
            )
            return false
        }
        val encoded = json.encodeToString(clean)
        dataStore.edit { prefs ->
            prefs[Keys.LIVE_CONFIG_JSON] = encoded
            prefs[Keys.LIVE_CONFIG_LAST_SYNC] = syncedAtMillis
            prefs[Keys.LIVE_CONFIG_FAILURE_STREAK] = 0
        }
        LiveConfigRegistry.applyConfig(clean)
        return true
    }

    suspend fun resetLiveConfig() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.LIVE_CONFIG_JSON)
            prefs.remove(Keys.LIVE_CONFIG_LAST_SYNC)
            prefs.remove(Keys.LIVE_CONFIG_FAILURE_STREAK)
            // An explicit reset is the user overriding the guard, so allow the same version again.
            prefs.remove(Keys.LIVE_CONFIG_REVERTED_VERSION)
        }
        LiveConfigRegistry.resetToDefault()
    }

    suspend fun currentRevertedVersion(): Int =
        runCatching { safeDataFlow.first()[Keys.LIVE_CONFIG_REVERTED_VERSION] }.getOrNull() ?: 0

    /**
     * Records the outcome of a full market refresh and performs the self-healing rollback when
     * [liveConfigFailureThreshold] consecutive refreshes produced no live data at all.
     *
     * @return `true` when the remote config was rolled back by this call.
     */
    suspend fun recordMarketRefreshOutcome(success: Boolean): Boolean {
        if (success) {
            val streak = runCatching {
                safeDataFlow.first()[Keys.LIVE_CONFIG_FAILURE_STREAK]
            }.getOrNull() ?: 0
            if (streak != 0) {
                dataStore.edit { prefs -> prefs[Keys.LIVE_CONFIG_FAILURE_STREAK] = 0 }
            }
            return false
        }

        val active = LiveConfigRegistry.currentConfig()
        if (active.isBuiltInDefault) {
            // Nothing remote is applied, so there is nothing that could be "fixed" by a rollback.
            return false
        }

        val streak = (runCatching {
            safeDataFlow.first()[Keys.LIVE_CONFIG_FAILURE_STREAK]
        }.getOrNull() ?: 0) + 1
        if (streak < liveConfigFailureThreshold) {
            dataStore.edit { prefs -> prefs[Keys.LIVE_CONFIG_FAILURE_STREAK] = streak }
            return false
        }

        AppLog.w(
            "Rolling back live config v${active.configVersion} after $streak failed refreshes"
        )
        dataStore.edit { prefs ->
            prefs.remove(Keys.LIVE_CONFIG_JSON)
            prefs.remove(Keys.LIVE_CONFIG_LAST_SYNC)
            prefs[Keys.LIVE_CONFIG_FAILURE_STREAK] = 0
            prefs[Keys.LIVE_CONFIG_REVERTED_VERSION] = active.configVersion
        }
        LiveConfigRegistry.resetToDefault()
        return true
    }

    suspend fun togglePin(assetId: String): Set<String> {
        var updated: Set<String> = emptySet()
        dataStore.edit { prefs ->
            val current = prefs[Keys.PINNED_IDS] ?: AppPreferences.DEFAULT_PINNED_IDS
            updated = if (assetId in current) current - assetId else current + assetId
            prefs[Keys.PINNED_IDS] = updated
        }
        return updated
    }

    /** Stores the user's added fiats, cleaned the same way the registry will read them. */
    suspend fun setUserFiatCodes(codes: Set<String>) {
        val clean = ir.thepoo7an.chand.network.UserCurrencyRegistry.clean(codes)
        dataStore.edit { prefs ->
            prefs[Keys.USER_FIAT_CODES] = clean
        }
    }

    suspend fun setPinnedIds(assetIds: Set<String>) {
        val clean = assetIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        dataStore.edit { prefs ->
            prefs[Keys.PINNED_IDS] = clean
        }
    }

    suspend fun saveCachedSnapshot(snapshot: CachedMarketSnapshot) = marketCache.saveCachedSnapshot(snapshot)

    suspend fun loadCachedSnapshot(): CachedMarketSnapshot? = marketCache.loadCachedSnapshot()

    /**
     * The Data Saver mode as it is stored right now, read on its own key so a settings flow does not have to
     * decode everything to answer it.
     */
    suspend fun getDataSaverMode(): DataSaverMode =
        runCatching { dataSaverModeFlow.first() }.getOrDefault(DataSaverMode.DEFAULT)

    /** The Data Saver mode alone; `preferencesFlow` no longer has to run a side effect to publish it. */
    val dataSaverModeFlow: Flow<DataSaverMode> = safeDataFlow
        .map { prefs -> DataSaverMode.fromStored(prefs[Keys.DATA_SAVER_MODE]) }
        .distinctUntilChanged()

    /**
     * Publishes the stored Data Saver mode to [DataSaverModeHolder], which the widget and alert schedulers
     * read synchronously because they have no coroutine of their own. Called once per process from the app
     * and widget start-up paths; it used to be a side effect inside [preferencesFlow], so every settings
     * emission (and every market-cache write, before the split) ran it.
     */
    suspend fun hydrateDataSaverMode() {
        DataSaverModeHolder.lastKnown = getDataSaverMode()
    }

    suspend fun setAlertQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.ALERT_QUIET_HOURS_ENABLED] = enabled
            prefs[Keys.ALERT_QUIET_START_HOUR] = startHour.coerceIn(0, 23)
            prefs[Keys.ALERT_QUIET_END_HOUR] = endHour.coerceIn(0, 23)
        }
    }

    suspend fun setAlertsSnoozedUntil(untilMillis: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.ALERTS_SNOOZED_UNTIL] = untilMillis.coerceAtLeast(0L)
        }
    }

    /** Records that a background alert check ran with fresh prices, so the screen can show its age. */
    suspend fun setAlertLastCheckMillis(atMillis: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.ALERT_LAST_CHECK_AT] = atMillis.coerceAtLeast(0L)
        }
    }
}
