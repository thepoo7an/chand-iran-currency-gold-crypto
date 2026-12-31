package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteExtraAsset

/**
 * The fiats the user added from the searchable list, as a process-wide holder like [LiveConfigRegistry].
 *
 * The refresh reads it at its start (hydrated from preferences, see MarketRepository), so every price
 * path - the live fetch, the cross-rate table and the dedupe key - sees the same set. The codes are
 * merged into the effective config as ordinary FIAT extra assets, which is how a live-config extra is
 * already priced; nothing about pricing is special-cased for a user-added currency.
 */
object UserCurrencyRegistry {

    /** A ceiling so a long list cannot make every refresh fetch an unbounded number of rates. */
    const val MAX_USER_FIATS = 20

    @Volatile
    private var codes: Set<String> = emptySet()

    fun codes(): Set<String> = codes

    /** Catalog codes the newest cross-rate table priced (set by the refresh). Search offers only these. */
    @Volatile
    private var priced: Set<String> = emptySet()

    fun pricedCodes(): Set<String> = priced

    fun setPricedCodes(tableCodes: Set<String>) {
        val catalog = UserFiatCatalog.all().map { it.code }.toSet()
        priced = tableCodes.asSequence().map { it.uppercase() }.filter { it in catalog }.toSet()
    }

    /** Keeps only catalog codes, upper-cases them, drops built-ins and caps the list. */
    fun setCodes(requested: Set<String>) {
        codes = clean(requested)
    }

    fun clean(requested: Set<String>): Set<String> {
        val builtIns = MarketPriceMapper.SUPPORTED_FIATS.map { it.id }.toSet()
        return requested
            .asSequence()
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() && it !in builtIns && it != "USD" && UserFiatCatalog.find(it) != null }
            .distinct()
            .take(MAX_USER_FIATS)
            .toSet()
    }

    /** The config with the user's fiats appended as FIAT extras (skipping ids the config already has). */
    fun withUserFiats(cfg: RemoteAppConfig): RemoteAppConfig {
        val chosen = codes
        if (chosen.isEmpty()) return cfg
        val existing = cfg.extraAssets.map { it.id }.toSet()
        val extras = chosen.sorted().mapNotNull { code ->
            if (code in existing) return@mapNotNull null
            val entry = UserFiatCatalog.find(code) ?: return@mapNotNull null
            RemoteExtraAsset(
                id = entry.code,
                symbol = entry.symbol,
                nameFa = entry.nameFa,
                nameEn = entry.nameEn,
                category = AssetCategory.FIAT,
                badgeText = entry.flag,
                accentHex = 0xFF64748B,
                fxCode = entry.code
            )
        }
        return if (extras.isEmpty()) cfg else cfg.copy(extraAssets = cfg.extraAssets + extras)
    }
}
