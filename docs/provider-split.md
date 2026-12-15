# Splitting `MarketRemoteDataSource`

`MarketRemoteDataSource` is the single largest file in the project. It is being split **one
provider per change**, not in one big rewrite, so every step stays reviewable and CI-verifiable.

## The shape of a provider service

Each provider becomes one class in `ir.thepoo7an.chand.network`:

```kotlin
class XMarketService(private val client: OkHttpClient = NetworkConfig.sharedClient) {
    suspend fun fetchQuotes(nowMillis: Long = System.currentTimeMillis()): Map<String, ExchangeQuote>
    companion object { fun parseQuotesPayload(raw: String, nowMillis: Long = …): Map<…> }
}
```

Rules that the extracted services follow:

- **No dependency back on the aggregator.** Shared payload helpers live in `ProviderParsing`;
  the aggregator keeps thin delegating shims only until the last provider has moved.
- **Endpoint from the live config, with a built-in default.** `LiveConfigRegistry.currentConfig()
  .endpoints.…Url.ifBlank { DEFAULT }`, never a hard-coded URL at the call site.
- **Fetching goes through `NetworkConfig.executeGetWithRetry`** with an explicit
  `RequestProfile`, so timeouts, retries, and in-flight dedupe stay identical to the old path.
- **Degrade to nothing, never to zero.** An unreachable or malformed payload returns an empty map;
  a zero or non-numeric price is skipped. The aggregator treats "no quotes" as a failed provider.
- **`nowMillis` is never used as a source timestamp.** A quote without its own timestamp reports
  `0L` (unknown) so freshness chips cannot claim data is newer than it is.
- The aggregator only gains a constructor parameter and a one-line delegation:
  `private suspend fun fetchXQuotes(nowMillis: Long) = xApi.fetchQuotes(nowMillis)`.

## Contract tests come with the provider

Every extracted provider ships with a **contract test driven by a recorded payload** in
`app/src/test/resources/fixtures/<provider>/…`:

- the recorded response is parsed once and asserted field by field (Toman side, USD side, change,
  source timestamp in seconds *and* millis, unknown quote currency, zero price, malformed JSON);
- one end-to-end case feeds the same fixture through an OkHttp interceptor to prove that the
  fetch path and the parser agree.

When upstream changes a field, exactly one contract test fails — instead of prices silently
degrading across the whole app.

## Progress

| Provider | Status | Notes |
| --- | --- | --- |
| Bitpin | **active** | `BitpinMarketService` (`/api/v1/mkt/tickers/`, legacy `/v1/mkt/markets/`, `/api/v1/mkt/candles/`), fixtures `fixtures/bitpin/{tickers,markets,candles_paxg_usdt_1h}.json` |
| Wallex | **active** | `WallexMarketService` (quotes + UDF history, incl. USDT/BTC/ETH sparklines), fixtures `fixtures/wallex/{markets,udf_history,udf_btctmn_ohlc}.json` |
| Nobitex | **active** | `NobitexMarketService` (Rial→Toman `apiv2` v3 orderbook, `/market/stats` USDT + PAXG/XAUT + crypto stats, UDF history in Toman or USDT), fixtures `fixtures/nobitex/{orderbook_v3,orderbook,udf_history,udf_history_paxgusdt,market_stats,market_stats_invalid_currency}.json` |
| Crude oil (`OilApiService`) | **active (TGJU)** | Brent is the `oil_brent` row of TGJU's live `ajax.json` board (`TgjuMarketService.parseOilQuote`), read from the **same request** the CBI coins already make — one payload, two consumers. The row is USD per barrel and is never divided by ten (the coin `Rial → Toman` conversion does not apply); `dt = "low"` makes the change negative, and a row published without a delta keeps "no 24h change" instead of `0.00%`. `OilApiService.batchOf` keeps a failed request (provider marked failed) apart from a payload without the oil row (missing data); both keep the cached Brent as `CACHED`, keep the `fetchedAtMillis` of the fetch that produced it, and record the read in `servedFromCacheAtMillis`. With no cache the row is `UNAVAILABLE`: no USD value, no Toman value, no sparkline, no 24h change. A price outside the plausible barrel range is rejected as `INVALID` with the number kept in the source record. |
| TGJU | **active (coins + Brent)** | `TgjuMarketService` (`/ajax.json` for the CBI coin board *and* the Brent row, `/v1/market/indicator/summary-table-data/{slug}` for the daily coin archive), fixtures `fixtures/tgju/{ajax_coins,ajax_board_brent,summary_table_sekee}.json`. The Iranian aggregator was removed once and came back for the five coins under the owner's narrow exception (`docs/iran-first.md`, "Coins") and for Brent, which no Iranian exchange quotes. Nothing else is priced from it. |
| Foreign providers | **removed** | `FinancialApiService`, `BinanceMarketService` and `CoinGeckoMarketService` were removed so no price comes from a foreign host. The only foreign requests left are the signed live config, the updater, and the daily USD cross rate of fiats that have no Iranian source (`ForeignFxCrossRateService`), all documented in `docs/iran-first.md`. |

