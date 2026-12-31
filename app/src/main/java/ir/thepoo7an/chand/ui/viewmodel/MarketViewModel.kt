package ir.thepoo7an.chand.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ir.thepoo7an.chand.data.LocalBackupImportMode
import ir.thepoo7an.chand.data.LocalBackupImportSummary
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PortfolioHistoryCalculator
import ir.thepoo7an.chand.data.PortfolioHistoryPoint
import ir.thepoo7an.chand.data.PortfolioHistoryResult
import ir.thepoo7an.chand.data.PortfolioSummary
import ir.thepoo7an.chand.data.PortfolioValuation
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.data.SpreadSamplePolicy
import ir.thepoo7an.chand.data.SpreadSummary
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.AndroidNetworkCostSource
import ir.thepoo7an.chand.network.AppUpdateDownloadState
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverPolicy
import ir.thepoo7an.chand.network.InstallLaunchResult
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.NetworkCostSource
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.RemoteConfigUiState
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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

    private val userActions: MarketUserActionsDelegate = MarketUserActionsDelegate(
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

    // The list state and everything that refreshes it (see MarketRefreshController).
    private val refresh: MarketRefreshController = MarketRefreshController(
        scope = viewModelScope,
        repository = repository,
        storedPreferences = prefsRepo.preferencesFlow,
        preferences = preferences,
        liveConfig = liveConfig,
        clockMillis = clockMillis,
        onLiveConfigSynced = { configVersion, syncedAtMillis, versionChanged ->
            userActions.markLiveConfigSynced(
                configVersion = configVersion,
                syncedAtMillis = syncedAtMillis,
                versionChanged = versionChanged
            )
        },
        onFreshAssets = ::followFreshAssets
    )
    val uiState: StateFlow<MarketUiState> get() = refresh.uiState

    private val settings: MarketSettingsActions = MarketSettingsActions(viewModelScope, repository)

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

    // Converter state and actions (see MarketConverterController).
    private val converter: MarketConverterController = MarketConverterController(scope = viewModelScope, uiState = refresh.uiState)

    val fromAssetId: StateFlow<String> get() = converter.fromAssetId
    val toAssetId: StateFlow<String> get() = converter.toAssetId
    val converterInput: StateFlow<String> get() = converter.converterInput

    /** The pair the converter shows and acts on; see [MarketConverterController.converterAssetIds]. */
    val converterAssetIds: StateFlow<ConverterAssetIds> get() = converter.converterAssetIds

    val portfolioSummary: StateFlow<PortfolioSummary> = combine(
        portfolioHoldings,
        uiState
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
        uiState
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
        uiState,
        preferences,
        _selectedCategory,
        _searchQuery
    ) { state, prefs, category, query ->
        MarketAssetFilter.filter(state, prefs, category, query)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    init {
        converter.observeSelection()
        if (autoStart) {
            loadInitialData()
            refresh.observeNetworkRestoration()
            refresh.syncLiveConfigSilently()
            checkForUpdatesSilently()
            viewModelScope.launch {
                val existingAlerts = runCatching { repository.getPriceAlerts() }.getOrDefault(emptyList())
                repository.syncAlertSchedule(existingAlerts)
            }
        }
    }

    private fun checkForUpdatesSilently() = updates.checkSilently()

    /** Cache-first start; see [MarketRefreshController.loadInitialData]. */
    fun loadInitialData(): Unit = refresh.loadInitialData()

    fun startAutoRefresh(): Unit = refresh.startAutoRefresh()

    fun stopAutoRefresh(): Unit = refresh.stopAutoRefresh()

    fun refreshNow(silent: Boolean = false): Unit = refresh.refreshNow(silent)

    /** A refresh brought new prices: the open sheets follow them, and an open chart may reload. */
    private fun followFreshAssets(assets: List<MarketAsset>) {
        _selectedAssetForDetail.update { openAsset ->
            openAsset?.let { asset -> assets.firstOrNull { it.id == asset.id } ?: asset }
        }
        _selectedAssetForSourceBreakdown.update { openAsset ->
            openAsset?.let { asset -> assets.firstOrNull { it.id == asset.id } ?: asset }
        }
        reloadOpenHistoryIfStale()
    }

    fun selectCategory(category: AssetCategory) {
        _selectedCategory.value = category
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun togglePin(assetId: String) = settings.togglePin(assetId)

    /** Adds a searchable fiat (see WatchlistSheet) and refreshes so its price appears. */
    fun addUserFiat(code: String) {
        viewModelScope.launch {
            repository.addUserFiat(code)
            refresh.refreshNow(silent = true)
        }
    }

    fun setThemeMode(mode: ThemeMode) = settings.setThemeMode(mode)

    fun setLanguage(language: AppLanguage) = settings.setLanguage(language)

    fun setUsePersianDigits(enabled: Boolean) = settings.setUsePersianDigits(enabled)

    fun setIsGridView(isGrid: Boolean) = settings.setIsGridView(isGrid)

    fun setDataSaverMode(mode: DataSaverMode) = settings.setDataSaverMode(mode)

    fun setRefreshInterval(seconds: Int) = settings.setRefreshInterval(seconds)

    fun setWidgetTranslucent(enabled: Boolean) = settings.setWidgetTranslucent(enabled)

    fun setWidgetOpacityPercent(percent: Int) = settings.setWidgetOpacityPercent(percent)

    fun setWidgetHeroAssetId(assetId: String) = settings.setWidgetHeroAssetId(assetId)

    fun setShowSupportCard(enabled: Boolean) = settings.setShowSupportCard(enabled)

    fun toggleComparisonAsset(assetId: String) = settings.toggleComparisonAsset(assetId)

    fun setHideUnpricedCategories(enabled: Boolean) = settings.setHideUnpricedCategories(enabled)

    fun setPortfolioHideBalances(hidden: Boolean) = settings.setPortfolioHideBalances(hidden)

    fun setGoldCalcDefaults(
        wage: String,
        profit: String,
        tax: String,
        is24K: Boolean
    ) = settings.setGoldCalcDefaults(wage, profit, tax, is24K)

    fun clearWidgetInstanceAssets(appWidgetId: Int) = settings.clearWidgetInstanceAssets(appWidgetId)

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
        settings.setGithubRepoSlug(trimmed)
        if (changed) {
            updates.reset()
            userActions.resetLiveConfigSyncUi()
        }
    }

    fun setLiveConfigUrl(url: String) = settings.setLiveConfigUrl(url)

    fun syncLiveConfigNow(customUrlOverride: String? = null, repoOverride: String? = null) =
        userActions.syncLiveConfigNow(customUrlOverride, repoOverride)

    fun resetLiveConfig() = userActions.resetLiveConfig()

    fun dismissLiveNotice(noticeId: String) {
        if (noticeId.isBlank()) return
        settings.setDismissedLiveNoticeId(noticeId)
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
        val asset = (uiState.value as? MarketUiState.Ready)?.assets?.firstOrNull { it.id == assetId }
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
            val cmpAsset = (uiState.value as? MarketUiState.Ready)?.assets?.firstOrNull { it.id == cmpId }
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
    fun setFromAsset(assetId: String) = converter.setFromAsset(assetId)

    fun setToAsset(assetId: String) = converter.setToAsset(assetId)

    fun prepareConverterForAsset(assetId: String) = converter.prepareForAsset(assetId)

    fun swapConverterAssets() = converter.swapAssets()

    fun setConverterPreset(value: String) = converter.setPreset(value)

    fun onKeypadPress(key: String) = converter.onKeypadPress(key)
}

/** See [MarketViewModel.historyMeta]. */
data class HistoryMeta(
    val dailyPoints: Boolean = false,
    val rangeHigh: Double? = null,
    val rangeLow: Double? = null
)
