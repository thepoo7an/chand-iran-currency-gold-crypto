package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.traffic.BodyReadState
import ir.thepoo7an.chand.network.traffic.NetworkFailureReason
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.ProviderAttribution
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.network.traffic.ledger.TrafficCallRecord
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerRecords
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerSchema
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportBuilder
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three things a real report got wrong, pinned so they cannot come back.
 *
 * All three were found in a 65-hour field report (December 2026) and each one made the numbers lie about
 * something a user can feel:
 *
 * 1. **A redirect was counted as an error.** The updater's hardened transport follows the 302 to the asset
 *    host itself, so the leg it read was recorded as `HTTP_ERROR` with zero bytes - which is why a working
 *    APK download looked like a failing one.
 * 2. **A megabyte transfer was counted as a lookup.** On `release-assets.githubusercontent.com` the file name
 *    lives in the query string, which the ledger drops on purpose, so two 3.2 MB APK downloads (6.6 MB) were
 *    filed under `UPDATE_CHECK` and made 36 update checks look like they cost 188 KB each.
 * 3. **Every failure looked the same.** `IO_FAILURE` covered no DNS, no connection, a read timeout and a bad
 *    handshake alike, so "36 calls failed in two milliseconds" could not be explained without guessing.
 */
class TrafficDiagnosticsAccuracyTest {

    // ------------------------------------------------------------------ 1. redirects are not errors

    @Test
    fun `a redirect leg and a 304 are successes, not HTTP errors`() {
        assertEquals(NetworkTrafficOutcome.SUCCESS, NetworkTrafficOutcome.forStatus(200))
        assertEquals(NetworkTrafficOutcome.SUCCESS, NetworkTrafficOutcome.forStatus(204))
        assertEquals(
            "the updater's 302 to the asset host is a redirect, not a failure",
            NetworkTrafficOutcome.SUCCESS,
            NetworkTrafficOutcome.forStatus(302)
        )
        assertEquals("304 is a valid answer", NetworkTrafficOutcome.SUCCESS, NetworkTrafficOutcome.forStatus(304))
        assertEquals(NetworkTrafficOutcome.HTTP_ERROR, NetworkTrafficOutcome.forStatus(404))
        assertEquals(NetworkTrafficOutcome.HTTP_ERROR, NetworkTrafficOutcome.forStatus(500))
        assertEquals(
            "a call that ended without any status keeps its existing meaning",
            NetworkTrafficOutcome.HTTP_ERROR,
            NetworkTrafficOutcome.forStatus(null)
        )
    }

    // ------------------------------------------------------------------ 2. an asset is a download

    @Test
    fun `the release-asset host is a download even though its path has no file name`() {
        val host = "release-assets.githubusercontent.com"
        val route = "/github-production-release-asset/1465529688/f9fa6a94-af3f-467c-8617-26a373147db5"

        assertEquals(TrafficOrigin.UPDATE_DOWNLOAD, ProviderAttribution.originFor(host, route))
        assertEquals(ProviderAttribution.UPDATER_DOWNLOAD, ProviderAttribution.providerFor(host, route))

        assertEquals(
            "the release lookup is still a check",
            TrafficOrigin.UPDATE_CHECK,
            ProviderAttribution.originFor(
                "api.github.com",
                "/repos/thepoo7an/chand-iran-currency-gold-crypto/releases/latest"
            )
        )
        assertEquals(
            "a named asset keeps working the old way",
            TrafficOrigin.UPDATE_DOWNLOAD,
            ProviderAttribution.originFor(
                "github.com",
                "/thepoo7an/chand-iran-currency-gold-crypto/releases/download/v1.7.0/Nerkhnama-universal-release.apk"
            )
        )
    }

    // ------------------------------------------------------------------ 3. a failure says why

    @Test
    fun `every failure family is told apart`() {
        assertEquals(NetworkFailureReason.NONE, NetworkFailureReason.classify(null))
        assertEquals(NetworkFailureReason.UNKNOWN_HOST, NetworkFailureReason.classify(UnknownHostException("x")))
        assertEquals(
            NetworkFailureReason.CONNECT_TIMEOUT,
            NetworkFailureReason.classify(SocketTimeoutException("connect timed out"))
        )
        assertEquals(
            NetworkFailureReason.READ_TIMEOUT,
            NetworkFailureReason.classify(SocketTimeoutException("timeout"))
        )
        assertEquals(
            NetworkFailureReason.READ_TIMEOUT,
            NetworkFailureReason.classify(SocketTimeoutException("read timed out"))
        )
        assertEquals(
            NetworkFailureReason.TLS,
            NetworkFailureReason.classify(SSLHandshakeException("handshake failed"))
        )
        assertEquals(
            NetworkFailureReason.CONNECT_REFUSED,
            NetworkFailureReason.classify(ConnectException("Connection refused"))
        )
        assertEquals(
            NetworkFailureReason.CONNECTION_RESET,
            NetworkFailureReason.classify(SocketException("Connection reset"))
        )
        assertEquals(
            NetworkFailureReason.PROTOCOL,
            NetworkFailureReason.classify(ProtocolException("unexpected status line"))
        )
        assertEquals(
            NetworkFailureReason.CALL_TIMEOUT,
            NetworkFailureReason.classify(InterruptedIOException("timeout"))
        )
        assertEquals(
            NetworkFailureReason.OTHER,
            NetworkFailureReason.classify(IllegalStateException("something else"))
        )
    }