## What an outage looks like, for every provider

Every provider is fetched through `NetworkConfig.executeGetWithRetry(providerId, health)`, so the same table
holds for Wallex, Bitpin, Nobitex and TGJU — there is no provider-specific error handling to drift:

| The provider says | `ProviderFailureKind` | Retried? | Cooldown |
| --- | --- | --- | --- |
| 403 / 451, or a Cloudflare challenge (also one served as 200) | `BLOCKED` | no | 30 minutes |
| 429 with `Retry-After` (seconds or HTTP-date) | `RATE_LIMITED` | no | `Retry-After`, clamped to 1–30 minutes; 5 minutes when absent |
| 500 / 503 | `HTTP_5XX` | yes, the profile's budget | none |
| any other 4xx | `UNKNOWN` | no | none |
| 200 with an empty or blank body | `EMPTY` | no | none |
| 200 with unparseable / unusable JSON | `MALFORMED` | no | none |
| read timeout, or the live-fetch budget cancelling the call | `TIMEOUT` | no | none (not an unreachable strike) |
| connect timeout, TLS failure, refused connection, DNS failure | `UNREACHABLE` | no | 3 strikes (2 for a foreign host) → 10 minutes; relabelled `OFFLINE` by an all-offline cycle |

Rules that hold across all four: a 200 is **not** a success — the success stamp, and with it the clearing of a
cooldown, happens only after the parser produced a usable payload; a failed fetch yields an empty map/list, never
a zero price; the rows that survive are painted from the stored snapshot with `CACHED` freshness; and a rejected
candidate never enters the median. The user-visible half is in one place too: the sources sheet's outage section
and each `PROVIDER_FAILURE` row in the breakdown sheet print the same wording for the same kind
(`strings.outageReason`), with the provider's last success and, while it is parked, when it will be retried.

## Iranian-exchanges-only pricing rules

| Value | Primary | Fallback | Last resort |
| --- | --- | --- | --- |
| Free-market USD & USDT | Median/consensus of USDT/Toman on `Wallex`, `Bitpin`, and `Nobitex` | Cached USD anchor (`CACHED`) | Built-in offline reference (`UNAVAILABLE`) |
| Crypto dollar price (`BTC`, `ETH`, `SOL`, `BNB`, `XRP`, `DOGE`) | Consensus of USDT pairs on `Nobitex` (`/market/stats`), `Bitpin`, and `Wallex` | — | `ASSET/TMN ÷ USDT/TMN` of the same exchange, labelled `Calculated USD (…)`, never a Toman input |
| Crypto 24h change, dollar high/low | USDT side of the selected source | USDT side of another accepted source | unavailable (never the Toman-side change) |
| Crypto Toman price | `Wallex` TMN, `Bitpin` IRT, `Nobitex` Rial ÷ 10 | — | Cached snapshot (`CACHED`) or unavailable (`UNAVAILABLE`) |
| Gold ounce (`XAU`) | `Bitpin` `PAXG` → `Nobitex` `PAXG` → `Bitpin` `XAUT` → `Nobitex` `XAUT` (labelled `PAXG (Bitpin)` etc.) × USD | Cached snapshot | Offline reference (`UNAVAILABLE`) |
| Benchmark gold (`GRAM`, `GRAM24`, `MESGHAL`) | Derived from `XAU × USD` (`isCalculatedPrice = true`) | Cached snapshot (`CACHED`) | `UNAVAILABLE` |
| Crypto sparkline / chart | `Wallex` TMN UDF | `Nobitex` IRT UDF | Device observations (`PriceSampleStore`, 24H only) |
