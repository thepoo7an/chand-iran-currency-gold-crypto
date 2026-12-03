package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.LiveFetchBudget
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A live refresh must publish within its budget even when every endpoint hangs, instead of waiting for
 * the slowest request and its retries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class LiveFetchBudgetTest {

    private val release = CountDownLatch(1)
    private val requests = AtomicInteger(0)

    @After
    fun releaseHangingRequests() {
        release.countDown()
    }

    private fun hangingClient(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor {
            requests.incrementAndGet()
            // Hangs far longer than any budget; only the test teardown lets it go.
            release.await(60, TimeUnit.SECONDS)
            throw IOException("released by the test")
        })
        .build()

    @Test
    fun `a refresh whose sources all hang returns once its budget is spent`() = runBlocking {
        val budget = LiveFetchBudget(quotesMillis = 1_000L, extrasMillis = 1_500L)
        val source = MarketRemoteDataSource(client = hangingClient(), liveBudget = budget)

        val started = System.nanoTime()
        val result = withContext(Dispatchers.Default) {
            // Without the budget this would block until the interceptors are released (60 s).
            withTimeout(15_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap()) }
        }
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000L

        assertTrue("the refresh really contacted its sources", requests.get() > 0)
        assertTrue("returned after ${elapsedMillis} ms", elapsedMillis < 8_000L)
        // Nothing answered, so nothing is presented as live.
        assertTrue(result.assets.isEmpty())
        assertEquals(DataFreshness.UNAVAILABLE, result.freshness)
    }

    @Test
    fun `providers the budget gave up on are recorded as TIMEOUT, never as unreachable strikes`() = runBlocking {
        val budget = LiveFetchBudget(quotesMillis = 1_000L, extrasMillis = 1_500L)
        val health = ProviderHealthRegistry()
        val source = MarketRemoteDataSource(client = hangingClient(), health = health, liveBudget = budget)

        health.beginCycle()
        withContext(Dispatchers.Default) {
            withTimeout(15_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap()) }
        }

        val records = health.snapshot()
        assertTrue("the hanging quote providers are visible: $records", records.isNotEmpty())
        assertEquals(ProviderFailureKind.TIMEOUT, health.record(ProviderHealth.WALLEX).lastFailureKind)
        records.forEach { record ->
            assertEquals("${record.providerId}: $record", ProviderFailureKind.TIMEOUT, record.lastFailureKind)
            assertEquals("${record.providerId} is not an unreachable strike", 0, record.consecutiveUnreachable)
            assertEquals("${record.providerId} has no cooldown", 0L, record.cooldownUntilMillis)
            assertEquals(0L, record.lastSuccessAtMillis)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `extras budget cannot end before the quotes budget`() {
        LiveFetchBudget(quotesMillis = 5_000L, extrasMillis = 1_000L)
    }
}
