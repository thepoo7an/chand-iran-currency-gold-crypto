package ir.thepoo7an.chand.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import ir.thepoo7an.chand.model.TimeRange
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/**
 * Data saver setting (owner-approved proposal 16): how hard the app tries to save mobile data.
 *
 * - [OFF]: never save; behaves exactly like before.
 * - [AUTOMATIC] (default): save while the active network is metered (mobile data, a metered hotspot) or
 *   while Android's own Data Saver restricts this app's background data.
 * - [ALWAYS]: save on every network.
 */
enum class DataSaverMode {
    OFF,
    AUTOMATIC,
    ALWAYS;

    companion object {
        val DEFAULT: DataSaverMode = AUTOMATIC

        /** Reads a persisted value; anything unknown (or nothing stored yet) is [DEFAULT]. */
        fun fromStored(name: String?): DataSaverMode =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * What the platform says about the cost of the current connection.
 *
 * @property isMetered the active network lacks `NET_CAPABILITY_NOT_METERED` (and is not temporarily unmetered).
 * @property backgroundRestricted Android's Data Saver is on and this app is not exempt from it
 *   (`RESTRICT_BACKGROUND_STATUS_ENABLED`).
 */
data class NetworkCost(
    val isMetered: Boolean,
    val backgroundRestricted: Boolean = false
) {
    companion object {
        val UNMETERED = NetworkCost(isMetered = false, backgroundRestricted = false)
        val METERED = NetworkCost(isMetered = true, backgroundRestricted = false)
    }
}

/**
 * Pure decisions of the data saver. Everything here is a function of the setting, the network cost and the
 * clock, so it is unit-tested without a device. A manual refresh never asks this policy: it always runs.
 */
object DataSaverPolicy {

    /** Background widget refresh and price-alert check period with the saver inactive (WorkManager's minimum). */
    const val NORMAL_BACKGROUND_INTERVAL_MINUTES = 15L

    /** Background refresh period while the saver is active. */
    const val SAVER_BACKGROUND_INTERVAL_MINUTES = 60L

    /**
     * A 15-minute periodic job may run a little early (WorkManager's flex window) or a little late, so a
     * run that lands just before the hour mark is let through instead of slipping a whole period to 75
     * minutes.
     */
    const val BACKGROUND_GATE_TOLERANCE_MILLIS = 5L * 60L * 1000L

    /** Chart ranges that are only downloaded on an explicit tap while the saver is active. */
    val LONG_RANGES: Set<TimeRange> = setOf(TimeRange.M1, TimeRange.Y1)

    fun isActive(mode: DataSaverMode, cost: NetworkCost): Boolean = when (mode) {
        DataSaverMode.OFF -> false
        DataSaverMode.ALWAYS -> true
        DataSaverMode.AUTOMATIC -> cost.isMetered || cost.backgroundRestricted
    }

    /**
     * The period the periodic WorkManager jobs are scheduled with. Only [DataSaverMode.ALWAYS] knows in
     * advance that every run should be hourly; [DataSaverMode.AUTOMATIC] keeps the 15-minute job (so
     * Wi-Fi stays at 15 minutes) and each run asks [shouldSkipBackgroundRefresh] whether the network it
     * finds is metered.
     */
    fun backgroundIntervalMinutes(mode: DataSaverMode): Long =
        if (mode == DataSaverMode.ALWAYS) SAVER_BACKGROUND_INTERVAL_MINUTES else NORMAL_BACKGROUND_INTERVAL_MINUTES

    /**
     * `true` when a background (widget or price-alert) run should not touch the network: the saver is
     * active and the last successful refresh - from the app, a widget or an alert check - is younger than
     * an hour. With nothing refreshed yet, or a clock that went backwards, the run goes ahead.
     */
    fun shouldSkipBackgroundRefresh(
        mode: DataSaverMode,
        cost: NetworkCost,
        lastSuccessfulRefreshMillis: Long?,
        nowMillis: Long
    ): Boolean {
        if (!isActive(mode, cost)) return false
        val last = lastSuccessfulRefreshMillis?.takeIf { it > 0L } ?: return false
        val age = nowMillis - last
        if (age < 0L) return false
        return age < SAVER_BACKGROUND_INTERVAL_MINUTES * 60_000L - BACKGROUND_GATE_TOLERANCE_MILLIS
    }

    /**
     * `true` when a chart of [range] may be downloaded without the user asking for it (opening the sheet,
     * coming back to the app). Long ranges wait for a tap while the saver is active; 24H and 7D are light.
     */
    fun shouldAutoFetchHistory(range: TimeRange, mode: DataSaverMode, cost: NetworkCost): Boolean =
        !(isActive(mode, cost) && range in LONG_RANGES)
}

/**
 * The data saver setting as last read from the preferences store in this process, so the synchronous
 * schedulers (a widget receiver's `onUpdate`) can pick the period without a disk read. A fresh process
 * starts at [DataSaverMode.DEFAULT]; that only affects the schedule's period, because every background run
 * re-reads the stored setting before deciding with [DataSaverPolicy.shouldSkipBackgroundRefresh].
 */
object DataSaverModeHolder {
    @Volatile
    var lastKnown: DataSaverMode = DataSaverMode.DEFAULT
}

/** Reads and watches [NetworkCost]; an interface so tests can drive the view model without a radio. */
interface NetworkCostSource {
    fun current(): NetworkCost
    val updates: Flow<NetworkCost>
}

/** The platform's answer, from [ConnectivityManager]. */
class AndroidNetworkCostSource(context: Context) : NetworkCostSource {

    private val appContext = context.applicationContext

    override fun current(): NetworkCost = read(appContext)

    override val updates: Flow<NetworkCost> = run {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (manager == null) {
            flowOf(NetworkCost.UNMETERED)
        } else {
            callbackFlow {
                trySend(read(appContext))
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        trySend(read(appContext))
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        trySend(read(appContext))
                    }

                    override fun onLost(network: Network) {
                        trySend(read(appContext))
                    }
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        trySend(read(appContext))
                    }
                }
                val callbackRegistered = runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
                val receiverRegistered = runCatching {
                    // Android's Data Saver toggles are announced only to registered receivers.
                    val filter = IntentFilter(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    } else {
                        @Suppress("UnspecifiedRegisterReceiverFlag")
                        appContext.registerReceiver(receiver, filter)
                    }
                }.isSuccess
                awaitClose {
                    if (callbackRegistered) runCatching { manager.unregisterNetworkCallback(callback) }
                    if (receiverRegistered) runCatching { appContext.unregisterReceiver(receiver) }
                }
            }.distinctUntilChanged()
        }
    }

    companion object {
        /**
         * The cost of the active network. When the platform cannot answer, `isActiveNetworkMetered` decides,
         * which Android documents as `true` when it does not know - the cautious side for a data saver.
         */
        fun read(context: Context): NetworkCost {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkCost.UNMETERED
            val metered = runCatching {
                val network = manager.activeNetwork
                val caps = network?.let { manager.getNetworkCapabilities(it) }
                if (caps == null) {
                    manager.isActiveNetworkMetered
                } else {
                    val notMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED))
                    !notMetered
                }
            }.getOrDefault(false)
            val restricted = runCatching {
                manager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            }.getOrDefault(false)
            return NetworkCost(isMetered = metered, backgroundRestricted = restricted)
        }
    }
}
