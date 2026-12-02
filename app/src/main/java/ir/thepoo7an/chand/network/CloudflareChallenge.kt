package ir.thepoo7an.chand.network

/**
 * Recognises a Cloudflare challenge ("Just a moment...", managed challenge, JS/captcha check) that was
 * served with a 2xx status instead of the provider's payload.
 *
 * Served with 403 such a page is already [ProviderFailureKind.BLOCKED]; served with 200 it used to be
 * parsed, fail, and land as [ProviderFailureKind.MALFORMED] without a cooldown, so the app kept knocking on
 * a door that had just been shut. This check is deliberately conservative - a false positive would sideline
 * a working provider for 30 minutes - so an ordinary HTML error page or malformed JSON is never a challenge:
 *
 * - `cf-mitigated: challenge` is Cloudflare's own explicit signal and is enough on its own;
 * - otherwise the body must look like HTML (`text/html` or starting with `<`) **and** carry a marker that
 *   only Cloudflare's challenge pages use (`/cdn-cgi/challenge-platform`, `cf-chl` / `cf_chl` tokens,
 *   `cf-browser-verification`), or the "Just a moment..." interstitial title together with an explicit
 *   Cloudflare signal (the word in the body, or a `Server: cloudflare` header).
 */
object CloudflareChallenge {

    /** Challenge markers sit in the head and the first inline script; no need to scan a huge body. */
    private const val MAX_SCAN_CHARS = 64 * 1024

    private val STRONG_MARKERS = listOf(
        "challenge-platform",
        "cf-chl-",
        "cf_chl_",
        "cf-browser-verification"
    )

    fun isChallenge(
        cfMitigated: String?,
        contentType: String?,
        server: String?,
        body: String?
    ): Boolean {
        if (cfMitigated?.trim()?.equals("challenge", ignoreCase = true) == true) return true
        if (body.isNullOrBlank()) return false
        val looksHtml = contentType?.contains("text/html", ignoreCase = true) == true ||
            body.trimStart().startsWith("<")
        if (!looksHtml) return false
        val scanned = (if (body.length > MAX_SCAN_CHARS) body.substring(0, MAX_SCAN_CHARS) else body).lowercase()
        if (STRONG_MARKERS.any { it in scanned }) return true
        val interstitialTitle = "just a moment..." in scanned
        val cloudflareSignal = "cloudflare" in scanned || server?.contains("cloudflare", ignoreCase = true) == true
        return interstitialTitle && cloudflareSignal
    }
}
