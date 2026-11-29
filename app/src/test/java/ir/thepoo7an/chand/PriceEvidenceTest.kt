package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.network.ObservationKind
import ir.thepoo7an.chand.network.PriceEvidence
import ir.thepoo7an.chand.network.SourceTimestampParsing
import ir.thepoo7an.chand.ui.components.MarketSourceBreakdownBuilder
import ir.thepoo7an.chand.ui.components.SourceBreakdownStatus
import ir.thepoo7an.chand.ui.strings.EnStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * The USD card of the reported bug, as a fixture: the displayed price was marked CACHED while both of
 * its contributing quotes were stale, one of them published no observation time at all, and a third
 * provider was down. These tests pin what each of those facts is allowed to claim.
 */
class PriceEvidenceTest {

    private val now = 1_793_000_000_000L
    private val fresh = MarketValidationConfig.FIAT_GOLD_LIVE_MAX_AGE_MILLIS
    private val minutes = TimeUnit.MINUTES.toMillis(1)

    private fun usdAsset(
        freshness: DataFreshness = DataFreshness.CACHED,
        candidates: List<SourceCandidateRecord>,
        servedFromCacheAtMillis: Long = 0L
    ) = MarketAsset(
        id = "USD",
        symbol = "USD",
        nameFa = "دلار آمریکا",
        nameEn = "US Dollar",
        category = AssetCategory.FIAT,
        badgeText = "US",
        accentHex = 0xFF10B981,
        priceToman = 298_700.0,
        sourceLabel = "TGJU (Free)",
        updatedAtMillis = now,
        fetchedAtMillis = now,
        freshness = freshness,
        sourceTimestampMillis = now - 20L * 60L * minutes,
        candidates = candidates,
        servedFromCacheAtMillis = servedFromCacheAtMillis
    )

    private fun candidate(
        name: String,
        price: Double = 298_700.0,
        ts: Long = 0L,
        raw: String = "",
        fetchedAt: Long = now,
        status: CandidateStatus = CandidateStatus.INCLUDED,
        reason: CandidateExclusionReason? = null,
        primary: Boolean = false
    ) = SourceCandidateRecord(
        sourceName = name,
        priceToman = price,
        rawPrice = price,
        sourceTimestampMillis = ts,
        sourceTimestampRaw = raw,
        fetchedAtMillis = fetchedAt,
        isPrimary = primary,
        status = status,
        exclusionReason = reason
    )

    private fun derive(asset: MarketAsset) = PriceEvidence.derive(
        asset = asset,
        nowMillis = now,
        maxAgeMillis = MarketValidationConfig.liveMaxAgeMillisFor(asset.category)
    )

    // --- 1. final price selection ------------------------------------------------------------

    @Test
    fun `a stale quote in the mix keeps the final price delayed even after a successful fetch`() {
        val evidence = derive(
            usdAsset(
                candidates = listOf(
                    candidate("TGJU", ts = now - 3L * minutes, raw = "2026-11-28 09:26", primary = true),
                    candidate("Bitpin", price = 298_351.0, ts = now - 26L * 60L * minutes, raw = "2026-11-27 07:29")
                )
            )
        )

        assertEquals(DataFreshness.DELAYED, evidence.status)
        assertEquals(listOf("TGJU", "Bitpin"), evidence.contributingNames)
        assertEquals(listOf("Bitpin"), evidence.sourcesStale)
        assertEquals(now - 3L * minutes, evidence.newestObservationMillis)
        assertEquals(now - 26L * 60L * minutes, evidence.oldestObservationMillis)
    }

    @Test
    fun `all-fresh contributing quotes are the only way to a live verdict`() {
        val evidence = derive(
            usdAsset(
                candidates = listOf(
                    candidate("TGJU", ts = now - 2L * minutes, raw = "2026-11-28 09:27"),
                    candidate("Bitpin", price = 298_351.0, ts = now - 4L * minutes, raw = "2026-11-28 09:25")
                )
            )
        )

        assertEquals(DataFreshness.LIVE, evidence.status)
        assertTrue(evidence.hasVerifiedObservation)
        assertTrue(evidence.sourcesStale.isEmpty())
        assertTrue(evidence.sourcesWithUnknownTime.isEmpty())
    }

    // --- 2. missing timestamps ---------------------------------------------------------------

    @Test
    fun `a provider that publishes no timestamp may contribute but never makes the price fresh`() {
        val evidence = derive(
            usdAsset(
                candidates = listOf(
                    candidate("TGJU", ts = now - 2L * minutes, raw = "2026-11-28 09:27", primary = true),
                    // Bitpin's payload carries no observation time at all - the reported case.
                    candidate("Bitpin", price = 298_351.0, ts = 0L, raw = "")
                )
            )
        )

        assertEquals(DataFreshness.DELAYED, evidence.status)
        assertEquals(listOf("Bitpin"), evidence.sourcesWithUnknownTime)
        assertTrue("an unknown time is not a fresh observation", evidence.contributing.none {
            it.sourceName == "Bitpin" && it.kind == ObservationKind.OBSERVED
        })
    }

