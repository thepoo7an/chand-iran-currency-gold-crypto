package ir.thepoo7an.chand

import android.content.Context
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.network.FileConditionalGetPersistence
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.RemoteConfigService

/**
 * Lightweight manual dependency container shared across the UI and background workers.
 * Avoids redundant DataStore/repository/service allocations while keeping zero-arg
 * constructors working for isolated unit tests.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext ?: context

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(appContext)
    }

    val remoteConfigService: RemoteConfigService by lazy {
        RemoteConfigService()
    }

    val marketRepository: MarketRepository by lazy {
        MarketRepository(appContext, preferencesRepository)
    }

    fun attachNetworkCaches() {
        runCatching {
            NetworkConfig.conditionalGetStore.attachPersistence(
                FileConditionalGetPersistence(appContext.cacheDir)
            )
        }
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: AppContainer(context).also { instance = it }
            }
        }

        internal fun resetForTests() {
            synchronized(this) { instance = null }
        }
    }
}
