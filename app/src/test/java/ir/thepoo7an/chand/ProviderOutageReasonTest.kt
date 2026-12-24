package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.ui.components.MarketSourceBreakdownBuilder
import ir.thepoo7an.chand.ui.components.SourceBreakdownStatus
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * "Why is this provider missing from the price?" — answered per row, not only in the sources sheet.
 *
 * The breakdown sheet is opened from an asset, so it shows the providers that were *asked* for that asset.
 * A provider that did not answer used to say only "No provider response"; the row now carries the same
 * reason the sources sheet's outage section shows, taken from the persisted provider health of the cycle.
 * Nothing here invents a price or a time for a provider that never answered.
 */
class ProviderOutageReasonTest {

    private val now = 1_793_000_000_000L
    private val minutes = TimeUnit.MINUTES.toMillis(1)

    private fun usdAsset(candidates: List<SourceCandidateRecord>) = MarketAsset(
        id = "USD",
        symbol = "USD",
        nameFa = "دلار آمریکا",
        nameEn = "US Dollar",
        category = AssetCategory.FIAT,
        badgeText = "US",
        accentHex = 0xFF10B981,
        priceToman = 298_700.0,
        sourceLabel = "Wallex (USDT Free)",
        updatedAtMillis = now,
        fetchedAtMillis = now,
        freshness = DataFreshness.LIVE,
        sourceTimestampMillis = now - minutes,
        candidates = candidates
    )

    private fun included(name: String, price: Double = 298_700.0) = SourceCandidateRecord(
        sourceName = name,
        priceToman = price,
        rawPrice = price,
        sourceTimestampMillis = now - minutes,
        sourceTimestampRaw = "2026-11-28 09:26",
        fetchedAtMillis = now,
        status = CandidateStatus.INCLUDED
    )

    /** A provider that was asked and did not answer: no price, and (deliberately) no fetch time. */
    private fun failed(name: String) = SourceCandidateRecord(
        sourceName = name,
        priceToman = 0.0,
        sourceTimestampMillis = 0L,
        fetchedAtMillis = 0L,
        status = CandidateStatus.REJECTED,
        exclusionReason = CandidateExclusionReason.PROVIDER_FAILURE
    )

    private fun health(
        providerId: String,
        kind: ProviderFailureKind?,
        failureAt: Long = now,
        successAt: Long = 0L
    ) = ProviderHealthRecord(
        providerId = providerId,
        lastSuccessAtMillis = successAt,
        lastFailureAtMillis = if (kind == null) 0L else failureAt,
        lastFailureKind = kind,
        cooldownUntilMillis = if (kind == ProviderFailureKind.BLOCKED) failureAt + 30L * minutes else 0L,
        cooldownReason = if (kind == ProviderFailureKind.BLOCKED) kind else null
    )

    private fun model(
        providerHealth: List<ProviderHealthRecord>,
        isFa: Boolean = false
    ) = MarketSourceBreakdownBuilder.build(
        asset = usdAsset(
            listOf(
                included("Wallex", 298_700.0),
                included("Bitpin", 298_351.0),
                failed("Nobitex")
            )
        ),
        isFa = isFa,
        usePersianDigits = isFa,
        strings = if (isFa) FaStrings else EnStrings,
        referenceNowMillis = now,
        providerHealth = providerHealth
    )

    @Test
    fun `a downed provider's row says why it is down`() {
        val rows = model(listOf(health(ProviderHealth.NOBITEX, ProviderFailureKind.TIMEOUT)))
            .rows.associateBy { it.sourceName }

        val nobitex = rows.getValue("Nobitex")
        assertFalse("a provider that failed must not contribute", nobitex.contributedToFinal)
        assertEquals(SourceBreakdownStatus.UNAVAILABLE, nobitex.status)
        assertEquals(
            "the row must name the reason, not just the absence",
            "${EnStrings.exclusionReasonProviderFailure} · ${EnStrings.outage.timeout}",
            nobitex.exclusionReasonText
        )
        assertEquals(nobitex.exclusionReasonText, nobitex.contributionReasonText)
        assertNull("no price was reported", nobitex.reportedPriceToman)
        assertFalse("no response means no fetch time", nobitex.hasValidFetchedAt)
    }

