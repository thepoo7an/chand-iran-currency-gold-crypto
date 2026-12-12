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
| Crude oil (`OilApiService`) | **empty batch** | No live Iranian oil source exists (`EMPTY_BATCH`); cached Brent is preserved with `CACHED` status and the card prints the `CACHED` badge, never the LIVE chip. The cached row keeps the `fetchedAtMillis` of the fetch that produced it (rewriting it made a stored price report "updated just now"), and the moment of the read is recorded in `servedFromCacheAtMillis`. With no cache the row is `UNAVAILABLE`: no USD value, no Toman value, no sparkline, no 24h change. |
| Foreign providers & TGJU | **removed** | `FinancialApiService`, `BinanceMarketService`, `CoinGeckoMarketService`, and `TgjuMarketService` were removed so only Iranian exchanges are contacted |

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
