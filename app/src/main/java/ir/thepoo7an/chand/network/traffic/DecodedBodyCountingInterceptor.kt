package ir.thepoo7an.chand.network.traffic

import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource

/**
 * The decoded half of the measurement: the bytes the application actually read, *after* OkHttp removed
 * `Content-Encoding: gzip`.
 *
 * It runs as an application interceptor, i.e. above `BridgeInterceptor`, which is where decompression
 * happens - so a compressed JSON payload reports its real (decoded) size here and its compressed size in
 * the event listener. The two are stored in separate fields and are never summed.
 *
 * **It changes nothing about the body.** The wrapper forwards `contentType()`, `contentLength()` and the
 * source itself, and only counts what is read through it; a body that is closed early, never read, or read
 * twice behaves exactly as before, and any failure while wrapping returns the original response untouched.
 *
 * **It is off unless a sink is installed** ([NetworkTrafficRecorder.isEnabled]). With no sink the
 * interceptor returns the response as-is, so the shipped app pays nothing for measurement it does not use.
 */
internal class DecodedBodyCountingInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!NetworkTrafficRecorder.isEnabled) return response
        return try {
            val state = TrafficCallRegistry.stateOf(chain.call()) ?: return response
            val body = response.body ?: return response
            response.newBuilder().body(CountingResponseBody(body, state)).build()
        } catch (_: Throwable) {
            // Best-effort: never replace, delay or alter a response because of measurement.
            response
        }
    }
}

/** A transparent [ResponseBody] that adds every byte the application reads to [state]. */
private class CountingResponseBody(
    private val delegate: ResponseBody,
    private val state: CallTrafficState
) : ResponseBody() {

    // One wrapper for the lifetime of the body: asking for the source twice must not produce two counters.
    private val countingSource: BufferedSource by lazy {
        CountingBufferedSource(delegate.source(), state)
    }

    override fun contentType(): MediaType? = delegate.contentType()

    override fun contentLength(): Long = delegate.contentLength()

    override fun source(): BufferedSource = countingSource
}

/**
 * Counts bytes on the way out of [delegate].
 *
 * Only `read` is overridden; `close`, `timeout` and every other operation are delegated unchanged, so
 * closing the body still closes the connection the way OkHttp expects.
 */
private class CountingBufferedSource(
    private val delegate: BufferedSource,
    private val state: CallTrafficState
) : BufferedSource by delegate {

    override fun read(sink: Buffer, byteCount: Long): Long {
        val read = delegate.read(sink, byteCount)
        if (read > 0L) state.addDecodedBytes(read)
        return read
    }
}
