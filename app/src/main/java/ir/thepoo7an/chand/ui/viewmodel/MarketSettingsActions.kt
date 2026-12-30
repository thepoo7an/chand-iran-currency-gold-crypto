package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.network.DataSaverMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The settings and list-preference writes the screens make, extracted from [MarketViewModel]. Each one is a
 * fire-and-forget save on the view model's scope; the new value comes back through the preferences flow.
 */
internal class MarketSettingsActions(
    private val scope: CoroutineScope,
    private val repository: MarketRepository
) {
    private fun save(block: suspend (MarketRepository) -> Unit) {
        scope.launch { block(repository) }
    }

    fun togglePin(assetId: String) = save { it.togglePin(assetId) }

    fun setThemeMode(mode: ThemeMode) = save { it.setThemeMode(mode) }

    fun setLanguage(language: AppLanguage) = save { it.setLanguage(language) }

    fun setUsePersianDigits(enabled: Boolean) = save { it.setUsePersianDigits(enabled) }

    fun setIsGridView(isGrid: Boolean) = save { it.setIsGridView(isGrid) }

    fun setDataSaverMode(mode: DataSaverMode) = save { it.setDataSaverMode(mode) }

    fun setRefreshInterval(seconds: Int) = save { it.setRefreshInterval(seconds) }

    fun setWidgetTranslucent(enabled: Boolean) = save { it.setWidgetTranslucent(enabled) }

    fun setWidgetOpacityPercent(percent: Int) = save { it.setWidgetOpacityPercent(percent) }

    fun setWidgetHeroAssetId(assetId: String) = save { it.setWidgetHeroAssetId(assetId) }

    fun setShowSupportCard(enabled: Boolean) = save { it.setShowSupportCard(enabled) }

    fun toggleComparisonAsset(assetId: String) = save { it.toggleComparisonAsset(assetId) }

    fun setHideUnpricedCategories(enabled: Boolean) = save { it.setHideUnpricedCategories(enabled) }

    fun setPortfolioHideBalances(hidden: Boolean) = save { it.setPortfolioHideBalances(hidden) }

    fun setGoldCalcDefaults(wage: String, profit: String, tax: String, is24K: Boolean) =
        save { it.setGoldCalcDefaults(wage, profit, tax, is24K) }

    fun clearWidgetInstanceAssets(appWidgetId: Int) = save { it.clearWidgetInstanceAssets(appWidgetId) }

    fun setGithubRepoSlug(slug: String) = save { it.setGithubRepoSlug(slug) }

    fun setLiveConfigUrl(url: String) = save { it.setLiveConfigUrl(url) }

    fun setDismissedLiveNoticeId(noticeId: String) = save { it.setDismissedLiveNoticeId(noticeId) }
}
