package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig

/**
 * Which rows a refresh should produce, after the live config has had its say: the built-in tables with
 * the per-asset overrides applied, plus the extra assets the config adds, minus everything it disables.
 *
 * It was four `buildList` blocks inside `fetchLiveMarket`, where a rename rule and a network fan-out read
 * as one function. These are pure - no client, no state, no clock - so the rules can be checked without a
 * refresh and the fan-out below is left to say what it actually does.
 */
internal object AssetCatalog {

    /**
     * Whether the config hides an asset. USD is the anchor every other price is derived from, so it stays
     * even when a config lists it: disabling it would leave nothing to price the rest against.
     */
    fun isDisabled(id: String, cfg: RemoteAppConfig): Boolean {
        if (id == "USD") return false
        if (id in cfg.disabledAssetIds) return true
        return cfg.assetOverrides.firstOrNull { it.id == id }?.enabled == false
    }

    /** The fiats to price: built-ins (overridden) plus config extras, both minus the disabled ones. */
    fun fiats(cfg: RemoteAppConfig): List<MarketPriceMapper.FiatSpec> = buildList {
        MarketPriceMapper.SUPPORTED_FIATS.forEach { spec ->
            if (!isDisabled(spec.id, cfg)) {
                val ov = cfg.assetOverrides.firstOrNull { it.id == spec.id }
                add(
                    spec.copy(
                        symbol = ov?.symbol ?: spec.symbol,
                        nameFa = ov?.nameFa ?: spec.nameFa,
                        nameEn = ov?.nameEn ?: spec.nameEn,
                        badge = ov?.badgeText ?: spec.badge,
                        accentHex = ov?.accentHex ?: spec.accentHex,
                        fxCode = ov?.fxCode ?: spec.fxCode
                    )
                )
            }
        }
        cfg.extraAssets
            .filter { it.category == AssetCategory.FIAT && !isDisabled(it.id, cfg) }
            .forEach { extra ->
                if (none { it.id == extra.id }) {
                    add(
                        MarketPriceMapper.FiatSpec(
                            id = extra.id,
                            symbol = extra.symbol,
                            nameFa = extra.nameFa,
                            nameEn = extra.nameEn,
                            badge = extra.badgeText,
                            accentHex = extra.accentHex,
                            fxCode = extra.fxCode ?: extra.symbol
                        )
                    )
                }
            }
    }

    /** The cryptocurrencies to price, on the same rules as [fiats]. */
    fun cryptos(cfg: RemoteAppConfig): List<MarketPriceMapper.CryptoSpec> = buildList {
        MarketPriceMapper.SUPPORTED_CRYPTOS.forEach { spec ->
            if (!isDisabled(spec.id, cfg)) {
                val ov = cfg.assetOverrides.firstOrNull { it.id == spec.id }
                add(
                    spec.copy(
                        nameFa = ov?.nameFa ?: spec.nameFa,
                        nameEn = ov?.nameEn ?: spec.nameEn,
                        badge = ov?.badgeText ?: spec.badge,
                        accentHex = ov?.accentHex ?: spec.accentHex
                    )
                )
            }
        }
        cfg.extraAssets
            .filter { it.category == AssetCategory.CRYPTO && !isDisabled(it.id, cfg) }
            .forEach { extra ->
                if (none { it.id == extra.id }) {
                    add(
                        MarketPriceMapper.CryptoSpec(
                            id = extra.id,
                            nameFa = extra.nameFa,
                            nameEn = extra.nameEn,
                            badge = extra.badgeText,
                            accentHex = extra.accentHex
                        )
                    )
                }
            }
    }
}