    @Test
    fun `the class name is recorded, and it can never carry a message`() {
        assertEquals("UnknownHostException", NetworkFailureReason.classNameOf(UnknownHostException("api.example?token=x")))
        assertNull(NetworkFailureReason.classNameOf(IllegalStateException("x").let { object : RuntimeException() {} }))
        val hostile = object : RuntimeException("Bearer abc/host?x=1") {}
        val sanitized = NetworkFailureReason.classNameOf(hostile)
        assertTrue("an anonymous class has no simple name", sanitized == null || sanitized.isNotBlank())
        assertFalse("nothing from a message may survive", sanitized?.contains("/") ?: false)
    }

    @Test
    fun `a failed call reaches the ledger with its reason and without its message`() {
        val sample = NetworkTrafficSample(
            providerId = "TGJU",
            host = "call5.tgju.org",
            route = "/ajax.json",
            method = "GET",
            statusCode = null,
            attempt = 2,
            redirectHops = 0,
            encodedBodyBytes = 0,
            decodedBodyBytes = 0,
            durationMillis = 4200,
            outcome = NetworkTrafficOutcome.IO_FAILURE,
            startedAtEpochMillis = 1_000L,
            bodyState = BodyReadState.ABSENT,
            failureReason = NetworkFailureReason.classify(SocketTimeoutException("connect timed out")),
            failureClass = NetworkFailureReason.classNameOf(SocketTimeoutException("connect timed out"))
        )

        val line = TrafficLedgerSchema.encode(TrafficLedgerRecords.from(TrafficEvent.Call(sample), 1L, 1L, 1L))
        assertTrue("the family is on the line", line.contains("\"failureReason\":\"CONNECT_TIMEOUT\""))
        assertTrue("the class is on the line", line.contains("\"failureClass\":\"SocketTimeoutException\""))
        assertFalse("the message is not", line.contains("timed out\"") && line.contains("connect timed out"))
    }

    // ------------------------------------------------------------------ the spreadsheet copy

    @Test
    fun `the csv copy carries one row per call and quotes a route that needs it`() {
        val plain = sample(route = "/ajax.json")
        val commaRoute = sample(route = "/v1/markets,a,b")
        val csv = TrafficReportBuilder.callRowsCsv(
            listOf(
                TrafficLedgerRecords.from(TrafficEvent.Call(plain), 1L, 1L, 1L),
                TrafficLedgerRecords.from(TrafficEvent.Call(commaRoute), 1L, 2L, 1L),
                // A counter is not a call: it must not add a row.
                TrafficLedgerRecords.from(
                    TrafficEvent.Counter(
                        ir.thepoo7an.chand.network.traffic.TrafficCounter.SNAPSHOT_FRESH_SKIPPED,
                        origin = null
                    ),
                    1L,
                    3L,
                    1L
                )
            )
        ).trim().lines()

        assertEquals("a header and two calls, no counter row", 3, csv.size)
        assertTrue(csv[0].startsWith("timestampMillis,shard,host,route,method,statusCode"))
        assertTrue("a route with commas is quoted", csv.any { it.contains("\"/v1/markets,a,b\"") })
        assertEquals(
            "every row has the header's field count",
            csv[0].split(',').size,
            csv[1].split(',').size
        )
    }

    private fun sample(route: String) = NetworkTrafficSample(
        providerId = "TGJU",
        host = "call5.tgju.org",
        route = route,
        method = "GET",
        statusCode = 200,
        attempt = 1,
        redirectHops = 0,
        encodedBodyBytes = 120,
        decodedBodyBytes = 400,
        durationMillis = 300,
        outcome = NetworkTrafficOutcome.SUCCESS,
        startedAtEpochMillis = 1_000L,
        bodyState = BodyReadState.READ
    )
}