    @Test
    fun `every contributing quote without a time leaves the timestamp unknown rather than assumed`() {
        val evidence = derive(
            usdAsset(
                candidates = listOf(candidate("Bitpin", ts = 0L), candidate("Nobitex", ts = 0L))
            )
        )

        assertEquals(DataFreshness.DELAYED, evidence.status)
        assertEquals(0L, evidence.newestObservationMillis)
        assertEquals(0L, evidence.oldestObservationMillis)
        assertEquals(listOf("Bitpin", "Nobitex"), evidence.sourcesWithUnknownTime)
    }

    @Test
    fun `a future timestamp is not trusted as an observation`() {
        val evidence = derive(
            usdAsset(candidates = listOf(candidate("TGJU", ts = now + 3L * 24L * 60L * minutes)))
        )

        assertEquals(ObservationKind.FUTURE, evidence.contributing.single().kind)
        assertEquals(DataFreshness.DELAYED, evidence.status)
        assertEquals(listOf("TGJU"), evidence.sourcesWithUnknownTime)
    }

    // --- 3. date-only timestamps -------------------------------------------------------------

    @Test
    fun `a calendar date is never upgraded to midnight`() {
        // What the screenshot shows: TGJU's date-only value parsed to *some* instant. Even when a millis
        // exists, a published date is not an observation.
        val midnight = 1_792_521_000_000L // 1405/09/07 00:00 Tehran
        val record = candidate("TGJU", ts = midnight, raw = "1405/09/07")

        assertEquals(ObservationKind.DATE_ONLY, PriceEvidence.classify(record, now, fresh))

        val evidence = derive(usdAsset(candidates = listOf(record)))
        assertEquals(DataFreshness.DELAYED, evidence.status)
        assertEquals(listOf("TGJU"), evidence.sourcesWithDateOnlyTime)
        assertTrue("a date-only value must not be reported as an instant", evidence.sourcesStale.isEmpty())
    }

    @Test
    fun `calendar dates are recognised in every shape the providers use`() {
        listOf("1405/09/07", "2026-11-28", "2026/11/28", "2026.11.28", "2026-11").forEach { raw ->
            assertTrue("$raw is a date, not a timestamp", SourceTimestampParsing.isDateOnly(raw))
            assertFalse("$raw has no time of day", SourceTimestampParsing.hasTimeOfDay(raw))
        }
        listOf("2026-11-28 09:14", "2026-11-28T09:14:00Z", "1405/09/07 09:14:00").forEach { raw ->
            assertFalse("$raw carries a time", SourceTimestampParsing.isDateOnly(raw))
            assertTrue("$raw is an instant", SourceTimestampParsing.hasTimeOfDay(raw))
        }
        assertFalse("blank is unknown, not a date", SourceTimestampParsing.isDateOnly(""))
        assertFalse(SourceTimestampParsing.isDateOnly(null))
    }

    @Test
    fun `parsing a date-only TGJU value yields no timestamp instead of a fabricated one`() {
        assertNull(MarketRemoteDataSource.parseTgjuTimestampMillis("1405/09/07"))
        assertNull(MarketRemoteDataSource.parseTgjuTimestampMillis("2026-11-28"))
        assertNotNull(MarketRemoteDataSource.parseTgjuTimestampMillis("2026-11-28 09:14:00"))
    }

    // --- 4. cached quotes --------------------------------------------------------------------

    @Test
    fun `serving from the snapshot is reported next to the verdict instead of replacing it`() {
        val asset = usdAsset(
            candidates = listOf(candidate("TGJU", ts = now - 45L * 60L * minutes, raw = "2026-11-27 06:10")),
            servedFromCacheAtMillis = now - 5L * minutes
        )
        val evidence = derive(asset)

        assertEquals(DataFreshness.DELAYED, evidence.status)
        assertTrue(evidence.servedFromCache)
        assertEquals(now - 5L * minutes, evidence.servedFromCacheAtMillis)
    }

    @Test
    fun `a revalidated price does not claim to be cached`() {
        val evidence = derive(
            usdAsset(candidates = listOf(candidate("TGJU", ts = now - minutes, raw = "2026-11-28 09:29")))
        )

        assertFalse(evidence.servedFromCache)
        assertEquals(DataFreshness.LIVE, evidence.status)
    }

    // --- 5. unavailable providers ------------------------------------------------------------

