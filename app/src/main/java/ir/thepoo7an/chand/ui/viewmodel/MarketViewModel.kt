package ir.thepoo7an.chand.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.AutoRefreshPolicy
import ir.thepoo7an.chand.data.SnapshotPolicy
import ir.thepoo7an.chand.data.SpreadSamplePolicy
import ir.thepoo7an.chand.data.SpreadSummary
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.alerts.PriceAlertEvaluator
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.PriceEvidence
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.model.TimeRange
import java.util.UUID
import ir.thepoo7an.chand.network.AndroidNetworkCostSource
import ir.thepoo7an.chand.network.AppUpdateDownloadState
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverPolicy
import ir.thepoo7an.chand.network.NetworkCostSource
import ir.thepoo7an.chand.network.AppUpdateException
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateInstaller
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.InstallLaunchResult
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.network.RemoteConfigUiState
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.network.UpdateErrorReason
import ir.thepoo7an.chand.network.UpdateSecurityValidator
import ir.thepoo7an.chand.util.AppLog
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class MarketViewModel(
    application: Application,
    private val prefsRepo: PreferencesRepository,
    private val repository: MarketRepository,
    private val autoStart: Boolean = true,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val networkCostSource: NetworkCostSource = AndroidNetworkCostSource(application)
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        prefsRepo = PreferencesRepository(application.applicationContext),
        repository = createDefaultRepository(application.applicationContext),
        autoStart = true
    )

    companion object {
        const val TOMAN_ASSET_ID = "IRT"

        /** An open 24H chart is reloaded after a market refresh once its data is this old. */
        const val OPEN_CHART_RELOAD_MILLIS = 60_000L

        private fun createDefaultRepository(context: android.content.Context): MarketRepository {
            val prefsRepo = PreferencesRepository(context)
            return MarketRepository(context, prefsRepo)
        }

        fun provideFactory(
            application: Application,
            prefsRepo: PreferencesRepository,
            repository: MarketRepository,
            autoStart: Boolean = true
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(MarketViewModel::class.java)) {
                    return MarketViewModel(
                        application = application,
                        prefsRepo = prefsRepo,
                        repository = repository,
                        autoStart = autoStart
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    val preferences: StateFlow<AppPreferences> = repository.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppPreferences()
    )

    val priceAlerts: StateFlow<List<PriceAlert>> = repository.priceAlertsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    /** Persisted provider health; the sources sheet derives "not answering right now" from it. */
    val providerHealth: StateFlow<List<ProviderHealthRecord>> = repository.providerHealthFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val liveConfig: StateFlow<RemoteAppConfig> = repository.remoteConfigFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LiveConfigRegistry.currentConfig()
    )

    private val _liveConfigSyncState = MutableStateFlow<RemoteConfigUiState>(RemoteConfigUiState.Idle)
    val liveConfigSyncState: StateFlow<RemoteConfigUiState> = _liveConfigSyncState.asStateFlow()

    private val _uiState = MutableStateFlow<MarketUiState>(MarketUiState.Loading)
    val uiState: StateFlow<MarketUiState> = _uiState.asStateFlow()

    private val _selectedCategory = MutableStateFlow(AssetCategory.ALL)
    val selectedCategory: StateFlow<AssetCategory> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedAssetForDetail = MutableStateFlow<MarketAsset?>(null)
    val selectedAssetForDetail: StateFlow<MarketAsset?> = _selectedAssetForDetail.asStateFlow()

    private val _selectedAssetForSourceBreakdown = MutableStateFlow<MarketAsset?>(null)
    val selectedAssetForSourceBreakdown: StateFlow<MarketAsset?> = _selectedAssetForSourceBreakdown.asStateFlow()

    private val _selectedTimeRange = MutableStateFlow(TimeRange.H24)
    val selectedTimeRange: StateFlow<TimeRange> = _selectedTimeRange.asStateFlow()

    private val _historyPoints = MutableStateFlow<List<AssetHistoryPoint>>(emptyList())
    val historyPoints: StateFlow<List<AssetHistoryPoint>> = _historyPoints.asStateFlow()

    /**
     * USD/USDT spread for the open detail sheet, built from pairs this device recorded. Null for any
     * asset other than USD and USDT.
     */
    val spreadSummary: StateFlow<SpreadSummary?> = combine(
        _selectedAssetForDetail,
        _selectedTimeRange,
        repository.spreadStore.samples
    ) { asset, range, samples ->
        if (asset != null && isSpreadAsset(asset.id)) {
            SpreadSamplePolicy.summarize(samples, range, clockMillis())
        } else {
            null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _historySourceLabel = MutableStateFlow("")
    val historySourceLabel: StateFlow<String> = _historySourceLabel.asStateFlow()

    /** How the shown history may be read: daily points (no clock time) and the source's real range extremes. */
    private val _historyMeta = MutableStateFlow(HistoryMeta())
    val historyMeta: StateFlow<HistoryMeta> = _historyMeta.asStateFlow()

    /**
     * The last good series per asset and range in this process, so a failed or empty reload (typically the
     * first one after the app comes back from the background) never replaces a chart with nothing.
     */
    private val historyMemory = java.util.concurrent.ConcurrentHashMap<String, AssetHistoryResult>()
    private var historyLoadedAtMillis: Long = 0L

    private val _isHistoryLoading = MutableStateFlow(false)
    val isHistoryLoading: StateFlow<Boolean> = _isHistoryLoading.asStateFlow()

    /**
     * `true` while the data saver held the selected long-range chart back and nothing is cached for it: the
     * detail sheet then offers a button that loads it ([loadDeferredHistory]).
     */
    private val _isHistoryDeferred = MutableStateFlow(false)
    val isHistoryDeferred: StateFlow<Boolean> = _isHistoryDeferred.asStateFlow()

    /** Whether the data saver is active right now (setting x current network); drives the small indicator. */
    val dataSaverActive: StateFlow<Boolean> = combine(
        repository.preferencesFlow.map { it.dataSaverMode }.distinctUntilChanged(),
        networkCostSource.updates
    ) { mode, cost -> DataSaverPolicy.isActive(mode, cost) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    private val _updateBannerDismissed = MutableStateFlow(false)
    val updateBannerDismissed: StateFlow<Boolean> = _updateBannerDismissed.asStateFlow()

    private val _updateDownloadState = MutableStateFlow<AppUpdateDownloadState>(AppUpdateDownloadState.Idle)
    val updateDownloadState: StateFlow<AppUpdateDownloadState> = _updateDownloadState.asStateFlow()

    private val _installApkRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val installApkRequests: SharedFlow<String> = _installApkRequests.asSharedFlow()

    // Converter State
    private val _fromAssetId = MutableStateFlow("USD")
    val fromAssetId: StateFlow<String> = _fromAssetId.asStateFlow()

    private val _toAssetId = MutableStateFlow(TOMAN_ASSET_ID)
    val toAssetId: StateFlow<String> = _toAssetId.asStateFlow()

    private val _converterInput = MutableStateFlow("100")
    val converterInput: StateFlow<String> = _converterInput.asStateFlow()

    /**
     * The pair the converter shows and acts on. A saved id that is no longer usable (asset dropped
     * from the list or priceless) resolves through [ConverterAssetResolver]; while nothing usable is
     * loaded the saved ids pass through unchanged. Once the prices settle, [reconcileConverterSelection]
     * writes the resolved pair back into [fromAssetId]/[toAssetId], so both always agree.
     */
    val converterAssetIds: StateFlow<ConverterAssetIds> = combine(
        _fromAssetId,
        _toAssetId,
        _uiState
    ) { from, to, state ->
        ConverterAssetResolver.resolve(from, to, usableConverterIds(state)) ?: ConverterAssetIds(from, to)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ConverterAssetIds(_fromAssetId.value, _toAssetId.value)
    )

    val filteredAssets: StateFlow<List<MarketAsset>> = combine(
        _uiState,
        preferences,
        _selectedCategory,
        _searchQuery
    ) { state, prefs, category, query ->
        val ready = state as? MarketUiState.Ready ?: return@combine emptyList()
        val q = query.trim().lowercase()
        ready.assets
            .filter { asset ->
                val matchesCat = when (category) {
                    AssetCategory.ALL -> true
                    AssetCategory.PINNED -> asset.id in prefs.pinnedIds
                    else -> asset.category == category
                }
                val matchesQuery = q.isEmpty() ||
                    asset.nameFa.lowercase().contains(q) ||
                    asset.nameEn.lowercase().contains(q) ||
                    asset.symbol.lowercase().contains(q) ||
                    asset.id.lowercase().contains(q)
                matchesCat && matchesQuery
            }
            .sortedByDescending { it.id in prefs.pinnedIds }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private var pollingJob: Job? = null
    private var refreshJob: Job? = null
    private var historyJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var pendingInstallAfterPermission: Boolean = false

    init {
        observeConverterSelection()
        if (autoStart) {
            loadInitialData()
            observeNetworkRestoration()
            syncLiveConfigSilently()
            checkForUpdatesSilently()
            viewModelScope.launch {
                val existingAlerts = runCatching { repository.getPriceAlerts() }.getOrDefault(emptyList())
                repository.syncAlertSchedule(existingAlerts)
            }
        }
    }

    /**
     * Persists the resolved converter pair once real prices have settled (a Ready list with priced
     * assets that is not mid-refresh). Loading, error and empty states never touch the saved ids,
     * and a cached snapshot that is still being revalidated waits for the fresh list first.
     * Only [_uiState] is observed and ids are written only when they change, so this cannot loop.
     */
    private fun observeConverterSelection() {
        viewModelScope.launch {
            _uiState.collect { state ->
                if (state is MarketUiState.Ready && !state.isRefreshing) {
                    reconcileConverterSelection(state)
                }
            }
        }
    }

    private fun usableConverterIds(state: MarketUiState): List<String> =
        (state as? MarketUiState.Ready)?.assets.orEmpty()
            .filter { it.priceToman > 0.0 }
            .map { it.id }

    /** The pair the converter currently shows; actions start from it, never from a hidden saved id. */
    private fun effectiveConverterIds(): ConverterAssetIds =
        ConverterAssetResolver.resolve(_fromAssetId.value, _toAssetId.value, usableConverterIds(_uiState.value))
            ?: ConverterAssetIds(_fromAssetId.value, _toAssetId.value)

    private fun reconcileConverterSelection(state: MarketUiState) {
        val resolved = ConverterAssetResolver.resolve(
            _fromAssetId.value,
            _toAssetId.value,
            usableConverterIds(state)
        ) ?: return
        if (resolved.fromId != _fromAssetId.value) _fromAssetId.value = resolved.fromId
        if (resolved.toId != _toAssetId.value) _toAssetId.value = resolved.toId
    }

    private fun observeNetworkRestoration() {
        viewModelScope.launch {
            WidgetSyncCoordinator.networkRestoredEvents.collect {
                refreshNow(silent = true)
            }
        }
    }

    private fun syncLiveConfigSilently() {
        viewModelScope.launch {
            try {
                val prefs = prefsRepo.preferencesFlow.first()
                val result = repository.syncLiveConfig(
                    repoSlug = prefs.githubRepoSlug,
                    customUrl = prefs.liveConfigUrl
                )
                if (result is RemoteConfigSyncResult.Applied) {
                    _liveConfigSyncState.value = RemoteConfigUiState.Synced(
                        configVersion = result.config.configVersion,
                        syncedAtMillis = result.syncedAtMillis,
                        versionChanged = result.versionChanged
                    )
                    if (result.versionChanged) {
                        refreshNow(silent = true)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // Silent remote config sync must never disrupt startup, but it must be diagnosable.
                AppLog.w("Background live-config sync failed", t)
            }
        }
    }

    private fun updateTagFor(info: AppUpdateInfo): String =
        "${info.latestVersionName}#${info.latestVersionCode ?: 0}"

    private fun checkForUpdatesSilently() {
        if (!DistributionChannel.selfUpdateEnabled) return
        viewModelScope.launch {
            try {
                val cfg = repository.hydrateLiveConfig()
                if (!cfg.features.enableInAppApkUpdates) return@launch
                val prefs = prefsRepo.preferencesFlow.first()
                val slug = prefs.githubRepoSlug
                if (slug.isNotBlank()) {
                    val res = repository.checkForUpdate(slug)
                    if (res is AppUpdateState.UpdateAvailable) {
                        _updateState.value = res
                        _updateBannerDismissed.value = (updateTagFor(res.info) == prefs.dismissedUpdateTag)
                        syncCachedApkDownloadState(res.info)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // Silent background check must never crash startup, but it must be diagnosable.
                AppLog.w("Background update check failed", t)
            }
        }
    }

    /**
     * Cache-first start: the persisted snapshot is rendered immediately and the network is only
     * consulted when it is actually stale. A snapshot younger than
     * [SnapshotPolicy.SOFT_TTL_MS] means the process was just killed and remounted, so firing
     * another multi-provider fetch would be pure waste — the auto-refresh loop (and the widget
     * sync) revalidate on their own cadence.
     */
    fun loadInitialData() {
        viewModelScope.launch {
            var servesFreshCache = false
            try {
                repository.hydrateLiveConfig()
                val cached = repository.loadCached()
                if (cached != null && cached.assets.isNotEmpty()) {
                    servesFreshCache = SnapshotPolicy.isFresh(cached.updatedAtMillis, clockMillis())
                    _uiState.value = MarketUiState.Ready(
                        // The snapshot is what we are *serving*, so the state keeps saying CACHED; each
                        // asset keeps the verdict of the quotes it was built from. Rewriting them all to
                        // CACHED is exactly what made the sheet claim a cached price while its own rows
                        // reported stale provider observations.
                        assets = cached.assets.map { asset ->
                            val evidence = PriceEvidence.derive(
                                asset = asset,
                                nowMillis = clockMillis(),
                                maxAgeMillis = MarketValidationConfig.liveMaxAgeMillisFor(asset.category),
                                servedFromCacheAtMillis = cached.updatedAtMillis
                            )
                            asset.copy(
                                freshness = evidence.status,
                                servedFromCacheAtMillis = cached.updatedAtMillis
                            )
                        },
                        lastUpdatedMillis = cached.updatedAtMillis,
                        isRefreshing = !servesFreshCache,
                        sourceSummary = cached.sourceSummary,
                        freshness = DataFreshness.CACHED
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Ignore corrupted/missing cache on first launch
            }
            if (servesFreshCache) {
                AppLog.d("Skipping the startup refresh: the cached snapshot is still fresh")
                return@launch
            }
            refreshNow(silent = false)
        }
    }

    fun startAutoRefresh() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            combine(
                preferences.map { it.refreshIntervalSeconds },
                liveConfig.map { it.features.minAutoRefreshSeconds }
            ) { intervalSec, minIntervalSec ->
                if (intervalSec <= 0) 0 else maxOf(intervalSec, minIntervalSec)
            }
                .distinctUntilChanged()
                .collectLatest { effectiveIntervalSec ->
                    if (effectiveIntervalSec <= 0) return@collectLatest
                    val intervalMillis = effectiveIntervalSec * 1000L
                    // First poll is due one interval after the prices on screen were fetched (at once after a
                    // long background stay), not one full interval after the resume.
                    var nextDelayMillis = AutoRefreshPolicy.firstDelayMillis(
                        intervalMillis = intervalMillis,
                        lastUpdatedMillis = (_uiState.value as? MarketUiState.Ready)?.lastUpdatedMillis,
                        nowMillis = clockMillis()
                    )
                    while (isActive) {
                        delay(nextDelayMillis)
                        refreshNow(silent = true)
                        nextDelayMillis = intervalMillis
                    }
                }
        }
    }

    fun stopAutoRefresh() {
        pollingJob?.cancel()
        pollingJob = null
    }

    fun refreshNow(silent: Boolean = false) {
        if (!silent) {
            _uiState.update { state ->
                when (state) {
                    is MarketUiState.Ready -> state.copy(isRefreshing = true)
                    is MarketUiState.Error -> MarketUiState.Loading
                    MarketUiState.Loading -> state
                }
            }
        }

        if (refreshJob?.isActive == true) {
            return
        }

        refreshJob = viewModelScope.launch {
            try {
                val sync = try {
                    // The list shows the new prices as soon as they are saved; widgets redraw in the background.
                    repository.refreshMarket(manualBypass = !silent, awaitWidgetUpdate = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AppLog.e("Market refresh failed", t)
                    null
                }

                val existingReady = _uiState.value as? MarketUiState.Ready
                val existingHasUsableCache = existingReady?.assets?.any { it.hasUsablePrimaryPrice } == true
                val incomingUsable = sync != null && sync.assets.isNotEmpty() &&
                    (sync.freshness != DataFreshness.UNAVAILABLE || !existingHasUsableCache)

                if (incomingUsable && sync != null) {
                    _uiState.value = MarketUiState.Ready(
                        // A revalidated payload is no longer "served from the snapshot".
                        assets = sync.assets.map { it.copy(servedFromCacheAtMillis = 0L) },
                        lastUpdatedMillis = sync.updatedAtMillis,
                        isRefreshing = false,
                        sourceSummary = sync.sourceSummary,
                        freshness = sync.freshness,
                        errorBanner = when {
                            sync.freshness == DataFreshness.LIVE -> null
                            sync.freshness == DataFreshness.DELAYED -> "delayed"
                            sync.sourceSummary.contains(TomanRateBasis.OFFLINE_REFERENCE.labelEn) -> "offline_reference"
                            else -> "offline"
                        }
                    )
                    _selectedAssetForDetail.update { openAsset ->
                        openAsset?.let { asset -> sync.assets.firstOrNull { it.id == asset.id } ?: asset }
                    }
                    _selectedAssetForSourceBreakdown.update { openAsset ->
                        openAsset?.let { asset -> sync.assets.firstOrNull { it.id == asset.id } ?: asset }
                    }
                    reloadOpenHistoryIfStale()
                } else {
                    _uiState.update { state ->
                        when (state) {
                            is MarketUiState.Ready -> state.copy(
                                isRefreshing = false,
                                freshness = DataFreshness.CACHED,
                                errorBanner = "offline"
                            )
                            is MarketUiState.Error, MarketUiState.Loading -> MarketUiState.Error("network_unavailable")
                        }
                    }
                }
            } finally {
                _uiState.update { state ->
                    if (state is MarketUiState.Ready && state.isRefreshing) {
                        state.copy(isRefreshing = false)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun selectCategory(category: AssetCategory) {
        _selectedCategory.value = category
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun togglePin(assetId: String) {
        viewModelScope.launch {
            repository.togglePin(assetId)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            repository.setThemeMode(mode)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            repository.setLanguage(language)
        }
    }

    fun setUsePersianDigits(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUsePersianDigits(enabled)
        }
    }

    fun setIsGridView(isGrid: Boolean) {
        viewModelScope.launch {
            repository.setIsGridView(isGrid)
        }
    }

    fun setDataSaverMode(mode: DataSaverMode) {
        viewModelScope.launch {
            repository.setDataSaverMode(mode)
        }
    }

    fun setRefreshInterval(seconds: Int) {
        viewModelScope.launch {
            repository.setRefreshInterval(seconds)
        }
    }

    fun setWidgetTranslucent(enabled: Boolean) {
        viewModelScope.launch {
            repository.setWidgetTranslucent(enabled)
        }
    }

    fun setWidgetOpacityPercent(percent: Int) {
        viewModelScope.launch {
            repository.setWidgetOpacityPercent(percent)
        }
    }

    fun setWidgetHeroAssetId(assetId: String) {
        viewModelScope.launch {
            repository.setWidgetHeroAssetId(assetId)
        }
    }

    fun setShowSupportCard(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShowSupportCard(enabled)
        }
    }

    fun toggleComparisonAsset(assetId: String) {
        viewModelScope.launch {
            repository.toggleComparisonAsset(assetId)
        }
    }

    fun upsertPriceAlert(
        existingId: String?,
        assetId: String,
        upperBoundToman: Double?,
        lowerBoundToman: Double?,
        isEnabled: Boolean = true
    ) {
        val cleanUpper = upperBoundToman?.takeIf { it.isFinite() && it > 0.0 }
        val cleanLower = lowerBoundToman?.takeIf { it.isFinite() && it > 0.0 }
        val candidate = PriceAlert(
            id = existingId ?: UUID.randomUUID().toString(),
            assetId = assetId,
            upperBoundToman = cleanUpper,
            lowerBoundToman = cleanLower,
            isEnabled = isEnabled,
            triggeredUpper = false,
            triggeredLower = false,
            lastTriggeredAtMillis = 0L,
            createdAtMillis = System.currentTimeMillis()
        )
        if (!candidate.hasValidBounds) return
        viewModelScope.launch {
            val current = repository.getPriceAlerts().toMutableList()
            val idx = current.indexOfFirst { it.id == candidate.id }
            if (idx >= 0) {
                current[idx] = candidate.copy(createdAtMillis = current[idx].createdAtMillis)
            } else {
                current.add(0, candidate)
            }
            repository.savePriceAlerts(current)
        }
    }

    fun deletePriceAlert(alertId: String) {
        viewModelScope.launch {
            val updated = repository.getPriceAlerts().filterNot { it.id == alertId }
            repository.savePriceAlerts(updated)
        }
    }

    fun togglePriceAlertEnabled(alertId: String) {
        viewModelScope.launch {
            val updated = repository.getPriceAlerts().map { alert ->
                if (alert.id == alertId) alert.copy(isEnabled = !alert.isEnabled) else alert
            }
            repository.savePriceAlerts(updated)
        }
    }

    fun rearmPriceAlert(alertId: String) {
        viewModelScope.launch {
            val updated = repository.getPriceAlerts().map { alert ->
                if (alert.id == alertId) PriceAlertEvaluator.rearm(alert) else alert
            }
            repository.savePriceAlerts(updated)
        }
    }

    suspend fun sendTestPriceAlert(): Boolean = repository.sendTestAlert()

    fun setGithubRepoSlug(slug: String) {
        val trimmed = slug.trim()
        val changed = trimmed != preferences.value.githubRepoSlug
        viewModelScope.launch {
            repository.setGithubRepoSlug(trimmed)
        }
        if (changed) {
            updateDownloadJob?.cancel()
            updateDownloadJob = null
            pendingInstallAfterPermission = false
            _updateState.value = AppUpdateState.Idle
            _updateDownloadState.value = AppUpdateDownloadState.Idle
            _liveConfigSyncState.value = RemoteConfigUiState.Idle
        }
    }

    fun setLiveConfigUrl(url: String) {
        viewModelScope.launch {
            repository.setLiveConfigUrl(url)
        }
    }

    fun syncLiveConfigNow(customUrlOverride: String? = null, repoOverride: String? = null) {
        viewModelScope.launch {
            val targetRepo = (repoOverride ?: preferences.value.githubRepoSlug).trim()
            val targetUrl = (customUrlOverride ?: preferences.value.liveConfigUrl).trim()
            if (repoOverride != null && targetRepo != preferences.value.githubRepoSlug) {
                repository.setGithubRepoSlug(targetRepo)
            }
            if (customUrlOverride != null && targetUrl != preferences.value.liveConfigUrl) {
                repository.setLiveConfigUrl(targetUrl)
            }
            _liveConfigSyncState.value = RemoteConfigUiState.Syncing
            val result = try {
                repository.syncLiveConfig(repoSlug = targetRepo, customUrl = targetUrl)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                RemoteConfigSyncResult.Error(t.message ?: "sync_failed")
            }
            when (result) {
                is RemoteConfigSyncResult.Applied -> {
                    _liveConfigSyncState.value = RemoteConfigUiState.Synced(
                        configVersion = result.config.configVersion,
                        syncedAtMillis = result.syncedAtMillis,
                        versionChanged = result.versionChanged
                    )
                    refreshNow(silent = true)
                }
                is RemoteConfigSyncResult.NotConfiguredOrMissing -> {
                    _liveConfigSyncState.value = RemoteConfigUiState.NoRemoteConfigYet(System.currentTimeMillis())
                }
                is RemoteConfigSyncResult.IncompatibleVersion -> {
                    _liveConfigSyncState.value = RemoteConfigUiState.Incompatible(result.minAppVersionCode)
                }
                is RemoteConfigSyncResult.Error -> {
                    _liveConfigSyncState.value = RemoteConfigUiState.Error(result.reason)
                }
            }
        }
    }

    fun resetLiveConfig() {
        viewModelScope.launch {
            repository.resetLiveConfig()
            _liveConfigSyncState.value = RemoteConfigUiState.Idle
            refreshNow(silent = true)
        }
    }

    fun dismissLiveNotice(noticeId: String) {
        if (noticeId.isBlank()) return
        viewModelScope.launch {
            repository.setDismissedLiveNoticeId(noticeId)
        }
    }

    fun checkForUpdates(repoOverride: String? = null) {
        if (!DistributionChannel.selfUpdateEnabled) return
        viewModelScope.launch {
            val targetRepo = (repoOverride ?: preferences.value.githubRepoSlug).trim()
            if (repoOverride != null && repoOverride.trim() != preferences.value.githubRepoSlug) {
                repository.setGithubRepoSlug(targetRepo)
            }
            _updateState.value = AppUpdateState.Checking
            _updateBannerDismissed.value = false
            val result = try {
                repository.checkForUpdate(targetRepo)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val reason = when (t) {
                    is AppUpdateException -> t.reason
                    is SSLException -> UpdateErrorReason.HTTPS_VALIDATION_FAILED
                    else -> UpdateErrorReason.NETWORK_FAILURE
                }
                AppUpdateState.Error(reason.code, reason)
            }
            _updateState.value = result
            if (result is AppUpdateState.UpdateAvailable) {
                syncCachedApkDownloadState(result.info)
            } else {
                updateDownloadJob?.cancel()
                _updateDownloadState.value = AppUpdateDownloadState.Idle
            }
        }
    }

    private fun syncCachedApkDownloadState(info: AppUpdateInfo) {
        val currentDownload = _updateDownloadState.value
        if (currentDownload is AppUpdateDownloadState.Downloading) return
        val appContext = getApplication<Application>().applicationContext
        val existingApk = AppUpdateInstaller.findAlreadyDownloadedApk(appContext, info)
        if (existingApk != null) {
            _updateDownloadState.value = AppUpdateDownloadState.ReadyToInstall(
                info = info,
                apkFilePath = existingApk.absolutePath,
                fileSizeBytes = existingApk.length()
            )
        } else if (currentDownload is AppUpdateDownloadState.ReadyToInstall &&
            !currentDownload.info.isSameReleaseAs(info)
        ) {
            _updateDownloadState.value = AppUpdateDownloadState.Idle
        }
    }

    fun startInAppUpdateDownload(info: AppUpdateInfo) {
        if (!DistributionChannel.selfUpdateEnabled) return
        val currentDownloading = _updateDownloadState.value as? AppUpdateDownloadState.Downloading
        if (updateDownloadJob?.isActive == true &&
            currentDownloading?.info?.latestVersionName == info.latestVersionName &&
            currentDownloading.info.latestVersionCode == info.latestVersionCode
        ) {
            return
        }

        if (!info.hasVerifiedMetadata || !UpdateSecurityValidator.isValidSha256Hex(info.expectedSha256)) {
            _updateDownloadState.value = AppUpdateDownloadState.Error(
                info = info,
                errorCode = UpdateErrorReason.METADATA_INVALID.code,
                reason = UpdateErrorReason.METADATA_INVALID
            )
            return
        }

        val appContext = getApplication<Application>().applicationContext
        val existingReady = AppUpdateInstaller.findAlreadyDownloadedApk(appContext, info)
        if (existingReady != null) {
            _updateDownloadState.value = AppUpdateDownloadState.ReadyToInstall(
                info = info,
                apkFilePath = existingReady.absolutePath,
                fileSizeBytes = existingReady.length()
            )
            _installApkRequests.tryEmit(existingReady.absolutePath)
            return
        }

        updateDownloadJob?.cancel()
        val destFile = AppUpdateInstaller.targetApkFile(appContext, info)
        _updateDownloadState.value = AppUpdateDownloadState.Downloading(
            info = info,
            downloadedBytes = 0L,
            totalBytes = info.matchedApkSizeBytes
        )

        updateDownloadJob = viewModelScope.launch {
            try {
                AppUpdateInstaller.cleanupStaleApks(appContext, keepFile = destFile)
                val downloaded = repository.downloadUpdateApk(
                    info = info,
                    destinationFile = destFile
                ) { bytes, total ->
                    _updateDownloadState.value = AppUpdateDownloadState.Downloading(
                        info = info,
                        downloadedBytes = bytes,
                        totalBytes = total
                    )
                }
                _updateDownloadState.value = AppUpdateDownloadState.ReadyToInstall(
                    info = info,
                    apkFilePath = downloaded.absolutePath,
                    fileSizeBytes = downloaded.length()
                )
                _installApkRequests.tryEmit(downloaded.absolutePath)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val reason = when (t) {
                    is AppUpdateException -> t.reason
                    is SSLException -> UpdateErrorReason.HTTPS_VALIDATION_FAILED
                    else -> if (UpdateSecurityValidator.isInsufficientStorageCause(t)) {
                        UpdateErrorReason.INSUFFICIENT_STORAGE
                    } else {
                        UpdateErrorReason.NETWORK_FAILURE
                    }
                }
                _updateDownloadState.value = AppUpdateDownloadState.Error(
                    info = info,
                    errorCode = reason.code,
                    reason = reason
                )
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        pendingInstallAfterPermission = false
        _updateDownloadState.value = AppUpdateDownloadState.Idle
    }

    fun markAwaitingInstallPermission() {
        pendingInstallAfterPermission = true
    }

    fun handleResumeForPendingInstall() {
        if (!pendingInstallAfterPermission) return
        val ready = _updateDownloadState.value as? AppUpdateDownloadState.ReadyToInstall ?: run {
            pendingInstallAfterPermission = false
            return
        }
        val appContext = getApplication<Application>().applicationContext
        if (AppUpdateInstaller.canRequestPackageInstalls(appContext)) {
            pendingInstallAfterPermission = false
            val file = File(ready.apkFilePath)
            if (file.exists()) {
                _installApkRequests.tryEmit(ready.apkFilePath)
            } else {
                _updateDownloadState.value = AppUpdateDownloadState.Error(
                    info = ready.info,
                    errorCode = UpdateErrorReason.INCOMPLETE_DOWNLOAD.code,
                    reason = UpdateErrorReason.INCOMPLETE_DOWNLOAD
                )
            }
        }
    }

    fun handleInstallLaunchResult(result: InstallLaunchResult, info: AppUpdateInfo) {
        when (result) {
            InstallLaunchResult.LAUNCHED_INSTALLER -> {
                pendingInstallAfterPermission = false
            }
            InstallLaunchResult.NEEDS_UNKNOWN_SOURCES_PERMISSION -> {
                pendingInstallAfterPermission = true
            }
            InstallLaunchResult.FILE_MISSING,
            InstallLaunchResult.CHECKSUM_MISMATCH,
            InstallLaunchResult.CORRUPTED_APK,
            InstallLaunchResult.WRONG_PACKAGE_NAME,
            InstallLaunchResult.OLDER_OR_EQUAL_VERSION,
            InstallLaunchResult.UNEXPECTED_SIGNER,
            InstallLaunchResult.FAILED -> {
                pendingInstallAfterPermission = false
                val reason = result.toUpdateErrorReason() ?: UpdateErrorReason.INSTALL_FAILED
                _updateDownloadState.value = AppUpdateDownloadState.Error(
                    info = info,
                    errorCode = reason.code,
                    reason = reason
                )
            }
        }
    }

    fun openUpdateCatalog() {
        _updateBannerDismissed.value = false
    }

    fun dismissUpdateBanner() {
        _updateBannerDismissed.value = true
        val info = (_updateState.value as? AppUpdateState.UpdateAvailable)?.info ?: return
        val tag = updateTagFor(info)
        viewModelScope.launch {
            repository.setDismissedUpdateTag(tag)
        }
    }

    fun openAssetDetail(asset: MarketAsset) {
        _selectedAssetForDetail.value = asset
        _selectedTimeRange.value = TimeRange.H24
        showRememberedHistory(asset.id, TimeRange.H24)
        loadHistoryFor(asset, TimeRange.H24, forceRefresh = false)
        if (isSpreadAsset(asset.id)) {
            // The widget worker records pairs in its own process; pick those up.
            viewModelScope.launch {
                runCatching { repository.spreadStore.reload(clockMillis()) }
                    .onFailure { AppLog.w("Could not load spread samples", it) }
            }
        }
    }

    /**
     * Opens the detail sheet of the asset a widget row pointed at. Returns false while that asset is
     * not loaded yet, so the caller can try again once the market state is ready.
     */
    fun openAssetDetailById(assetId: String): Boolean {
        val asset = (_uiState.value as? MarketUiState.Ready)?.assets?.firstOrNull { it.id == assetId }
            ?: return false
        openAssetDetail(asset)
        return true
    }

    private fun isSpreadAsset(id: String): Boolean =
        id == SpreadSamplePolicy.USD_ID || id == SpreadSamplePolicy.USDT_ID

    fun closeAssetDetail() {
        _selectedAssetForDetail.value = null
        _isHistoryDeferred.value = false
        historyJob?.cancel()
    }

    fun openSourceBreakdown(asset: MarketAsset) {
        _selectedAssetForSourceBreakdown.value = asset
    }

    fun closeSourceBreakdown() {
        _selectedAssetForSourceBreakdown.value = null
    }

    fun selectTimeRange(range: TimeRange) {
        _selectedTimeRange.value = range
        val asset = _selectedAssetForDetail.value ?: return
        showRememberedHistory(asset.id, range)
        loadHistoryFor(asset, range, forceRefresh = false)
    }

    /**
     * Called when the app comes back to the foreground: the open chart is reloaded, keeping what it shows
     * until a good series arrives. (Before, nothing reloaded it, and a reload that failed blanked it.)
     */
    fun onAppResumed() {
        val asset = _selectedAssetForDetail.value ?: return
        loadHistoryFor(asset, _selectedTimeRange.value, forceRefresh = false)
    }

    /** After a market refresh, an open 24H chart is reloaded once its data is a minute old. */
    private fun reloadOpenHistoryIfStale() {
        val asset = _selectedAssetForDetail.value ?: return
        if (_selectedTimeRange.value != TimeRange.H24) return
        if (historyJob?.isActive == true) return
        if (clockMillis() - historyLoadedAtMillis < OPEN_CHART_RELOAD_MILLIS) return
        loadHistoryFor(asset, TimeRange.H24, forceRefresh = false)
    }

    private fun historyKey(assetId: String, range: TimeRange) = "$assetId|${range.name}"

    private fun showRememberedHistory(assetId: String, range: TimeRange) {
        val remembered = historyMemory[historyKey(assetId, range)]
        _historyPoints.value = remembered?.points.orEmpty()
        _historySourceLabel.value = remembered?.sourceLabel.orEmpty()
        _historyMeta.value = remembered?.let { HistoryMeta(it.dailyPoints, it.rangeHigh, it.rangeLow) } ?: HistoryMeta()
    }

    fun retryHistory() {
        val asset = _selectedAssetForDetail.value ?: return
        loadHistoryFor(asset, _selectedTimeRange.value, forceRefresh = true)
    }

    /** The user tapped "load chart" on a long-range chart the data saver held back: download it now. */
    fun loadDeferredHistory() {
        val asset = _selectedAssetForDetail.value ?: return
        loadHistoryFor(asset, _selectedTimeRange.value, forceRefresh = false, explicit = true)
    }

    /**
     * Loads the chart of [asset] over [range]. An automatic load ([explicit] and [forceRefresh] both
     * false: opening the sheet, picking a range, coming back to the app) of a long range is cache-only
     * while the data saver is active; a retry or the "load chart" button always downloads.
     */
    private fun loadHistoryFor(
        asset: MarketAsset,
        range: TimeRange,
        forceRefresh: Boolean,
        explicit: Boolean = false
    ) {
        val allowNetwork = explicit || forceRefresh || runCatching {
            DataSaverPolicy.shouldAutoFetchHistory(range, preferences.value.dataSaverMode, networkCostSource.current())
        }.getOrDefault(true)
        if (allowNetwork) _isHistoryDeferred.value = false
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            _isHistoryLoading.value = true
            try {
                val result = repository.fetchHistory(
                    asset,
                    range,
                    forceRefresh = forceRefresh,
                    allowNetwork = allowNetwork
                )
                // The sheet may have moved on (another asset or range) while this was loading.
                if (_selectedAssetForDetail.value?.id != asset.id || _selectedTimeRange.value != range) return@launch
                if (!allowNetwork) {
                    val haveSeries = result.points.size >= 2 || _historyPoints.value.size >= 2
                    _isHistoryDeferred.value = !haveSeries
                    if (result.points.size >= 2) {
                        historyMemory[historyKey(asset.id, range)] = result
                        _historyPoints.value = result.points
                        _historySourceLabel.value = result.sourceLabel
                        _historyMeta.value = HistoryMeta(result.dailyPoints, result.rangeHigh, result.rangeLow)
                    }
                    // Not a fresh load: keep historyLoadedAtMillis so a later explicit load is not skipped.
                    return@launch
                }
                historyLoadedAtMillis = clockMillis()
                if (result.points.size >= 2) {
                    historyMemory[historyKey(asset.id, range)] = result
                    _historyPoints.value = result.points
                    _historySourceLabel.value = result.sourceLabel
                    _historyMeta.value = HistoryMeta(result.dailyPoints, result.rangeHigh, result.rangeLow)
                } else if (_historyPoints.value.size < 2) {
                    // Nothing better is shown: show what exists (possibly a single real point, or nothing).
                    _historyPoints.value = result.points
                    _historySourceLabel.value = result.sourceLabel
                    _historyMeta.value = HistoryMeta(result.dailyPoints, result.rangeHigh, result.rangeLow)
                }
                // else: keep the good series on screen; an empty reload never replaces it.
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLog.w("History load failed for ${asset.id} ${range.name}; keeping what is shown", t)
            } finally {
                _isHistoryLoading.value = false
            }
        }
    }

    // Converter actions
    fun setFromAsset(assetId: String) {
        val current = effectiveConverterIds()
        _toAssetId.value = if (assetId == current.toId) current.fromId else current.toId
        _fromAssetId.value = assetId
    }

    fun setToAsset(assetId: String) {
        val current = effectiveConverterIds()
        _fromAssetId.value = if (assetId == current.fromId) current.toId else current.fromId
        _toAssetId.value = assetId
    }

    fun prepareConverterForAsset(assetId: String) {
        _fromAssetId.value = assetId
        _toAssetId.value = TOMAN_ASSET_ID
        _converterInput.value = "1"
    }

    fun swapConverterAssets() {
        val current = effectiveConverterIds()
        _fromAssetId.value = current.toId
        _toAssetId.value = current.fromId
    }

    fun setConverterPreset(value: String) {
        _converterInput.value = value
    }

    fun onKeypadPress(key: String) {
        val current = _converterInput.value
        when (key) {
            "C" -> _converterInput.value = "0"
            "BACKSPACE" -> {
                _converterInput.value = if (current.length <= 1) "0" else current.dropLast(1)
            }
            "." -> {
                if (!current.contains(".") && current.length < 15) {
                    _converterInput.value = if (current.isEmpty()) "0." else "$current."
                }
            }
            "000" -> {
                if (current.isEmpty() || current == "0") {
                    _converterInput.value = "0"
                    return
                }
                if (current.length + 3 <= 16) {
                    _converterInput.value = current + "000"
                }
            }
            else -> {
                if (key.length != 1 || !key[0].isDigit()) return
                if (current.length >= 16) return
                _converterInput.value = if (current.isEmpty() || current == "0") key else current + key
            }
        }
    }
}

/** See [MarketViewModel.historyMeta]. */
data class HistoryMeta(
    val dailyPoints: Boolean = false,
    val rangeHigh: Double? = null,
    val rangeLow: Double? = null
)
