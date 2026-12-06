package ir.thepoo7an.chand.sourcemonitor

import ir.thepoo7an.chand.network.CloudflareChallenge
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs [SourceChecks] against a set of endpoints and classifies every answer.
 *
 * GitHub's runners sit on foreign IPs, and Iranian exchanges routinely refuse those (403, a WAF page, a
 * Cloudflare challenge, a timeout). Such an answer says nothing about the app's users in Iran, so it is
 * [Status.UNREACHABLE]: a warning in the job summary, never an issue. Only an answer the runner actually
 * received and that the app's parsers cannot use - or prices that disagree across sources - is a
 * [Status.FAILURE], which the workflow turns into the single `source-monitor` issue.
 *
 * The HTTP layer is a parameter ([run]'s `fetch`) so the whole pipeline is exercised offline by
 * [ir.thepoo7an.chand.RecordedProviderFixturesTest] on every CI run.
 */
object SourceMonitor {

    enum class Status { OK, UNREACHABLE, FAILURE }

    /** What the runner received for one GET. */
    data class HttpAnswer(
        val code: Int,
        val body: String,
        val contentType: String? = null,
        val server: String? = null,
        val cfMitigated: String? = null
    )

    data class EndpointReport(
        val id: String,
        val provider: String,
        val url: String,
        val status: Status,
        val httpCode: Int?,
        val detail: String,
        val usdtToman: Double? = null,
        val eurPerUsd: Double? = null
    )

    data class Report(
        val generatedAtMillis: Long,
        val endpoints: List<EndpointReport>,
        /** Real failures: format changes, empty payloads, implausible values, cross-source divergence. */
        val realFailures: List<String>,
        /** Endpoints the runner could not reach (geo-block, WAF, timeout): informational only. */
        val unreachable: List<String>
    ) {
        val verifiedCount: Int get() = endpoints.count { it.status == Status.OK }
    }

    /**
     * Statuses that mean "this runner was refused or the host is having a moment", not "the API changed":
     * auth/proxy walls, request timeout, too early / too many requests, legal-reasons geo-blocks.
     */
    private val UNREACHABLE_CODES = setOf(401, 403, 407, 408, 425, 429, 451)

    fun classify(endpoint: SourceChecks.Endpoint, answer: HttpAnswer?, error: Throwable?, nowMillis: Long): EndpointReport {
        fun report(status: Status, detail: String, result: SourceChecks.Result? = null) = EndpointReport(
            id = endpoint.id,
            provider = endpoint.provider,
            url = endpoint.url,
            status = status,
            httpCode = answer?.code,
            detail = detail,
            usdtToman = result?.usdtToman,
            eurPerUsd = result?.eurPerUsd
        )
        if (error != null || answer == null) {
            val what = error?.let { "${it::class.java.simpleName}: ${it.message.orEmpty()}" } ?: "no answer"
            return report(Status.UNREACHABLE, "network error from runner ($what)")
        }
        if (CloudflareChallenge.isChallenge(answer.cfMitigated, answer.contentType, answer.server, answer.body)) {
            return report(Status.UNREACHABLE, "Cloudflare challenge served to the runner (HTTP ${answer.code})")
        }
        if (answer.code in UNREACHABLE_CODES || answer.code >= 500) {
            return report(Status.UNREACHABLE, "HTTP ${answer.code} from runner (geo-block, rate limit or host outage)")
        }
        if (answer.code !in 200..299) {
            return report(Status.FAILURE, "HTTP ${answer.code}: endpoint moved or no longer accepts the app's request")
        }
        // Every endpoint here is a JSON API; an HTML page with 2xx is a block/WAF page, not a new format.
        if (answer.body.trimStart().startsWith("<")) {
            return report(Status.UNREACHABLE, "HTML page instead of JSON (HTTP ${answer.code}; likely a geo-block or WAF page)")
        }
        val result = runCatching { endpoint.check(answer.body, nowMillis) }
            .getOrElse { SourceChecks.Result(listOf("check crashed: ${it::class.java.simpleName}: ${it.message}")) }
        return if (result.ok) {
            report(Status.OK, result.summary, result)
        } else {
            report(Status.FAILURE, result.problems.joinToString("; "), result)
        }
    }

    fun run(
        endpoints: List<SourceChecks.Endpoint>,
        nowMillis: Long,
        fetch: (url: String) -> HttpAnswer
    ): Report {
        val reports = endpoints.map { ep ->
            var answer: HttpAnswer? = null
            var error: Throwable? = null
            try {
                answer = fetch(ep.url)
            } catch (t: Exception) {
                error = t
            }
            classify(ep, answer, error, nowMillis)
        }
        val failures = mutableListOf<String>()
        reports.filter { it.status == Status.FAILURE }.forEach { failures += "${it.id} (${it.provider}): ${it.detail}" }

        val usdt = reports.filter { it.status == Status.OK }
            .mapNotNull { r -> r.usdtToman?.let { r.id to it } }
            .toMap()
        val outliers = SourceChecks.usdtDivergence(usdt)
        if (outliers.isNotEmpty()) {
            val all = usdt.entries.joinToString { "${it.key}=${SourceChecks.fmt(it.value)}" }
            failures += "USDT/Toman divergence above ${SourceChecks.USDT_DIVERGENCE_PCT}% from the median: " +
                outliers.entries.joinToString { "${it.key} ${String.format(java.util.Locale.US, "%+.2f", it.value)}%" } +
                " (all: $all)"
        }

        val fx = reports.filter { it.status == Status.OK && it.eurPerUsd != null }
        if (fx.size >= 2) {
            val pct = SourceChecks.fxMirrorDivergencePct(fx[0].eurPerUsd, fx[1].eurPerUsd)
            if (pct != null && pct > SourceChecks.FX_MIRROR_DIVERGENCE_PCT) {
                failures += "Global FX mirrors disagree on EUR/USD by ${String.format(java.util.Locale.US, "%.2f", pct)}% " +
                    "(${fx[0].id}=${fx[0].eurPerUsd}, ${fx[1].id}=${fx[1].eurPerUsd})"
            }
        }

        val unreachable = reports.filter { it.status == Status.UNREACHABLE }.map { "${it.id} (${it.provider}): ${it.detail}" }
        return Report(nowMillis, reports, failures, unreachable)
    }

    fun toJson(report: Report): String {
        val root = JSONObject()
        root.put("generatedAtMillis", report.generatedAtMillis)
        root.put("verifiedCount", report.verifiedCount)
        root.put("realFailures", JSONArray(report.realFailures))
        root.put("unreachable", JSONArray(report.unreachable))
        val eps = JSONArray()
        report.endpoints.forEach { r ->
            eps.put(
                JSONObject()
                    .put("id", r.id)
                    .put("provider", r.provider)
                    .put("url", r.url)
                    .put("status", r.status.name)
                    .put("httpCode", r.httpCode ?: JSONObject.NULL)
                    .put("detail", r.detail)
                    .put("usdtToman", r.usdtToman ?: JSONObject.NULL)
                    .put("eurPerUsd", r.eurPerUsd ?: JSONObject.NULL)
            )
        }
        root.put("endpoints", eps)
        return root.toString(2)
    }
}
