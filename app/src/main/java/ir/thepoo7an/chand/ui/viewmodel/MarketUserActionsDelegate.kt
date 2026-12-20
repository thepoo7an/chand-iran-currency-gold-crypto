package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.alerts.PriceAlertEvaluator
import ir.thepoo7an.chand.data.LocalBackupCodec
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.network.RemoteConfigUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Encapsulates user-initiated Portfolio, Local Backup, Price Alert, Quiet Hours/Snooze,
 * and Live Config actions extracted from [MarketViewModel].
 */
internal class MarketUserActionsDelegate(
    private val scope: CoroutineScope,
    private val repository: MarketRepository,
    private val preferencesFlow: StateFlow<AppPreferences>,
    private val clockMillis: () -> Long,
    private val onRefreshAfterConfigChange: () -> Unit
) {
    private val _liveConfigSyncState = MutableStateFlow<RemoteConfigUiState>(RemoteConfigUiState.Idle)
    val liveConfigSyncState: StateFlow<RemoteConfigUiState> = _liveConfigSyncState.asStateFlow()

    fun resetLiveConfigSyncUi() {
        _liveConfigSyncState.value = RemoteConfigUiState.Idle
    }

    fun markLiveConfigSynced(configVersion: Int, syncedAtMillis: Long, versionChanged: Boolean) {
        _liveConfigSyncState.value = RemoteConfigUiState.Synced(
            configVersion = configVersion,
            syncedAtMillis = syncedAtMillis,
            versionChanged = versionChanged
        )
    }

    fun upsertPortfolioHolding(
        existingId: String?,
        assetId: String,
        quantity: Double,
        note: String = "",
        averageBuyPriceToman: Double? = null
    ) {
        if (assetId.isBlank() || !quantity.isFinite() || quantity <= 0.0) return
        val cleanBuyPrice = averageBuyPriceToman?.takeIf { it.isFinite() && it > 0.0 }
        val candidate = PortfolioHolding(
            id = existingId ?: UUID.randomUUID().toString(),
            assetId = assetId.trim(),
            quantity = quantity,
            note = note.trim(),
            updatedAtMillis = clockMillis(),
            averageBuyPriceToman = cleanBuyPrice
        )
        scope.launch {
            val current = repository.getPortfolioHoldings().toMutableList()
            val idx = current.indexOfFirst { it.id == candidate.id }
            if (idx >= 0) current[idx] = candidate else current.add(0, candidate)
            repository.savePortfolioHoldings(current)
        }
    }

    fun deletePortfolioHolding(holdingId: String) {
        scope.launch {
            val updated = repository.getPortfolioHoldings().filterNot { it.id == holdingId }
            repository.savePortfolioHoldings(updated)
        }
    }

    suspend fun exportBackupJson(): String = LocalBackupCodec.encodeJson(
        holdings = repository.getPortfolioHoldings(),
        alerts = repository.getPriceAlerts(),
        exportedAtMillis = clockMillis()
    )

    suspend fun exportPortfolioCsv(): String =
        LocalBackupCodec.encodePortfolioCsv(repository.getPortfolioHoldings())

    suspend fun importBackupJson(raw: String): Result<Pair<Int, Int>> {
        val decoded = LocalBackupCodec.decodeJson(raw).getOrElse { return Result.failure(it) }
        val mergedHoldings = LocalBackupCodec.mergeById(
            repository.getPortfolioHoldings(),
            decoded.holdings
        )
        val mergedAlerts = LocalBackupCodec.mergeAlertsById(
            repository.getPriceAlerts(),
            decoded.alerts
        )
        repository.savePortfolioHoldings(mergedHoldings)
        repository.savePriceAlerts(mergedAlerts)
        return Result.success(decoded.holdings.size to decoded.alerts.size)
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
    ) {
        val cleanUpper = upperBoundToman?.takeIf { it.isFinite() && it > 0.0 }
        val cleanLower = lowerBoundToman?.takeIf { it.isFinite() && it > 0.0 }
        val cleanChangePct = changePercentThreshold?.takeIf { it.isFinite() && it > 0.0 }
        val cleanSpreadPct = spreadPercentThreshold?.takeIf { it.isFinite() && it > 0.0 }
        val cleanPlPct = plPercentThreshold?.takeIf { it.isFinite() && it > 0.0 }
        val resolvedAssetId = if (ruleType == AlertRuleType.USDT_USD_SPREAD) "USD" else assetId
        val candidate = PriceAlert(
            id = existingId ?: UUID.randomUUID().toString(),
            assetId = resolvedAssetId,
            upperBoundToman = if (ruleType == AlertRuleType.PRICE_BOUNDS) cleanUpper else null,
            lowerBoundToman = if (ruleType == AlertRuleType.PRICE_BOUNDS) cleanLower else null,
            isEnabled = isEnabled,
            triggeredUpper = false,
            triggeredLower = false,
            lastTriggeredAtMillis = 0L,
            createdAtMillis = clockMillis(),
            ruleType = ruleType,
            changePercentThreshold = if (ruleType == AlertRuleType.CHANGE_PERCENT_24H) cleanChangePct else null,
            spreadPercentThreshold = if (ruleType == AlertRuleType.USDT_USD_SPREAD) cleanSpreadPct else null,
            plPercentThreshold = if (ruleType == AlertRuleType.PROFIT_LOSS_PERCENT) cleanPlPct else null
        )
        if (!candidate.hasValidBounds) return
        scope.launch {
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
        scope.launch {
            val updated = repository.getPriceAlerts().filterNot { it.id == alertId }
            repository.savePriceAlerts(updated)
        }
    }

    fun togglePriceAlertEnabled(alertId: String) {
        scope.launch {
            val updated = repository.getPriceAlerts().map { alert ->
                if (alert.id == alertId) alert.copy(isEnabled = !alert.isEnabled) else alert
            }
            repository.savePriceAlerts(updated)
        }
    }

    fun rearmPriceAlert(alertId: String) {
        scope.launch {
            val updated = repository.getPriceAlerts().map { alert ->
                if (alert.id == alertId) PriceAlertEvaluator.rearm(alert) else alert
            }
            repository.savePriceAlerts(updated)
        }
    }

    fun setAlertQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        scope.launch {
            repository.setAlertQuietHours(enabled, startHour, endHour)
        }
    }

    fun snoozeAlertsFor(durationMillis: Long) {
        val until = if (durationMillis > 0L) clockMillis() + durationMillis else 0L
        scope.launch {
            repository.setAlertsSnoozedUntil(until)
        }
    }

    fun syncLiveConfigNow(customUrlOverride: String? = null, repoOverride: String? = null) {
        scope.launch {
            val targetRepo = (repoOverride ?: preferencesFlow.value.githubRepoSlug).trim()
            val targetUrl = (customUrlOverride ?: preferencesFlow.value.liveConfigUrl).trim()
            if (repoOverride != null && targetRepo != preferencesFlow.value.githubRepoSlug) {
                repository.setGithubRepoSlug(targetRepo)
            }
            if (customUrlOverride != null && targetUrl != preferencesFlow.value.liveConfigUrl) {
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
                    onRefreshAfterConfigChange()
                }
                is RemoteConfigSyncResult.NotConfiguredOrMissing -> {
                    _liveConfigSyncState.value = RemoteConfigUiState.NoRemoteConfigYet(clockMillis())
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
        scope.launch {
            repository.resetLiveConfig()
            _liveConfigSyncState.value = RemoteConfigUiState.Idle
            onRefreshAfterConfigChange()
        }
    }
}
