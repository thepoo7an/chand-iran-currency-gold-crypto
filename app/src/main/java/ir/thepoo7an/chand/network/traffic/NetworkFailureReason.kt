package ir.thepoo7an.chand.network.traffic

import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Why a call ended without a usable response, in the vocabulary a reader can act on.
 *
 * The ledger used to record only `IO_FAILURE`, which is one word for nine different failures: a phone that
 * has no DNS, a server that never accepts the connection, a socket that times out mid-body and a redirect
 * chain that a hardened transport refuses are not the same problem and do not have the same fix. One field
 * that names the family is what turns "36 calls failed in two milliseconds" into an answer.
 *
 * Deliberately a **family**, not a copy of the exception: the message of an IOException can contain a host,
 * a path or a header value, and none of that may reach the ledger. The exception's *type* is safe, and
 * [classNameOf] records that separately for the case where the family is too coarse.
 */
enum class NetworkFailureReason {
    /** The call did not fail: a response arrived (any status) or there was nothing to classify. */
    NONE,

    /** DNS: the host did not resolve. Retrying immediately is pointless; the resolver already said no. */
    UNKNOWN_HOST,

    /** The TCP/TLS connection was not established in time. */
    CONNECT_TIMEOUT,

    /** The connection was up but the response (headers or body) did not arrive in time - or a write stalled. */
    READ_TIMEOUT,

    /** The whole call exceeded its call timeout: several of the above happened, slowly. */
    CALL_TIMEOUT,

    /** TLS handshake or certificate failure: an interception, an expired certificate, a bad pin. */
    TLS,

    /** The connection was actively refused: a dead port, a captive portal, a host that is up but closed. */
    CONNECT_REFUSED,

    /** The peer or the OS tore the connection down mid-flight (reset, broken pipe, socket closed). */
    CONNECTION_RESET,

    /** The peer answered something that is not HTTP (a proxy page, a truncated response). */
    PROTOCOL,

    /** Anything else that is still an IO failure: the honest bucket for the unknown. */
    OTHER;

    companion object {

        /** Family of [error], or [NONE] when the call did not fail. Pure, so it can be tested directly. */
        fun classify(error: Throwable?): NetworkFailureReason = when {
            error == null -> NONE
            error is UnknownHostException -> UNKNOWN_HOST
            // SocketTimeoutException is an InterruptedIOException, so it must come first: it is what OkHttp
            // throws when a *phase* of the call timed out (connect, read, write).
            error is SocketTimeoutException -> socketTimeoutOf(error.message)
            // A bare InterruptedIOException is OkHttp's call timeout: the whole call ran out of budget.
            error is InterruptedIOException -> CALL_TIMEOUT
            // SSLException is checked before the socket family: a handshake failure is not a reset.
            error is SSLException -> TLS
            error is ProtocolException -> PROTOCOL
            error is ConnectException -> CONNECT_REFUSED
            error is SocketException -> CONNECTION_RESET
            else -> OTHER
        }

        /**
         * The simple name of the exception class, capped and stripped of anything that is not part of a Java
         * class name. Anonymous subclasses have an empty simple name, which is reported as `null` rather
         * than as a misleading `""`.
         */
        fun classNameOf(error: Throwable?): String? =
            error?.javaClass?.simpleName
                ?.takeIf { it.isNotBlank() }
                ?.filter { it.isLetterOrDigit() || it == '_' || it == '$' || it == '.' }
                ?.take(MAX_CLASS_NAME_LENGTH)
                ?.takeIf { it.isNotBlank() }

        /**
         * A [SocketTimeoutException] names the phase in its message - "connect timed out" for a connect
         * timeout, a bare "timeout" for a read (or write) timeout. OkHttp's own text is stable, but a message
         * that names no phase is still a phase timeout and is reported as a read timeout, the commonest one;
         * a whole-call timeout never arrives here, because it is a plain [InterruptedIOException].
         */
        private fun socketTimeoutOf(message: String?): NetworkFailureReason {
            val text = message?.lowercase().orEmpty()
            return when {
                "connect" in text -> CONNECT_TIMEOUT
                else -> READ_TIMEOUT
            }
        }

        /** Long enough for a nested class name, short enough that a pathological one cannot bloat a line. */
        const val MAX_CLASS_NAME_LENGTH = 48
    }
}
