package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.ProviderCooldownPolicy
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.ui.components.ProviderOutageSummary
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sources sheet must say which providers are not answering, why, and when each last answered -
 * without inventing a time for a provider that never succeeded.
 */
class ProviderOutageSummaryTest {

    private val now = 1_750_000_000_000L
    private val minute = 60_000L

    private fun record(
        id: String,
        success: Long = 0L,
        failure: Long = 0L,
        kind: ProviderFailureKind? = null,
        cooldownUntil: Long = 0L
    ) = ProviderHealthRecord(
        providerId = id,
        lastSuccessAtMillis = success,
        lastFailureAtMillis = failure,
        lastFailureKind = kind,
        cooldownUntilMillis = cooldownUntil
    )

    @Test
    fun `a blocked provider is listed with its reason, last success and the end of its pause`() {
        val outages = ProviderOutageSummary.build(
            listOf(
                record(
                    "Wallex",
                    success = now - 40 * minute,
                    failure = now - 5 * minute,
                    kind = ProviderFailureKind.BLOCKED,
                    cooldownUntil = now - 5 * minute + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS
                )
            ),
            nowMillis = now,
            isFa = false
        )

        val outage = outages.single()
        assertEquals("Wallex", outage.label)
        assertEquals(ProviderFailureKind.BLOCKED, outage.reason)
        assertEquals(now - 40 * minute, outage.lastSuccessMillis)
        assertEquals(now - 5 * minute + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, outage.pausedUntilMillis)
    }

    @Test
    fun `a provider whose latest event is a success is not listed`() {
        val outages = ProviderOutageSummary.build(
            listOf(record("Wallex", success = now - minute, failure = now - 10 * minute, kind = ProviderFailureKind.TIMEOUT)),
            nowMillis = now,
            isFa = false
        )
        assertTrue(outages.isEmpty())
    }

    @Test
    fun `an old failure without a cooldown drops off the list`() {
        val old = now - ProviderOutageSummary.RECENT_FAILURE_WINDOW_MILLIS - minute
        val outages = ProviderOutageSummary.build(
            listOf(record("Bitpin", failure = old, kind = ProviderFailureKind.HTTP_5XX)),
            nowMillis = now,
            isFa = false
        )
        assertTrue(outages.isEmpty())
    }

    @Test
    fun `an active cooldown keeps an old failure on the list`() {
        val old = now - ProviderOutageSummary.RECENT_FAILURE_WINDOW_MILLIS - minute
        val outages = ProviderOutageSummary.build(
            listOf(record("Nobitex", failure = old, kind = ProviderFailureKind.UNREACHABLE, cooldownUntil = now + minute)),
            nowMillis = now,
            isFa = false
        )
        assertEquals(ProviderFailureKind.UNREACHABLE, outages.single().reason)
    }

    @Test
    fun `an expired cooldown is not shown as a pause`() {
        val outages = ProviderOutageSummary.build(
            listOf(record("Nobitex", failure = now - minute, kind = ProviderFailureKind.BLOCKED, cooldownUntil = now - 1)),
            nowMillis = now,
            isFa = false
        )
        assertEquals(0L, outages.single().pausedUntilMillis)
    }

    @Test
    fun `EMPTY is not an outage`() {
        val outages = ProviderOutageSummary.build(
            listOf(record("Binance", failure = now - minute, kind = ProviderFailureKind.EMPTY)),
            nowMillis = now,
            isFa = false
        )
        assertTrue(outages.isEmpty())
    }

    @Test
    fun `a provider that never succeeded shows no invented time`() {
        val outage = ProviderOutageSummary.build(
            listOf(record("CoinGecko", failure = now - minute, kind = ProviderFailureKind.MALFORMED)),
            nowMillis = now,
            isFa = false
        ).single()
        assertEquals(0L, outage.lastSuccessMillis)
        assertEquals("", ProviderOutageSummary.formatMoment(outage.lastSuccessMillis, now, usePersianDigits = false))
    }

    @Test
    fun `outages are sorted and their keys are unique and stable`() {
        val outages = ProviderOutageSummary.build(
            listOf(
                record("Wallex", failure = now - minute, kind = ProviderFailureKind.BLOCKED),
                record("Bitpin", failure = now - minute, kind = ProviderFailureKind.TIMEOUT),
                record("", failure = now - minute, kind = ProviderFailureKind.TIMEOUT)
            ),
            nowMillis = now,
            isFa = false
        )
        assertEquals(listOf("Bitpin", "Wallex"), outages.map { it.label })
        assertEquals(listOf("outage_bitpin", "outage_wallex"), outages.map { it.key })
    }

    @Test
    fun `every failure kind has a reason in both languages`() {
        ProviderFailureKind.values().forEach { kind ->
            assertTrue(kind.name, EnStrings.outageReason(kind).isNotBlank())
            assertTrue(kind.name, FaStrings.outageReason(kind).isNotBlank())
        }
    }
}
