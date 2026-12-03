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
| Frankfurter / gold spot (`FinancialApiService`) | done before this effort | already a separate service |
| Crude oil (`OilApiService`) | done before this effort | already a separate service |
| Bitpin | **done** | `BitpinMarketService` (documented `/api/v1/mkt/tickers/` quotes, legacy `/v1/mkt/markets/` still parsed, `/api/v1/mkt/candles/`), fixtures `fixtures/bitpin/{tickers,markets,candles_paxg_usdt_1h}.json` |
| Wallex | **done** | `WallexMarketService` (quotes + UDF history, incl. the USDT/BTC/ETH sparklines), fixtures `fixtures/wallex/{markets,udf_history}.json` |
| Nobitex | **done** | `NobitexMarketService` (Rial→Toman `apiv2` v3 orderbook quote, `/market/stats` USDT + Rial 24h stats, UDF history in Toman or USDT), fixtures `fixtures/nobitex/{orderbook_v3,orderbook,udf_history,udf_history_paxgusdt,market_stats,market_stats_invalid_currency}.json` |
| Binance | **done** | `BinanceMarketService` (24h USDT tickers, USD side only + klines, incl. the PAXG gold sparkline), fixtures `fixtures/binance/{ticker_24hr,klines}.json` |
| CoinGecko | **done** | `CoinGeckoMarketService` (USD `market_chart` history, the fallback when Binance klines are too short), fixture `fixtures/coingecko/market_chart.json` |
| TGJU | **done** | `TgjuMarketService` (ajax.json quotes, summary-table daily closes, per-slug unit scale), fixtures `fixtures/tgju/{ajax,summary_table}.json` |

## Binance is optional (decision 2026-12-03)

The app must work fully when Binance is filtered or blocked. Binance is one more input, never the only one.

| Value | Primary | Fallback | Last resort |
| --- | --- | --- | --- |
| Crypto dollar price (BTC, ETH, SOL, BNB, XRP, DOGE) | cross-source result of the USDT pairs of Nobitex (`/market/stats`), Bitpin (tickers), Wallex, plus Binance when it answers — same rule and `cryptoDisagreementThresholdPct` as every other price | — | `ASSET/TMN ÷ USDT/TMN` of the same exchange, labelled `Calculated USD (…)`, never a Toman input |
| Crypto 24h change, dollar high/low | USDT side of the selected source | USDT side of another accepted source | unavailable (never the Toman-side change) |
| Crypto Toman price | Wallex TMN, Bitpin IRT, Nobitex Rial ÷ 10 | Binance USDT × USDT/Toman (when Binance answered) | — |
| Gold-token quote (ounce change, high/low, spot candidate) | Binance PAXG | Bitpin PAXG → Nobitex PAXG → Bitpin XAUT → Nobitex XAUT, labelled `PAXG (Bitpin)` etc. | TGJU `ons` change; otherwise unavailable (never the USD/Toman change) |
| Gold 24h sparkline / chart | Binance PAXGUSDT klines when already answered | Nobitex PAXGUSDT UDF → Bitpin PAXG_USDT candles | empty (never the USDT curve) |
| BTC/ETH sparkline | Wallex TMN UDF | Nobitex IRT UDF | Binance klines |
| TON | Binance | — (no Iranian exchange lists a live TON market) | row kept as cached, else unavailable |