    @Test
    fun `the same downed provider reads right in Persian`() {
        val rows = model(listOf(health(ProviderHealth.NOBITEX, ProviderFailureKind.BLOCKED)), isFa = true)
            .rows.associateBy { it.sourceName }

        assertEquals(
            "${FaStrings.exclusionReasonProviderFailure} · ${FaStrings.outage.blocked}",
            rows.getValue("Nobitex").exclusionReasonText
        )
    }

    @Test
    fun `every failure kind gets the sources sheet's own wording`() {
        ProviderFailureKind.entries.forEach { kind ->
            val row = model(listOf(health(ProviderHealth.NOBITEX, kind)))
                .rows.first { it.sourceName == "Nobitex" }

            assertEquals(
                "kind $kind",
                "${EnStrings.exclusionReasonProviderFailure} · ${EnStrings.outageReason(kind)}",
                row.exclusionReasonText
            )
        }
    }

    @Test
    fun `without a recorded failure the row keeps the generic reason`() {
        val row = model(listOf(health(ProviderHealth.NOBITEX, kind = null)))
            .rows.first { it.sourceName == "Nobitex" }

        assertEquals(EnStrings.exclusionReasonProviderFailure, row.exclusionReasonText)
    }

    @Test
    fun `a failure that has since been followed by a success is not described as the current outage`() {
        val row = model(
            listOf(
                health(
                    ProviderHealth.NOBITEX,
                    kind = ProviderFailureKind.TIMEOUT,
                    failureAt = now - 10L * minutes,
                    successAt = now - minutes
                )
            )
        ).rows.first { it.sourceName == "Nobitex" }

        assertEquals(
            "the provider answered after that failure, so its old kind must not explain this row",
            EnStrings.exclusionReasonProviderFailure,
            row.exclusionReasonText
        )
    }

    @Test
    fun `a provider whose id does not match the row is never blamed for it`() {
        val row = model(listOf(health(ProviderHealth.TGJU, ProviderFailureKind.BLOCKED)))
            .rows.first { it.sourceName == "Nobitex" }

        assertEquals(EnStrings.exclusionReasonProviderFailure, row.exclusionReasonText)
    }

    @Test
    fun `a failed provider is rejected and never enters the final price`() {
        val consensus = MarketPriceMapper.validateCrossSourcePrices(
            candidates = listOf(
                MarketPriceMapper.PriceCandidate("Wallex", 298_700.0, isPrimary = true, timestampMillis = now),
                MarketPriceMapper.PriceCandidate("Bitpin", 298_351.0, timestampMillis = now),
                MarketPriceMapper.PriceCandidate(
                    "Nobitex",
                    0.0,
                    unavailabilityReason = CandidateExclusionReason.PROVIDER_FAILURE
                )
            ),
            thresholdPct = MarketValidationConfig.CRYPTO_DISAGREEMENT_THRESHOLD_PCT,
            nowMillis = now
        )

        assertNotNull(consensus)
        assertEquals("the median is built only from the providers that answered", 298_525.5, consensus!!.price, 0.01)
        assertEquals(listOf("Wallex", "Bitpin"), consensus.acceptedSources)
        assertEquals(listOf("Nobitex"), consensus.excludedSources)
        assertFalse("a failure is not a disagreement", consensus.disputed)

        val nobitexRecord = consensus.candidateRecords.first { it.sourceName == "Nobitex" }
        assertEquals(CandidateExclusionReason.PROVIDER_FAILURE, nobitexRecord.exclusionReason)
        assertEquals("a provider that never answered was not fetched", 0L, nobitexRecord.fetchedAtMillis)
        val nobitexPrice = nobitexRecord.priceToman
        assertTrue(nobitexPrice == null || nobitexPrice <= 0.0)
    }
}
