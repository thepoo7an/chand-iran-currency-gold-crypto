package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * An HTTPS GET that cannot be talked into fetching from the wrong host: the first URL is validated against
 * the trusted set, every redirect is resolved *and validated again*, the hop count is capped, and the URL
 * the response actually came from is re-validated after the transport ran (an interceptor can rewrite it).
 *
 * It was two private functions inside [AppUpdateService], in a class that is otherwise about release
 * metadata and APK verification. Failing this check means "someone else is on the path", not "the update
 * failed", so it deserves to be readable on its own.
 *
 * [onFailure] keeps the update vocabulary out of here: the caller supplies the mapping from a transport
 * exception to its own error type.
 */
internal class VerifiedHttpsTransport(
    private val client: OkHttpClient,
    private val trustedHosts: Set<String>,
    private val onFailure: (Throwable?) -> AppUpdateException
) {

    /** The body of [url], or an [AppUpdateException]: never a body from a host that is not trusted. */
    suspend fun fetchText(url: String, acceptHeader: String = DEFAULT_ACCEPT): String {
        val response = executeGet(
            initialUrl = url,
            acceptHeader = acceptHeader
        )
        return response.use { resp ->
            if (!resp.isSuccessful) {
                throw AppUpdateException(
                    UpdateErrorReason.NETWORK_FAILURE,
                    "HTTP ${resp.code} fetching update metadata"
                )
            }
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) {
                throw AppUpdateException(
                    UpdateErrorReason.METADATA_INVALID,
                    "Empty update metadata payload"
                )
            }
            body
        }
    }

    /**
     * The raw response for [url] - the APK download streams from it - under the same rules: trusted hosts
     * only, redirects validated, final URL re-validated. The caller owns closing it.
     */
    suspend fun execute(url: String, acceptHeader: String): Response = executeGet(url, acceptHeader)

    private suspend fun executeGet(
        initialUrl: String,
        acceptHeader: String
    ): Response {
        var currentUrl: HttpUrl = UpdateSecurityValidator.validateHttpsUrl(initialUrl, trustedHosts)
        var hops = 0
        while (hops <= UpdateSecurityValidator.MAX_REDIRECT_HOPS) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder()
                .url(currentUrl)
                .header("Accept", acceptHeader)
                .build()
            val call = client.newCall(request)
            val response = try {
                call.execute()
            } catch (ce: CancellationException) {
                call.cancel()
                throw ce
            } catch (t: Throwable) {
                throw onFailure(t)
            }

            if (response.code in REDIRECT_STATUS_CODES) {
                val location = response.header("Location")
                response.close()
                currentUrl = UpdateSecurityValidator.resolveRedirectUrl(
                    currentUrl = currentUrl,
                    locationHeader = location,
                    trustedHosts = trustedHosts
                )
                hops++
                // A hand-resolved hop is a separate call, so it cannot appear in `redirectHops`; count it
                // here instead (measurement only, never a behaviour).
                NetworkTrafficRecorder.count(TrafficCounter.UPDATE_REDIRECT_HOP, TrafficContext.origin())
                continue
            }

            // Re-validate final request URL after any transport/interceptor execution
            return try {
                UpdateSecurityValidator.validateHttpsUrl(response.request.url.toString(), trustedHosts)
                response
            } catch (t: Throwable) {
                response.close()
                throw t
            }
        }
        throw AppUpdateException(
            UpdateErrorReason.NETWORK_FAILURE,
            "Exceeded maximum redirect hops (${UpdateSecurityValidator.MAX_REDIRECT_HOPS})"
        )
    }

    private companion object {
        const val DEFAULT_ACCEPT = "application/json, text/plain;q=0.9"
        val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
    }
}
