package ir.thepoo7an.chand.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.PriceTrendDirection
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend

@Composable
internal fun WidgetHomePreviewCard(
    prefs: AppPreferences,
    strings: ChandStrings,
    usdPreview: MarketAsset?,
    eurPreview: MarketAsset?,
    goldPreview: MarketAsset?
) {
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val previewAlpha = if (!prefs.widgetTranslucent) 1f else when {
        prefs.widgetOpacityPercent <= 58 -> 0.50f
        prefs.widgetOpacityPercent >= 78 -> 0.85f
        else -> 0.70f
    }
    val isLightTheme = prefs.themeMode == ThemeMode.LIGHT
    val previewCardBg = if (isLightTheme) {
        Color.White.copy(alpha = previewAlpha)
    } else {
        Color(0xFF080B10).copy(alpha = previewAlpha)
    }
    val previewBorder = if (isLightTheme) {
        Color(0xFF0F172A).copy(alpha = if (prefs.widgetTranslucent) 0.18f else 0.10f)
    } else {
        Color.White.copy(alpha = if (prefs.widgetTranslucent) 0.24f else 0.12f)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF1E3A8A),
                        Color(0xFF6D28D9),
                        Color(0xFF0F766E)
                    )
                )
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = previewCardBg,
                border = BorderStroke(1.dp, previewBorder),
                modifier = Modifier.width(196.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    data class PreviewRow(
                        val flag: String,
                        val code: String,
                        val price: String,
                        val trend: PriceTrendDirection
                    )
                    val sampleRows = listOf(
                        PreviewRow(
                            usdPreview?.badgeText ?: "🇺🇸",
                            if (isFa) "دلار" else "USD",
                            usdPreview?.priceToman?.takeIf { it > 0.0 }?.let { NumberFormatters.formatToman(it, prefs.usePersianDigits) }
                                ?: NumberFormatters.formatToman(100_045.0, prefs.usePersianDigits),
                            if (usdPreview != null) {
                                resolvePriceTrend(usdPreview.change24hToman, usdPreview.change24hPercent, usdPreview.hasUsablePrimaryPrice)
                            } else {
                                PriceTrendDirection.UP
                            }
                        ),
                        PreviewRow(
                            eurPreview?.badgeText ?: "🇪🇺",
                            if (isFa) "یورو" else "EUR",
                            eurPreview?.priceToman?.takeIf { it > 0.0 }?.let { NumberFormatters.formatToman(it, prefs.usePersianDigits) }
                                ?: NumberFormatters.formatToman(109_755.0, prefs.usePersianDigits),
                            if (eurPreview != null) {
                                resolvePriceTrend(eurPreview.change24hToman, eurPreview.change24hPercent, eurPreview.hasUsablePrimaryPrice)
                            } else {
                                PriceTrendDirection.DOWN
                            }
                        ),
                        PreviewRow(
                            goldPreview?.badgeText ?: "✨",
                            if (isFa) "طلا" else "GOLD",
                            goldPreview?.priceToman?.takeIf { it > 0.0 }?.let { NumberFormatters.formatToman(it, prefs.usePersianDigits) }
                                ?: NumberFormatters.formatToman(7_403_000.0, prefs.usePersianDigits),
                            if (goldPreview != null) {
                                resolvePriceTrend(goldPreview.change24hToman, goldPreview.change24hPercent, goldPreview.hasUsablePrimaryPrice)
                            } else {
                                PriceTrendDirection.UP
                            }
                        )
                    )
                    sampleRows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(text = row.flag, fontSize = 11.sp)
                                Text(
                                    text = row.code,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isLightTheme) Color(0xFF4B5563) else Color(0xFFCBD5E1)
                                )
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = when (row.trend) {
                                            PriceTrendDirection.UP -> "↑"
                                            PriceTrendDirection.DOWN -> "↓"
                                            PriceTrendDirection.NEUTRAL -> "•"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = marketColors.trendColor(row.trend)
                                    )
                                    Text(
                                        text = row.price,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isLightTheme) Color(0xFF111317) else Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Text(
                text = strings.widgetPreviewTitle,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.88f)
            )
        }
    }
}

@Composable
internal fun LockScreenWidgetPreview(
    prefs: AppPreferences,
    strings: ChandStrings,
    lockHero: MarketAsset?,
    eurPreview: MarketAsset?,
    goldPreview: MarketAsset?
) {
    val isFa = prefs.language == AppLanguage.FA
    val lockStatusWord = when (lockHero?.freshness) {
        DataFreshness.DELAYED -> strings.delayedBadge
        DataFreshness.CACHED -> strings.cachedBadge
        DataFreshness.UNAVAILABLE -> strings.unavailableBadge
        else -> strings.liveBadge
    }
    val lockTimeStr = lockHero?.updatedAtMillis?.takeIf { it > 0L }
        ?.let { NumberFormatters.formatTime(it, prefs.usePersianDigits) }
        ?.takeIf { it.isNotBlank() }
        ?: NumberFormatters.applyDigits("21:45", prefs.usePersianDigits)
    val lockStatusLabel = if (lockHero?.freshness == DataFreshness.UNAVAILABLE) {
        strings.unavailableBadge
    } else {
        "$lockStatusWord • $lockTimeStr"
    }
    val lockHeroPrice = lockHero?.priceToman?.takeIf { it > 0.0 }
        ?.let { NumberFormatters.formatToman(it, prefs.usePersianDigits) }
        ?: NumberFormatters.formatToman(269_970.0, prefs.usePersianDigits)
    val lockHeroDelta = lockHero?.takeIf { it.priceToman > 0.0 }
        ?.let { NumberFormatters.formatPercent(it.change24hPercent, prefs.usePersianDigits) }
        ?: NumberFormatters.formatPercent(1.43, prefs.usePersianDigits)
    val lockPair = listOfNotNull(
        eurPreview?.let {
            it.symbol to (it.priceToman.takeIf { p -> p > 0.0 }?.let { p -> NumberFormatters.formatToman(p, prefs.usePersianDigits) } ?: "—")
        } ?: ("EUR" to NumberFormatters.formatToman(297_320.0, prefs.usePersianDigits)),
        goldPreview?.let {
            it.symbol to (it.priceToman.takeIf { p -> p > 0.0 }?.let { p -> NumberFormatters.formatToman(p, prefs.usePersianDigits) } ?: "—")
        } ?: ("18K" to NumberFormatters.formatToman(7_403_000.0, prefs.usePersianDigits))
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF000000),
                        Color(0xFF0D1117),
                        Color(0xFF020617)
                    )
                )
            )
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = if (isFa) "نرخ‌نما" else "NERKHNAMA",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White
                        ) {
                            Text(
                                text = lockHero?.symbol ?: "USD",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.9f))
                        ) {
                            Text(
                                text = lockStatusLabel,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(10.dp)
                                .background(Color.White)
                        )
                    }
                    Text(
                        text = "✳",
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = lockHeroPrice,
                            fontSize = 22.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "TMN",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White
                    ) {
                        Text(
                            text = lockHeroDelta,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    lockPair.forEach { (sym, valStr) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.85f))
                            ) {
                                Text(
                                    text = sym,
                                    fontSize = 8.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                            Text(
                                text = valStr,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = strings.widgetLockPreviewTitle,
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    }
}