    @Test
    fun `an unavailable provider is excluded from the price and counted nowhere else`() {
        val evidence = derive(
            usdAsset(
                candidates = listOf(
                    candidate("TGJU", ts = now - 2L * minutes, raw = "2026-11-28 09:27", primary = true),
                    candidate("Wallex", price = 0.0, ts = 0L, fetchedAt = 0L, status = CandidateStatus.REJECTED,
                        reason = CandidateExclusionReason.PROVIDER_FAILURE)
                )
            )
        )

        assertEquals(listOf("TGJU"), evidence.contributingNames)
        assertEquals(DataFreshness.LIVE, evidence.status)
    }

    @Test
    fun `no contributing quote means an unavailable price, never a fresh one`() {
        val evidence = derive(
            usdAsset(
                candidates = listOf(
                    candidate("TGJU", price = 0.0, status = CandidateStatus.REJECTED,
                        reason = CandidateExclusionReason.PROVIDER_FAILURE, fetchedAt = 0L)
                )
            )
        )

        assertEquals(DataFreshness.UNAVAILABLE, evidence.status)
        assertTrue(evidence.contributing.isEmpty())
    }

    // --- 6. the reported screenshot, end to end ----------------------------------------------

    @Test
    fun `the reported USD breakdown reports stale contributing quotes, not a cached verdict`() {
        val asset = usdAsset(
            freshness = DataFreshness.CACHED,
            servedFromCacheAtMillis = now - 40L * 60L * minutes,
            candidates = listOf(
                candidate("TGJU", ts = now - 33L * 60L * minutes, raw = "1405/09/07 00:00", primary = true),
                candidate("Bitpin", price = 298_351.0, ts = 0L, raw = ""),
                candidate("Wallex", price = 0.0, ts = 0L, fetchedAt = 0L, status = CandidateStatus.REJECTED,
                    reason = CandidateExclusionReason.PROVIDER_FAILURE)
            )
        )

        val model = MarketSourceBreakdownBuilder.build(
            asset = asset,
            isFa = false,
            usePersianDigits = false,
            strings = EnStrings,
            referenceNowMillis = now
        )

        // The headline is the verdict of the quotes that produced the price, not the fact that a snapshot
        // was painted first.
        assertEquals("the headline follows the quotes, not the cache", DataFreshness.DELAYED, model.freshness)
        assertEquals("a delayed price must not wear the cached badge", EnStrings.delayedBadge, model.freshnessLabel)
        assertTrue(model.servedFromCache)
        assertNotNull("the sheet must say the price came from a stored snapshot", model.servedFromCacheAtText)
        assertNotNull("the sheet must summarise how many sources were actually used", model.evidenceSummaryText)

        val rows = model.rows.associateBy { it.sourceName }
        val tgju = rows.getValue("TGJU")
        assertEquals("TGJU contributed but its observation is stale", SourceBreakdownStatus.DELAYED, tgju.status)
        assertTrue("a stale quote still contributes: it is the last good price", tgju.contributedToFinal)
        assertEquals("33 minutes old is past the fiat live window", ObservationKind.STALE, tgju.observationKind)
        assertEquals("1405/09/07 00:00", tgju.rawSourceTimestamp)
        assertNotNull("the row must say why it is in the price", tgju.contributionReasonText)

        val bitpin = rows.getValue("Bitpin")
        assertTrue(bitpin.contributedToFinal)
        assertEquals(ObservationKind.UNKNOWN, bitpin.observationKind)
        assertEquals(EnStrings.sourceTimestampUnknown, bitpin.timestampText)
        assertEquals("the row must say the contribution rests on an unknown time", EnStrings.contributionReasonUnknownTime, bitpin.contributionReasonText)
        assertTrue("Bitpin answered, so its *fetch* time is real even though its observation time is not",
            bitpin.hasValidFetchedAt)
        assertFalse("Bitpin's response carried no observation time", bitpin.hasValidTimestamp)

        val wallex = rows.getValue("Wallex")
        assertFalse(wallex.contributedToFinal)
        assertEquals("a provider that never answered is unavailable, not rejected", SourceBreakdownStatus.UNAVAILABLE, wallex.status)
        assertEquals(EnStrings.exclusionReasonProviderFailure, wallex.exclusionReasonText)
        assertFalse(wallex.hasValidFetchedAt)
    }

    @Test
    fun `an unverified provider contributes but the row says its observation time is unknown`() {
        val model = MarketSourceBreakdownBuilder.build(
            asset = usdAsset(candidates = listOf(candidate("Bitpin", ts = 0L, raw = ""), candidate("Nobitex", ts = 0L))),
            isFa = true,
            usePersianDigits = true,
            strings = ir.thepoo7an.chand.ui.strings.FaStrings,
            referenceNowMillis = now
        )

        assertEquals(DataFreshness.DELAYED, model.freshness)
        assertTrue(model.rows.all { it.contributedToFinal })
        assertTrue(model.rows.all { it.observationKind == ObservationKind.UNKNOWN })
        assertTrue(model.rows.all { it.timestampText == ir.thepoo7an.chand.ui.strings.FaStrings.sourceTimestampUnknown })
    }
}
