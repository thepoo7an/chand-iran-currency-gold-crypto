# Source monitor and recorded provider fixtures

Nerkhnama reads its live prices from a handful of public endpoints it does not control. Two safety nets
catch a provider changing its API before users notice:

## 1. Recorded-fixture tests (every CI run)

`app/src/test/resources/fixtures/<provider>/*_20261206.json` are real responses recorded on 2026-12-06
(~10:06 UTC), trimmed to the pairs and currencies the app uses but otherwise unchanged in structure:

| Provider | Endpoint | Fixture |
|---|---|---|
| Wallex | `api.wallex.ir/v1/markets` | `wallex/markets_20261206.json` (one untraded `"-"` pair kept on purpose) |
| Wallex | `api.wallex.ir/v1/udf/history` (USDTTMN, 60) | `wallex/udf_usdttmn_60_20261206.json` |
| Bitpin | `api.bitpin.ir/api/v1/mkt/tickers/` | `bitpin/tickers_20261206.json` |
| Bitpin | `api.bitpin.ir/api/v1/mkt/candles/` (USDT_IRT, 1h) | `bitpin/candles_usdt_irt_1h_20261206.json` |
| Nobitex | `apiv2.nobitex.ir/market/stats` | `nobitex/market_stats_20261206.json` |
| Nobitex | `apiv2.nobitex.ir/v3/orderbook/USDTIRT` | `nobitex/orderbook_v3_usdtirt_20261206.json` (5 levels per side) |
| Global FX (jsDelivr) | `cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/…/usd.min.json` | `globalfx/usd_jsdelivr_latest_20261206.json` |
| Global FX (Cloudflare) | `latest.currency-api.pages.dev/…/usd.min.json` | `globalfx/usd_pages_latest_20261206.json` |

Nobitex `/market/udf/history` answered the recording machine with a Cloudflare 403, so its check runs on
the older `nobitex/udf_history.json` fixture.

`RecordedProviderFixturesTest` runs the app's real parsers (`WallexMarketService`, `BitpinMarketService`,
`NobitexMarketService`, `ProviderParsing.parseUdfSeries`, `FiatCrossRates.parseUsdTable`) on them through
the shared checks in `app/src/test/java/ir/thepoo7an/chand/sourcemonitor/SourceChecks.kt`, and proves the
checks catch a renamed field, a Rial/Toman mix-up, a stale or inverted cross-rate table, and cross-source
divergence.

To refresh a fixture, save the live response, trim it to the same pairs, keep the file's structure, give it
a new date suffix and update the expected values in the test.

## 2. Scheduled live monitor (`.github/workflows/source-monitor.yml`)

Every 6 hours (and on demand via *Run workflow*), the workflow runs `LiveSourceMonitorTest` with
`LIVE_SOURCE_CHECK=true`. Without that variable the test is skipped, so normal CI never touches the
network. The test fetches every endpoint above (live config defaults, the app's request headers), runs the
same `SourceChecks` and writes a JSON report; `scripts/source-monitor-report.py` turns it into the job
summary and a verdict.

| Answer the runner received | Classified as | Effect |
|---|---|---|
| Timeout, DNS/connection error, HTTP 401/403/407/408/425/429/451/5xx, Cloudflare challenge, an HTML page instead of JSON | **unreachable from runner** | warning in the job summary only (GitHub runners are foreign IPs; Iranian hosts often refuse them) |
| Other non-2xx (404, 400, …) | failure | endpoint moved / request no longer accepted |
| 2xx JSON the parsers cannot use: empty, missing symbols, non-positive or implausible values (USDT outside 20,000–2,000,000 Toman, AED/SAR off their pegs), unparseable or stale timestamps / table date | failure | format change |
| USDT/Toman of a source more than 3% from the median of the reachable sources; the two FX mirrors' EUR/USD more than 3% apart | failure | divergence |

On a failure, `scripts/source-monitor-issue.sh` opens one issue labelled `source-monitor`, or updates the
open one only when the set of failing checks changes (fingerprint in the issue body). When every reachable
check passes again, the issue is closed automatically. If the runner could reach nothing, nothing was
proven and the issue is left as it is.

Only the scheduled run on `main` (or a manual run on `main` without *dry run*) writes to issues; a manual
run on another branch is always a dry run. The workflow has `contents: read` and `issues: write` only,
never runs on pull requests, builds or publishes nothing, and uses no repository secret (the issue is
written with the run's own `GITHUB_TOKEN`).

Thresholds live in `SourceChecks` (`USDT_TOMAN_MIN/MAX`, `USDT_DIVERGENCE_PCT`, `FX_MIRROR_DIVERGENCE_PCT`).
