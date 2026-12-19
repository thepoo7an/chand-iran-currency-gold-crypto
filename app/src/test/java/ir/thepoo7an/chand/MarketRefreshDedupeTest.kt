package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.InFlightRequestDeduplicator
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A widget sync builds its own [MarketRemoteDataSource] every 15 minutes. Both in-flight deduplicators used to
 * be **instance** fields, so that data source could never join a refresh the foreground was already running -
 * the ledger shows 1076 leaders against 122 waiters, with 269 Wallex UDF calls for a 15-minute cadence.
 *
 * These tests pin the fix at the level where it matters: two separate data sources (two *clients*, so nothing
 * can quietly coalesce below them) must produce **one** refresh worth of attempts while their refresh inputs
 * are identical, and two data sources with their own deduplicators must still produce two.
 */
class MarketRefreshDedupeTest {

    /** Long enough for the second source's leader to find the first one in flight. */
    private val holdMillis = 400L

    @Test
    fun `two data sources share one in-flight refresh by default`(): Unit = runBlocking {
        val single = attemptsOfOneRefresh()

        val attempts = AtomicInteger(0)
        val first = MarketRemoteDataSource(client = countingClient(attempts))
        val second = MarketRemoteDataSource(client = countingClient(attempts))

        runConcurrently(first, second)

        assertEquals(
            "the second refresh joined the one already in flight instead of asking the providers again",
            single.toLong(),
            attempts.get().toLong()
        )
    }

    @Test
    fun `two data sources with their own deduplicators still refresh twice`(): Unit = runBlocking {
        val single = attemptsOfOneRefresh()

        val attempts = AtomicInteger(0)
        val first = MarketRemoteDataSource(
            client = countingClient(attempts),
            liveMarketDeduplicator = InFlightRequestDeduplicator<String, RemoteFetchResult>()
        )
        val second = MarketRemoteDataSource(
            client = countingClient(attempts),
            liveMarketDeduplicator = InFlightRequestDeduplicator<String, RemoteFetchResult>()
        )

        runConcurrently(first, second)

        assertEquals(
            "without sharing, the same input costs the providers a second full fan-out",
            (2 * single).toLong(),
            attempts.get().toLong()
        )
    }

    // ------------------------------------------------------------------ fixtures

    private suspend fun attemptsOfOneRefresh(): Int {
        val attempts = AtomicInteger(0)
        MarketRemoteDataSource(client = countingClient(attempts))
            .fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
        return attempts.get()
    }

    private suspend fun runConcurrently(
        first: MarketRemoteDataSource,
        second: MarketRemoteDataSource
    ): Unit = coroutineScope {
        val leader = async(Dispatchers.IO) {
            first.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
        }
        delay(holdMillis / 4)
        val joiner = async(Dispatchers.IO) {
            second.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
        }
        leader.await()
        joiner.await()
        Unit
    }

    /**
     * A client that fails every call the way a network that is really dead does - instantly, at DNS - and holds
     * each call for [holdMillis] so two concurrent refreshes genuinely overlap.
     *
     * A custom base client also makes [ir.thepoo7an.chand.network.NetworkConfig.clientFor] build per-call
     * profiled clients, so the HTTP-level deduplication cannot mask what the market-level one does here.
     */
    private fun countingClient(attempts: AtomicInteger): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            attempts.incrementAndGet()
            Thread.sleep(holdMillis)
            throw UnknownHostException(chain.request().url.host)
        })
        .build()
}
