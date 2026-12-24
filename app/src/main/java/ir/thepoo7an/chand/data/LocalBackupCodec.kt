package ir.thepoo7an.chand.data

import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LocalBackupQuietHours(
    val enabled: Boolean = false,
    val startHour: Int = 23,
    val endHour: Int = 8
)

@Serializable
data class LocalBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = 0L,
    val holdings: List<PortfolioHolding> = emptyList(),
    val alerts: List<PriceAlert> = emptyList(),
    val pinnedIds: Set<String> = emptySet(),
    val quietHours: LocalBackupQuietHours? = null
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

enum class LocalBackupImportMode {
    MERGE,
    REPLACE
}

data class LocalBackupImportSummary(
    val holdingsCount: Int,
    val alertsCount: Int,
    val pinnedCount: Int
)

/**
 * Pure offline serializer/deserializer for backing up and restoring portfolio holdings, price
 * alerts, pinned assets, and quiet-hours settings via Android's zero-permission Storage Access
 * Framework (JSON & CSV). Backward-compatible with schema v1 payloads.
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
        pinnedIds: Set<String> = emptySet(),
        quietHours: LocalBackupQuietHours? = null,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String = json.encodeToString(
        LocalBackupPayload(
            schemaVersion = LocalBackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = exportedAtMillis,
            holdings = holdings,
            alerts = alerts,
            pinnedIds = pinnedIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            quietHours = quietHours?.let {
                LocalBackupQuietHours(
                    enabled = it.enabled,
                    startHour = it.startHour.coerceIn(0, 23),
                    endHour = it.endHour.coerceIn(0, 23)
                )
            }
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
        val cleanPins = payload.pinnedIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanQuietHours = payload.quietHours?.let {
            LocalBackupQuietHours(
                enabled = it.enabled,
                startHour = it.startHour.coerceIn(0, 23),
                endHour = it.endHour.coerceIn(0, 23)
            )
        }
        payload.copy(
            holdings = cleanHoldings,
            alerts = cleanAlerts,
            pinnedIds = cleanPins,
            quietHours = cleanQuietHours
        )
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

    fun mergePinnedIds(existing: Set<String>, imported: Set<String>): Set<String> =
        if (imported.isEmpty()) existing else existing + imported

    private fun escapeCsv(value: String): String {
        val safe = value.replace("\r", " ").replace("\n", " ")
        return if (safe.contains(',') || safe.contains('"')) {
            "\"${safe.replace("\"", "\"\"")}\""
        } else {
            safe
        }
    }
}
