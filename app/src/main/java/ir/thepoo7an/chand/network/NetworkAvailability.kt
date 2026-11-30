package ir.thepoo7an.chand.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * One question, answered by the platform instead of guessed from a failed request: does this device have a
 * usable connection right now?
 *
 * The refresh cycle uses it to decide whether a pile of [ProviderFailureKind.UNREACHABLE] failures is the
 * user's connection being down - in which case the providers are not to blame and get no strike - or the
 * providers themselves.
 */
object NetworkAvailability {

    /**
     * `true` when an active network reports internet capability. Falls back to `true` when the platform
     * cannot answer, because "unknown" must never be read as "offline" and silence a provider.
     */
    fun isOnline(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
