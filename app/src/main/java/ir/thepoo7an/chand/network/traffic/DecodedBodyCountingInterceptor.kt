package ir.thepoo7an.chand.network.traffic

import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer

/**
 * The decoded half of the measurement: the bytes the application actually read, *after* OkHttp removed
 * `Content-Encoding: gzip`.
 *
 * It runs as an application interceptor, i.e. above `BridgeInterceptor`, which is where decompression
 * happens - so a compressed JSON payload reports its real (decoded) size here and its compressed size in
 * the event listener. The two are stored in separate fields and are never summed.
 *
 * **It changes nothing about the body.** The wrapper forwards `contentType()` and `contentLength()` (the
 * latter matters: `ResponseBody.string()` fails when the declared length and the bytes read disagree) and
 * only counts what is read through it, so a body that is closed early, never read, or read twice behaves
 * exactly as before. Any failure while wrapping returns the original response untouched.
 *
 * Okio's `BufferedSource` is a sealed interface, so the count is taken in a [ForwardingSource] underneath a
 * buffered view of the same stream instead of in a hand-written source. That costs one extra `okio`
 * buffer per measured call (only while a sink is installed) and no copy of the payload.
 *
 * **It is off unless a sink is installed** ([NetworkTrafficRecorder.isEnabled]). With no sink the
 * interceptor returns the response as-is, so the shipped app pays nothing for measurement it does not use.
 */
internal class DecodedBodyCountingInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!NetworkTrafficRecorder.isEnabled) return response
        return try {
            val state = TrafficCallRegistry.stateFor(chain.call()) ?: return response
            val body = response.body
            if (body == null) {
                // A response with no body object at all: zero bytes that were never offered.
                state.onBodyAbsent()
                return response
            }
            state.onBodyWrapped(body.contentLength())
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

    // One stream for the lifetime of the body: asking for the source twice must not produce two counters.
    private val countingSource: BufferedSource by lazy {
        CountingSource(delegate.source(), state).buffer()
    }

    override fun contentType(): MediaType? = delegate.contentType()

    override fun contentLength(): Long = delegate.contentLength()

    override fun source(): BufferedSource = countingSource

    override fun close() {
        try {
            super.close()
        } finally {
            // After the delegate closed: OkHttp has completed the exchange, so the decoded count is final.
            state.onBodyFinished()
        }
    }
}

/**
 * Counts bytes on the way out of [delegate].
 *
 * Only `read` is overridden; `close`, `timeout` and every other operation are delegated unchanged, so
 * closing the body still closes the connection the way OkHttp expects.
 */
private class CountingSource(
    delegate: Source,
    private val state: CallTrafficState
) : ForwardingSource(delegate) {

    override fun read(sink: Buffer, byteCount: Long): Long {
        val read = super.read(sink, byteCount)
        when {
            read > 0L -> state.addDecodedBytes(read)
            // A reader that stops at the end of the stream without closing it has still consumed the body,
            // and an end with no bytes at all is an empty body rather than an unread one.
            read == -1L -> {
                state.onBodyEndOfStream()
                state.onBodyFinished()
            }
        }
        return read
    }
}
