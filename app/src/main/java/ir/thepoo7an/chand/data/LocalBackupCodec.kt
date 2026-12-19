package ir.thepoo7an.chand.data

import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LocalBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = 0L,
    val holdings: List<PortfolioHolding> = emptyList(),
    val alerts: List<PriceAlert> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Pure offline serializer/deserializer for backing up and restoring portfolio holdings and price
 * alerts via Android's zero-permission Storage Access Framework (JSON & CSV).
 */
object LocalBackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeJson(
        holdings: List<PortfolioHolding>,
        alerts: List<PriceAlert>,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String = json.encodeToString(
        LocalBackupPayload(
            schemaVersion = LocalBackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = exportedAtMillis,
            holdings = holdings,
            alerts = alerts
        )
    )

    fun decodeJson(raw: String): Result<LocalBackupPayload> = runCatching {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Empty backup file" }
        val payload = json.decodeFromString<LocalBackupPayload>(trimmed)
        require(payload.schemaVersion in 1..LocalBackupPayload.CURRENT_SCHEMA_VERSION) {
            "Unsupported backup schema version: ${payload.schemaVersion}"
        }
        val cleanHoldings = payload.holdings.filter {
            it.id.isNotBlank() && it.assetId.isNotBlank() && it.quantity.isFinite() && it.quantity > 0.0
        }.map { h ->
            h.copy(
                averageBuyPriceToman = h.averageBuyPriceToman?.takeIf { it.isFinite() && it > 0.0 },
                note = h.note.trim()
            )
        }
        val cleanAlerts = payload.alerts.filter {
            it.id.isNotBlank() && it.assetId.isNotBlank() && it.hasValidBounds
        }
        payload.copy(holdings = cleanHoldings, alerts = cleanAlerts)
    }

    fun encodePortfolioCsv(holdings: List<PortfolioHolding>): String = buildString {
        appendLine("id,assetId,quantity,averageBuyPriceToman,note,updatedAtMillis")
        holdings.forEach { h ->
            append(escapeCsv(h.id)).append(',')
            append(escapeCsv(h.assetId)).append(',')
            append(h.quantity).append(',')
            append(h.averageBuyPriceToman?.toString().orEmpty()).append(',')
            append(escapeCsv(h.note)).append(',')
            append(h.updatedAtMillis)
            append('\n')
        }
    }

    fun mergeById(
        existingHoldings: List<PortfolioHolding>,
        importedHoldings: List<PortfolioHolding>
    ): List<PortfolioHolding> {
        if (importedHoldings.isEmpty()) return existingHoldings
        val byId = LinkedHashMap<String, PortfolioHolding>()
        existingHoldings.forEach { byId[it.id] = it }
        importedHoldings.forEach { byId[it.id] = it }
        return byId.values.toList()
    }

    fun mergeAlertsById(
        existingAlerts: List<PriceAlert>,
        importedAlerts: List<PriceAlert>
    ): List<PriceAlert> {
        if (importedAlerts.isEmpty()) return existingAlerts
        val byId = LinkedHashMap<String, PriceAlert>()
        existingAlerts.forEach { byId[it.id] = it }
        importedAlerts.forEach { byId[it.id] = it }
        return byId.values.toList()
    }

    private fun escapeCsv(value: String): String {
        val safe = value.replace("\r", " ").replace("\n", " ")
        return if (safe.contains(',') || safe.contains('"')) {
            "\"${safe.replace("\"", "\"\"")}\""
        } else {
            safe
        }
    }
}
