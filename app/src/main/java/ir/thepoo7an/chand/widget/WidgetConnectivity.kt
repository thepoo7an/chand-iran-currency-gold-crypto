package ir.thepoo7an.chand.widget

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Watches the default network and says the one thing that matters to a widget: did we just come back from
 * being offline? A genuine offline -> online transition is worth a forced sync; a capability change on a
 * network that was already up is not (emitting on every one of those made flaky networks trigger a refresh
 * chain on the in-app polling loop).
 *
 * The state machine (`wasOffline`) lives here rather than in [WidgetSyncCoordinator] because both sides use
 * it: this callback sets it, and the sync path marks it when it finds the device offline at its own door.
 * The listener keeps the "what to do about it" decision in the coordinator, so this class stays one
 * platform integration and nothing else.
 */
internal object WidgetConnectivity {

    interface Listener {
        /** The network answered. [restoredFromOffline] is true only for an offline -> online transition. */
        fun onConnected(appContext: Context, restoredFromOffline: Boolean)

        /** The network went away and the device has no other one to fall back on. */
        fun onLost(appContext: Context)
    }

    private val registered = AtomicBoolean(false)
    private val wasOffline = AtomicBoolean(false)

    private val _networkRestoredEvents = MutableSharedFlow<Long>(extraBufferCapacity = 4)

    /** Emitted for an offline -> online transition, stamped with the time it happened. */
    val networkRestoredEvents: SharedFlow<Long> = _networkRestoredEvents.asSharedFlow()

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** The sync path found the device offline at its own door; the next `onAvailable` is a restoration. */
    fun markOffline() {
        wasOffline.set(true)
    }

    /**
     * Registers the process-wide default-network callback once. Registration is best-effort: a device
     * whose ConnectivityManager refuses to hand out a callback still syncs on its own schedule.
     */
    fun register(context: Context, listener: Listener) {
        if (!registered.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return

        runCatching {
            wasOffline.set(!isOnline(appContext))
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    notifyConnected(appContext, listener)
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        notifyConnected(appContext, listener)
                    }
                }

                override fun onLost(network: Network) {
                    if (!isOnline(appContext)) {
                        wasOffline.set(true)
                        listener.onLost(appContext)
                    }
                }
            })
        }
    }

    private fun notifyConnected(appContext: Context, listener: Listener) {
        val transitionedFromOffline = wasOffline.getAndSet(false)
        // Only announce a genuine offline -> online transition.
        if (transitionedFromOffline) {
            _networkRestoredEvents.tryEmit(System.currentTimeMillis())
        }
        listener.onConnected(appContext, restoredFromOffline = transitionedFromOffline)
    }
}
