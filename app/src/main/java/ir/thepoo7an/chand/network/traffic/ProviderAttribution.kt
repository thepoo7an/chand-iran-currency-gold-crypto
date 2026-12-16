package ir.thepoo7an.chand.network.traffic

import ir.thepoo7an.chand.network.ProviderHealth
import java.util.Locale
import okhttp3.HttpUrl

/**
 * Which part of the app a measured call belongs to.
 *
 * Market quotes are attributed by the [NetworkTrafficTags.providerId] their call site already passes to
 * [ir.thepoo7an.chand.network.NetworkConfig.executeGetWithRetry], which is exact. Only traffic that has no
 * provider tag - the app updater, the live config file, the daily cross-rate mirrors and the APK
 * download - is attributed here by host and path, because those requests are built by Retrofit or by a
 * hardened transport that never mentions a provider.
 *
 * The function is pure and deliberately conservative: an unrecognised host becomes [OTHER] instead of a
 * guess, so a new endpoint can never be silently folded into an existing provider's numbers.
 */
object ProviderAttribution {

    /** GitHub releases: the "is there a newer build" lookup and its redirects. */
    const val UPDATER = "Updater"

    /** The signed live-config file and its mirrors. */
    const val LIVE_CONFIG = "Live config"

    /** The daily USD cross-rate tables used to derive the fiats that have no domestic quote. */
    const val FX_CROSS_RATES = "FX cross rates"

    /** An APK/asset transfer from the update host (the one transfer big enough to matter on its own). */
    const val UPDATER_DOWNLOAD = "Updater download"

    /** Anything this table does not recognise. Never merged into a provider. */
    const val OTHER = "Other"

    /** Path only. The query string is dropped on purpose: it carries symbols, ranges and cache-busters. */
    fun routeOf(url: HttpUrl): String {
        val path = url.encodedPath
        return if (path.isBlank()) "/" else path
    }

    /** The host, without a trailing dot and lowercased. */
    fun hostOf(url: HttpUrl): String = url.host.trimEnd('.').lowercase(Locale.US)

    /**
     * Origin for a call that carries none, derived from the route when the route can only mean one thing.
     *
     * Only the update host qualifies: `api.github.com/.../releases` is the update check and an APK asset is
     * the download, whatever the coroutine was doing. Everything else returns `null` - a market quote is
     * fetched by the screen, a widget and the alert worker, and inventing an origin would be a lie.
     */
    fun originFor(host: String, path: String): TrafficOrigin? {
        val h = host.trimEnd('.').lowercase(Locale.US)
        val p = path.lowercase(Locale.US)
        if ("github" !in h) return null
        return if (isAssetTransfer(h, p)) {
            TrafficOrigin.UPDATE_DOWNLOAD
        } else {
            TrafficOrigin.UPDATE_CHECK
        }
    }

    /**
     * Whether this URL is an **asset transfer** (the thing that costs megabytes) rather than a lookup.
     *
     * Three shapes mean the same thing and only one of them was recognised before:
     * - the asset name is in the path: `…/releases/download/v1.7.0/Nerkhnama-universal-release.apk`;
     * - the asset is behind the release-asset host, where the file name lives in the **query string** — which
     *   this ledger drops on purpose — and the path is only `/github-production-release-asset/<id>/<id>`. This
     *   was the hole that made two 3.2 MB APK downloads look like 36 update *checks* costing 188 KB each.
     */
    private fun isAssetTransfer(host: String, lowercasePath: String): Boolean =
        lowercasePath.endsWith(".apk") ||
            "/releases/download/" in lowercasePath ||
            ASSET_HOST in host ||
            lowercasePath.startsWith(RELEASE_ASSET_PATH)

    /** The CDN host GitHub redirects a release asset to; it carries no file name in the path. */
    private const val ASSET_HOST = "release-assets.githubusercontent.com"

    private const val RELEASE_ASSET_PATH = "/github-production-release-asset"

    /**
     * Provider or subsystem for a call that was not tagged with a provider.
     *
     * The market services are matched by host fragment, the updater and the config/rate mirrors by host
     * *and* path, because they share hosts: the config file and the rate tables both sit behind CDN
     * mirrors, and the APK asset sits on the same update host family as the release JSON.
     */
    fun providerFor(host: String, path: String): String {
        val h = host.trimEnd('.').lowercase(Locale.US)
        val p = path.lowercase(Locale.US)
        return when {
            "wallex" in h -> ProviderHealth.WALLEX
            "bitpin" in h -> ProviderHealth.BITPIN
            "nobitex" in h -> ProviderHealth.NOBITEX
            "github" in h -> if (isAssetTransfer(h, p)) {
                UPDATER_DOWNLOAD
            } else {
                UPDATER
            }
            "jsdelivr" in h -> if (p.startsWith("/npm/")) FX_CROSS_RATES else LIVE_CONFIG
            h.endsWith("pages.dev") -> FX_CROSS_RATES
            else -> OTHER
        }
    }
}
