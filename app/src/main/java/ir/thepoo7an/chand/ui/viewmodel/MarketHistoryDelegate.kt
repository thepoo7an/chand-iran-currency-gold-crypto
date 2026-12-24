package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.DataSaverPolicy
import ir.thepoo7an.chand.network.NetworkCostSource
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Encapsulates detail-sheet historical chart loading, in-process series memory, data-saver deferral,
 * and secondary asset comparison loading extracted from [MarketViewModel].
 */
internal class MarketHistoryDelegate(
    private val scope: CoroutineScope,
    private val repository: MarketRepository,
    private val preferencesFlow: StateFlow<AppPreferences>,
    private val networkCostSource: NetworkCostSource,
    private val clockMillis: () -> Long,
    private val currentDetailAsset: () -> MarketAsset?,
    private val currentTimeRange: () -> TimeRange
) {
    private val _historyPoints = MutableStateFlow<List<AssetHistoryPoint>>(emptyList())
    val historyPoints: StateFlow<List<AssetHistoryPoint>> = _historyPoints.asStateFlow()

    private val _historySourceLabel = MutableStateFlow("")
    val historySourceLabel: StateFlow<String> = _historySourceLabel.asStateFlow()

    private val _historyMeta = MutableStateFlow(HistoryMeta())
    val historyMeta: StateFlow<HistoryMeta> = _historyMeta.asStateFlow()

    private val _isHistoryLoading = MutableStateFlow(false)
    val isHistoryLoading: StateFlow<Boolean> = _isHistoryLoading.asStateFlow()

    private val _isHistoryDeferred = MutableStateFlow(false)
    val isHistoryDeferred: StateFlow<Boolean> = _isHistoryDeferred.asStateFlow()

    private val _comparisonAssetId = MutableStateFlow<String?>(null)
    val comparisonAssetId: StateFlow<String?> = _comparisonAssetId.asStateFlow()

    private val _comparisonHistoryPoints = MutableStateFlow<List<AssetHistoryPoint>>(emptyList())
    val comparisonHistoryPoints: StateFlow<List<AssetHistoryPoint>> = _comparisonHistoryPoints.asStateFlow()

    private val _isComparisonLoading = MutableStateFlow(false)
    val isComparisonLoading: StateFlow<Boolean> = _isComparisonLoading.asStateFlow()

    private val historyMemory = ConcurrentHashMap<String, AssetHistoryResult>()
    private var historyLoadedAtMillis: Long = 0L
    private var historyJob: Job? = null
    private var comparisonJob: Job? = null

    private fun historyKey(assetId: String, range: TimeRange) = "$assetId|${range.name}"

    fun showRememberedHistory(assetId: String, range: TimeRange) {
        val remembered = historyMemory[historyKey(assetId, range)]
        _historyPoints.value = remembered?.points.orEmpty()
        _historySourceLabel.value = remembered?.sourceLabel.orEmpty()
        _historyMeta.value = remembered?.let { HistoryMeta(it.dailyPoints, it.rangeHigh, it.rangeLow) } ?: HistoryMeta()
    }

    fun clearOnClose() {
        _isHistoryDeferred.value = false
        historyJob?.cancel()
        selectComparisonAsset(null)
    }

    fun reloadOpenHistoryIfStale() {
        val asset = currentDetailAsset() ?: return
        if (currentTimeRange() != TimeRange.H24) return
        if (historyJob?.isActive == true) return
        if (clockMillis() - historyLoadedAtMillis < MarketViewModel.OPEN_CHART_RELOAD_MILLIS) return
        loadHistoryFor(asset, TimeRange.H24, forceRefresh = false)
    }

    fun selectComparisonAsset(asset: MarketAsset?) {
        comparisonJob?.cancel()
        if (asset == null || asset.id == currentDetailAsset()?.id) {
            _comparisonAssetId.value = null
            _comparisonHistoryPoints.value = emptyList()
            _isComparisonLoading.value = false
            return
        }
        _comparisonAssetId.value = asset.id
        loadComparisonHistory(asset, currentTimeRange())
    }

    fun loadComparisonHistory(asset: MarketAsset?, range: TimeRange) {
        comparisonJob?.cancel()
        if (asset == null) {
            _comparisonHistoryPoints.value = emptyList()
            _isComparisonLoading.value = false
            return
        }
        val key = historyKey(asset.id, range)
        val remembered = historyMemory[key]
        if (remembered != null && remembered.points.size >= 2) {
            _comparisonHistoryPoints.value = remembered.points
            _isComparisonLoading.value = false
            return
        }
        _isComparisonLoading.value = true
        _comparisonHistoryPoints.value = emptyList()
        comparisonJob = scope.launch {
            try {
                val res = TrafficContext.withOrigin(TrafficOrigin.CHART_HISTORY) {
                    repository.fetchHistory(
                        asset,
                        range,
                        forceRefresh = false,
                        allowNetwork = true
                    )
                }
                if (_comparisonAssetId.value != asset.id || currentTimeRange() != range) return@launch
                if (res.points.size >= 2) {
                    historyMemory[key] = res
                    _comparisonHistoryPoints.value = res.points
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLog.w("Comparison history load failed for ${asset.id}", t)
            } finally {
                _isComparisonLoading.value = false
            }
        }
    }

    fun loadHistoryFor(
        asset: MarketAsset,
        range: TimeRange,
        forceRefresh: Boolean,
        explicit: Boolean = false
    ) {
        val allowNetwork = explicit || forceRefresh || runCatching {
            DataSaverPolicy.shouldAutoFetchHistory(range, preferencesFlow.value.dataSaverMode, networkCostSource.current())
        }.getOrDefault(true)
        if (allowNetwork) _isHistoryDeferred.value = false
        historyJob?.cancel()
        historyJob = scope.launch {
            _isHistoryLoading.value = true
            try {
                val result = TrafficContext.withOrigin(TrafficOrigin.CHART_HISTORY) {
                    repository.fetchHistory(
                        asset,
                        range,
                        forceRefresh = forceRefresh,
                        allowNetwork = allowNetwork
                    )
                }
                if (currentDetailAsset()?.id != asset.id || currentTimeRange() != range) return@launch
                if (!allowNetwork) {
                    val haveSeries = result.points.size >= 2 || _historyPoints.value.size >= 2
                    _isHistoryDeferred.value = !haveSeries
                    if (result.points.size >= 2) {
                        historyMemory[historyKey(asset.id, range)] = result
                        _historyPoints.value = result.points
                        _historySourceLabel.value = result.sourceLabel
                        _historyMeta.value = HistoryMeta(result.dailyPoints, result.rangeHigh, result.rangeLow)
                    }
                    return@launch
                }
                historyLoadedAtMillis = clockMillis()
                if (result.points.size >= 2) {
                    historyMemory[historyKey(asset.id, range)] = result
                    _historyPoints.value = result.points
                    _historySourceLabel.value = result.sourceLabel
                    _historyMeta.value = HistoryMeta(result.dailyPoints, result.rangeHigh, result.rangeLow)
                } else if (_historyPoints.value.size < 2) {
                    _historyPoints.value = result.points
                    _historySourceLabel.value = result.sourceLabel
                    _historyMeta.value = HistoryMeta(result.dailyPoints, result.rangeHigh, result.rangeLow)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLog.w("History load failed for ${asset.id} ${range.name}; keeping what is shown", t)
            } finally {
                _isHistoryLoading.value = false
            }
        }
    }
}
