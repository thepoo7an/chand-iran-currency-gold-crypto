package ir.thepoo7an.chand.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ir.thepoo7an.chand.data.LocalBackupImportMode
import ir.thepoo7an.chand.data.LocalBackupImportSummary
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.AutoRefreshPolicy
import ir.thepoo7an.chand.data.PortfolioHistoryCalculator
import ir.thepoo7an.chand.data.PortfolioHistoryPoint
import ir.thepoo7an.chand.data.PortfolioHistoryResult
import ir.thepoo7an.chand.data.PortfolioSummary
import ir.thepoo7an.chand.data.PortfolioValuation
import ir.thepoo7an.chand.data.SnapshotPolicy
import ir.thepoo7an.chand.data.SpreadSamplePolicy
import ir.thepoo7an.chand.data.SpreadSummary
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.alerts.PriceAlertEvaluator
import ir.thepoo7an.chand.model.AlertRuleType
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
import ir.thepoo7an.chand.model.PortfolioHolding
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
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.InstallLaunchResult
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.network.RemoteConfigUiState
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.util.AppLog
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
        prefsRepo = ir.thepoo7an.chand.AppContainer.get(application.applicationContext).preferencesRepository,
        repository = ir.thepoo7an.chand.AppContainer.get(application.applicationContext).marketRepository,
        autoStart = true
    )

    companion object {
        const val TOMAN_ASSET_ID = "IRT"

        /** An open 24H chart is reloaded after a market refresh once its data is this old. */
        const val OPEN_CHART_RELOAD_MILLIS = 60_000L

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

    val portfolioHoldings: StateFlow<List<PortfolioHolding>> = repository.portfolioHoldingsFlow.stateIn(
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

    private val userActions = MarketUserActionsDelegate(
        scope = viewModelScope,
        repository = repository,
        preferencesFlow = preferences,
        clockMillis = clockMillis,
        onRefreshAfterConfigChange = { refreshNow(silent = true) }
    )
    val liveConfigSyncState: StateFlow<RemoteConfigUiState> get() = userActions.liveConfigSyncState

    private val _selectedTimeRange = MutableStateFlow(TimeRange.H24)
    val selectedTimeRange: StateFlow<TimeRange> = _selectedTimeRange.asStateFlow()

    private val historyDelegate = MarketHistoryDelegate(
        scope = viewModelScope,
        repository = repository,
        preferencesFlow = preferences,
        networkCostSource = networkCostSource,
        clockMillis = clockMillis,
        currentDetailAsset = { _selectedAssetForDetail.value },
        currentTimeRange = { _selectedTimeRange.value }
    )

    val comparisonAssetId: StateFlow<String?> get() = historyDelegate.comparisonAssetId
    val comparisonHistoryPoints: StateFlow<List<AssetHistoryPoint>> get() = historyDelegate.comparisonHistoryPoints
    val isComparisonLoading: StateFlow<Boolean> get() = historyDelegate.isComparisonLoading
    val historyPoints: StateFlow<List<AssetHistoryPoint>> get() = historyDelegate.historyPoints
    val historySourceLabel: StateFlow<String> get() = historyDelegate.historySourceLabel
    val historyMeta: StateFlow<HistoryMeta> get() = historyDelegate.historyMeta
    val isHistoryLoading: StateFlow<Boolean> get() = historyDelegate.isHistoryLoading
    val isHistoryDeferred: StateFlow<Boolean> get() = historyDelegate.isHistoryDeferred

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

    /** Whether the data saver is active right now (setting x current network); drives the small indicator. */
    val dataSaverActive: StateFlow<Boolean> = combine(
        repository.preferencesFlow.map { it.dataSaverMode }.distinctUntilChanged(),
        networkCostSource.updates
    ) { mode, cost -> DataSaverPolicy.isActive(mode, cost) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    // App updates are their own concern (see UpdateCoordinator); the ViewModel only re-exports them so the
    // screens keep talking to one object.
    private val updates = UpdateCoordinator(
        appContext = getApplication<Application>().applicationContext,
        repository = repository,
        currentPreferences = { preferences.value },
        prefsFlow = prefsRepo.preferencesFlow,
        scope = viewModelScope
    )

    val updateState: StateFlow<AppUpdateState> get() = updates.updateState
    val updateBannerDismissed: StateFlow<Boolean> get() = updates.updateBannerDismissed
    val updateDownloadState: StateFlow<AppUpdateDownloadState> get() = updates.updateDownloadState
    val installApkRequests: SharedFlow<String> get() = updates.installApkRequests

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

    val portfolioSummary: StateFlow<PortfolioSummary> = combine(
        portfolioHoldings,
        _uiState
    ) { holdings, state ->
        val assets = (state as? MarketUiState.Ready)?.assets.orEmpty()
        PortfolioValuation.evaluate(holdings, assets)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PortfolioValuation.evaluate(emptyList(), emptyList())
    )

    val portfolioHistory: StateFlow<PortfolioHistoryResult> = combine(
        portfolioHoldings,
        _uiState
    ) { holdings, _ ->
        val nowSec = clockMillis() / 1000L
        val samples = repository.priceSampleStore.cached()
            ?: runCatching { repository.priceSampleStore.load(nowSec) }.getOrDefault(emptyMap())
        PortfolioHistoryCalculator.computeDetailed(holdings, samples, nowSec)
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = PortfolioHistoryResult()
        )

    val portfolioHistoryPoints: StateFlow<List<PortfolioHistoryPoint>> = portfolioHistory
        .map { it.points }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val filteredAssets: StateFlow<List<MarketAsset>> = combine(
        _uiState,
        preferences,
        _selectedCategory,
        _searchQuery
    ) { state, prefs, category, query ->
        val ready = state as? MarketUiState.Ready ?: return@combine emptyList()
        val q = query.trim().lowercase()
        val hiddenCategories = if (prefs.hideUnpricedCategories && q.isEmpty()) {
            ready.assets
                .groupBy { it.category }
                .filterValues { group ->
                    group.none { it.hasUsablePrimaryPrice && it.freshness != DataFreshness.UNAVAILABLE }
                }
                .keys
        } else {
            emptySet()
        }
        ready.assets
            .filter { asset ->
                val matchesCat = when (category) {
                    AssetCategory.ALL -> asset.category !in hiddenCategories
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
                    userActions.markLiveConfigSynced(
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

    private fun checkForUpdatesSilently() = updates.checkSilently()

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
                // Silent means the polling loop asked; a visible refresh is the user pressing refresh.
                // The origin is the only thing added: the timing and the call itself are untouched.
                val origin = if (silent) TrafficOrigin.FOREGROUND_REFRESH else TrafficOrigin.USER_MANUAL
                val sync = try {
                    // The list shows the new prices as soon as they are saved; widgets redraw in the background.
                    TrafficContext.withOrigin(origin) {
                        repository.refreshMarket(manualBypass = !silent, awaitWidgetUpdate = false)
                    }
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

    fun setHideUnpricedCategories(enabled: Boolean) {
        viewModelScope.launch {
            repository.setHideUnpricedCategories(enabled)
        }
    }

    fun setPortfolioHideBalances(hidden: Boolean) {
        viewModelScope.launch {
            repository.setPortfolioHideBalances(hidden)
        }
    }

    fun setGoldCalcDefaults(
        wage: String,
        profit: String,
        tax: String,
        is24K: Boolean
    ) {
        viewModelScope.launch {
            repository.setGoldCalcDefaults(wage, profit, tax, is24K)
        }
    }

    fun clearWidgetInstanceAssets(appWidgetId: Int) {
        viewModelScope.launch {
            repository.clearWidgetInstanceAssets(appWidgetId)
        }
    }

    fun upsertPortfolioHolding(
        existingId: String?,
        assetId: String,
        quantity: Double,
        note: String = "",
        averageBuyPriceToman: Double? = null
    ) = userActions.upsertPortfolioHolding(existingId, assetId, quantity, note, averageBuyPriceToman)

    fun deletePortfolioHolding(holdingId: String) = userActions.deletePortfolioHolding(holdingId)

    suspend fun exportBackupJson(): String = userActions.exportBackupJson()

    suspend fun exportPortfolioCsv(): String = userActions.exportPortfolioCsv()

    suspend fun importBackupJson(
        raw: String,
        mode: LocalBackupImportMode = LocalBackupImportMode.MERGE
    ): Result<LocalBackupImportSummary> = userActions.importBackupJson(raw, mode)

    fun upsertPriceAlert(
        existingId: String?,
        assetId: String,
        upperBoundToman: Double?,
        lowerBoundToman: Double?,
        isEnabled: Boolean = true
    ) {
        userActions.upsertPriceAlert(
            existingId = existingId,
            assetId = assetId,
            ruleType = AlertRuleType.PRICE_BOUNDS,
            upperBoundToman = upperBoundToman,
            lowerBoundToman = lowerBoundToman,
            isEnabled = isEnabled
        )
    }

    fun upsertPriceAlert(
        existingId: String?,
        assetId: String,
        ruleType: AlertRuleType,
        upperBoundToman: Double? = null,
        lowerBoundToman: Double? = null,
        changePercentThreshold: Double? = null,
        spreadPercentThreshold: Double? = null,
        plPercentThreshold: Double? = null,
        isEnabled: Boolean = true
    ) = userActions.upsertPriceAlert(
        existingId, assetId, ruleType, upperBoundToman, lowerBoundToman,
        changePercentThreshold, spreadPercentThreshold, plPercentThreshold, isEnabled
    )

    fun deletePriceAlert(alertId: String) = userActions.deletePriceAlert(alertId)

    fun togglePriceAlertEnabled(alertId: String) = userActions.togglePriceAlertEnabled(alertId)

    fun rearmPriceAlert(alertId: String) = userActions.rearmPriceAlert(alertId)

    fun setAlertQuietHours(enabled: Boolean, startHour: Int, endHour: Int) =
        userActions.setAlertQuietHours(enabled, startHour, endHour)

    fun snoozeAlertsFor(durationMillis: Long) = userActions.snoozeAlertsFor(durationMillis)

    suspend fun sendTestPriceAlert(): Boolean = repository.sendTestAlert()

    fun setGithubRepoSlug(slug: String) {
        val trimmed = slug.trim()
        val changed = trimmed != preferences.value.githubRepoSlug
        viewModelScope.launch {
            repository.setGithubRepoSlug(trimmed)
        }
        if (changed) {
            updates.reset()
            userActions.resetLiveConfigSyncUi()
        }
    }

    fun setLiveConfigUrl(url: String) {
        viewModelScope.launch {
            repository.setLiveConfigUrl(url)
        }
    }

    fun syncLiveConfigNow(customUrlOverride: String? = null, repoOverride: String? = null) =
        userActions.syncLiveConfigNow(customUrlOverride, repoOverride)

    fun resetLiveConfig() = userActions.resetLiveConfig()

    fun dismissLiveNotice(noticeId: String) {
        if (noticeId.isBlank()) return
        viewModelScope.launch {
            repository.setDismissedLiveNoticeId(noticeId)
        }
    }

    fun checkForUpdates(repoOverride: String? = null) = updates.check(repoOverride)

    fun startInAppUpdateDownload(info: AppUpdateInfo) = updates.startDownload(info)

    fun cancelUpdateDownload() = updates.cancelDownload()

    fun markAwaitingInstallPermission() = updates.markAwaitingInstallPermission()

    fun handleResumeForPendingInstall() = updates.handleResumeForPendingInstall()

    fun handleInstallLaunchResult(result: InstallLaunchResult, info: AppUpdateInfo) =
        updates.handleInstallLaunchResult(result, info)

    fun openUpdateCatalog() = updates.openCatalog()

    fun dismissUpdateBanner() = updates.dismissBanner()

    fun openAssetDetail(asset: MarketAsset) {
        _selectedAssetForDetail.value = asset
        _selectedTimeRange.value = TimeRange.H24
        historyDelegate.showRememberedHistory(asset.id, TimeRange.H24)
        historyDelegate.loadHistoryFor(asset, TimeRange.H24, forceRefresh = false)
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
        historyDelegate.clearOnClose()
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
        historyDelegate.showRememberedHistory(asset.id, range)
        historyDelegate.loadHistoryFor(asset, range, forceRefresh = false)
        val cmpId = comparisonAssetId.value
        if (cmpId != null) {
            val cmpAsset = (_uiState.value as? MarketUiState.Ready)?.assets?.firstOrNull { it.id == cmpId }
            historyDelegate.loadComparisonHistory(cmpAsset, range)
        }
    }

    fun selectComparisonAsset(asset: MarketAsset?) = historyDelegate.selectComparisonAsset(asset)

    /**
     * Called when the app comes back to the foreground: the open chart is reloaded, keeping what it shows
     * until a good series arrives.
     */
    fun onAppResumed() {
        val asset = _selectedAssetForDetail.value ?: return
        historyDelegate.loadHistoryFor(asset, _selectedTimeRange.value, forceRefresh = false)
    }

    /** After a market refresh, an open 24H chart is reloaded once its data is a minute old. */
    private fun reloadOpenHistoryIfStale() = historyDelegate.reloadOpenHistoryIfStale()

    fun retryHistory() {
        val asset = _selectedAssetForDetail.value ?: return
        historyDelegate.loadHistoryFor(asset, _selectedTimeRange.value, forceRefresh = true)
    }

    /** The user tapped "load chart" on a long-range chart the data saver held back: download it now. */
    fun loadDeferredHistory() {
        val asset = _selectedAssetForDetail.value ?: return
        historyDelegate.loadHistoryFor(asset, _selectedTimeRange.value, forceRefresh = false, explicit = true)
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
