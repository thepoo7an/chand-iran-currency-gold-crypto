package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.data.AutoRefreshPolicy
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.SnapshotPolicy
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.network.PriceEvidence
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.util.AppLog
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Owns the market list state and everything that refreshes it, extracted from [MarketViewModel]: the
 * cache-first start, the user's and the timer's refreshes, the auto-refresh loop, a refresh when the
 * network comes back, and the silent live-config sync at start.
 *
 * What a refresh means for the rest of the screen (the open sheets follow the new prices, an open chart may
 * reload) is the view model's business; it hears about it through [onFreshAssets].
 */
internal class MarketRefreshController(
    private val scope: CoroutineScope,
    private val repository: MarketRepository,
    private val storedPreferences: Flow<AppPreferences>,
    private val preferences: StateFlow<AppPreferences>,
    private val liveConfig: StateFlow<RemoteAppConfig>,
    private val clockMillis: () -> Long,
    private val onLiveConfigSynced: (configVersion: Int, syncedAtMillis: Long, versionChanged: Boolean) -> Unit,
    private val onFreshAssets: (List<MarketAsset>) -> Unit
) {
    private val _uiState = MutableStateFlow<MarketUiState>(MarketUiState.Loading)
    val uiState: StateFlow<MarketUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var refreshJob: Job? = null

    fun observeNetworkRestoration() {
        scope.launch {
            WidgetSyncCoordinator.networkRestoredEvents.collect {
                refreshNow(silent = true)
            }
        }
    }

    fun syncLiveConfigSilently() {
        scope.launch {
            try {
                val prefs = storedPreferences.first()
                val result = repository.syncLiveConfig(
                    repoSlug = prefs.githubRepoSlug,
                    customUrl = prefs.liveConfigUrl
                )
                if (result is RemoteConfigSyncResult.Applied) {
                    onLiveConfigSynced(
                        result.config.configVersion,
                        result.syncedAtMillis,
                        result.versionChanged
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

    /**
     * Cache-first start: the persisted snapshot is rendered immediately and the network is only
     * consulted when it is actually stale. A snapshot younger than
     * [SnapshotPolicy.SOFT_TTL_MS] means the process was just killed and remounted, so firing
     * another multi-provider fetch would be pure waste — the auto-refresh loop (and the widget
     * sync) revalidate on their own cadence.
     */
    fun loadInitialData() {
        scope.launch {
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
        pollingJob = scope.launch {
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

        refreshJob = scope.launch {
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

                if (incomingUsable) {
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
                    onFreshAssets(sync.assets)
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
}
