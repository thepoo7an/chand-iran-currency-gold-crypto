package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.LocalBackupCodec
import ir.thepoo7an.chand.data.LocalBackupPayload
import ir.thepoo7an.chand.data.LocalBackupQuietHours
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupCodecTest {

    @Test
    fun `encodeJson and decodeJson round-trip valid holdings alerts pins and quietHours`() {
        val holdings = listOf(
            PortfolioHolding(
                id = "h1",
                assetId = "USD",
                quantity = 200.0,
                note = "Travel",
                updatedAtMillis = 100L,
                averageBuyPriceToman = 98_500.0
            )
        )
        val alerts = listOf(
            PriceAlert(
                id = "a1",
                assetId = "USD",
                upperBoundToman = 120_000.0,
                isEnabled = true
            )
        )
        val pinnedIds = setOf("USD", "GOLD_18K")
        val quietHours = LocalBackupQuietHours(enabled = true, startHour = 22, endHour = 7)

        val raw = LocalBackupCodec.encodeJson(
            holdings = holdings,
            alerts = alerts,
            pinnedIds = pinnedIds,
            quietHours = quietHours,
            exportedAtMillis = 999L
        )
        val decoded = LocalBackupCodec.decodeJson(raw).getOrThrow()

        assertEquals(LocalBackupPayload.CURRENT_SCHEMA_VERSION, decoded.schemaVersion)
        assertEquals(999L, decoded.exportedAtMillis)
        assertEquals(holdings, decoded.holdings)
        assertEquals(alerts, decoded.alerts)
        assertEquals(pinnedIds, decoded.pinnedIds)
        assertEquals(quietHours, decoded.quietHours)
    }

    @Test
    fun `decodeJson stays backward-compatible with schema v1 payloads`() {
        val v1Raw = """
            {
              "schemaVersion": 1,
              "exportedAtMillis": 12345,
              "holdings": [
                {"id": "h1", "assetId": "USD", "quantity": 50.0}
              ],
              "alerts": [
                {"id": "a1", "assetId": "USD", "upperBoundToman": 115000.0}
              ]
            }
        """.trimIndent()

        val decoded = LocalBackupCodec.decodeJson(v1Raw).getOrThrow()

        assertEquals(1, decoded.schemaVersion)
        assertEquals(12345L, decoded.exportedAtMillis)
        assertEquals(1, decoded.holdings.size)
        assertEquals(1, decoded.alerts.size)
        assertTrue(decoded.pinnedIds.isEmpty())
        assertNull(decoded.quietHours)
    }

    @Test
    fun `decodeJson clamps quietHours and trims pinnedIds`() {
        val raw = """
            {
              "schemaVersion": 2,
              "holdings": [],
              "alerts": [],
              "pinnedIds": [" USD ", "", "EUR"],
              "quietHours": {"enabled": true, "startHour": 30, "endHour": -3}
            }
        """.trimIndent()

        val decoded = LocalBackupCodec.decodeJson(raw).getOrThrow()

        assertEquals(setOf("USD", "EUR"), decoded.pinnedIds)
        assertEquals(LocalBackupQuietHours(enabled = true, startHour = 23, endHour = 0), decoded.quietHours)
    }

    @Test
    fun `decodeJson rejects unsupported schema version and empty payloads`() {
        assertTrue(LocalBackupCodec.decodeJson("").isFailure)
        assertTrue(LocalBackupCodec.decodeJson("""{"schemaVersion":99,"holdings":[],"alerts":[]}""").isFailure)
    }

    @Test
    fun `decodeJson filters invalid holdings and sanitizes bad buy prices`() {
        val raw = """
            {
              "schemaVersion": 1,
              "holdings": [
                {"id": "ok", "assetId": "GOLD_18K", "quantity": 2.5, "averageBuyPriceToman": -5, "note": " trim "},
                {"id": "bad_qty", "assetId": "USD", "quantity": 0},
                {"id": "", "assetId": "USD", "quantity": 10}
              ],
              "alerts": [
                {"id": "ok_alert", "assetId": "USD", "upperBoundToman": 120000},
                {"id": "bad_alert", "assetId": "USD"}
              ]
            }
        """.trimIndent()

        val decoded = LocalBackupCodec.decodeJson(raw).getOrThrow()
        assertEquals(1, decoded.holdings.size)
        assertEquals("ok", decoded.holdings.first().id)
        assertEquals("trim", decoded.holdings.first().note)
        assertNull(decoded.holdings.first().averageBuyPriceToman)
        assertEquals(1, decoded.alerts.size)
        assertEquals("ok_alert", decoded.alerts.first().id)
    }

    @Test
    fun `encodePortfolioCsv escapes commas and quotes`() {
        val csv = LocalBackupCodec.encodePortfolioCsv(
            listOf(
                PortfolioHolding(
                    id = "h1",
                    assetId = "USD",
                    quantity = 10.0,
                    averageBuyPriceToman = 90_000.0,
                    note = "bank, \"main\"",
                    updatedAtMillis = 42L
                )
            )
        )
        assertTrue(csv.contains("id,assetId,quantity,averageBuyPriceToman,note,updatedAtMillis"))
        assertTrue(csv.contains("\"bank, \"\"main\"\"\""))
    }

    @Test
    fun `mergeById replaces matching IDs and appends new ones`() {
        val existing = listOf(
            PortfolioHolding(id = "h1", assetId = "USD", quantity = 10.0),
            PortfolioHolding(id = "h2", assetId = "EUR", quantity = 5.0)
        )
        val imported = listOf(
            PortfolioHolding(id = "h1", assetId = "USD", quantity = 25.0),
            PortfolioHolding(id = "h3", assetId = "BTC", quantity = 0.1)
        )
        val merged = LocalBackupCodec.mergeById(existing, imported)
        assertEquals(3, merged.size)
        assertEquals(25.0, merged.first { it.id == "h1" }.quantity, 0.001)
    }

    @Test
    fun `mergePinnedIds preserves existing pins when imported is empty and unions otherwise`() {
        assertEquals(setOf("USD"), LocalBackupCodec.mergePinnedIds(setOf("USD"), emptySet()))
        assertEquals(
            setOf("USD", "EUR", "BTC"),
            LocalBackupCodec.mergePinnedIds(setOf("USD", "EUR"), setOf("EUR", "BTC"))
        )
    }
}
