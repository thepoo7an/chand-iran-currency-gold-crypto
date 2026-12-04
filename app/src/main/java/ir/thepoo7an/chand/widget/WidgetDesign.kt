package ir.thepoo7an.chand.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import ir.thepoo7an.chand.R
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.FreshnessAgeTier
import ir.thepoo7an.chand.ui.strings.WidgetStrings
import ir.thepoo7an.chand.ui.theme.PriceTrendDirection
import androidx.glance.unit.ColorProvider as GlanceColor

/** Fixed day/night colours: the readable fallback below Android 12 and on the glass backgrounds. */
internal object WidgetColors {
    val solidDivider = ColorProvider(day = Color(0xFFECE8E0), night = Color(0xFF1D232E))
    val glassDivider = ColorProvider(day = Color(0x240F172A), night = Color(0x26FFFFFF))
    val title = ColorProvider(day = Color(0xFF111317), night = Color(0xFFFFFFFF))
    val sub = ColorProvider(day = Color(0xFF525B69), night = Color(0xFFCBD5E1))

    // Iranian market convention used across the app: up = red, down = green.
    val priceUp = ColorProvider(day = Color(0xFFDC2626), night = Color(0xFFF87171))
    val priceDown = ColorProvider(day = Color(0xFF059669), night = Color(0xFF34D399))
    val priceUpBg = ColorProvider(day = Color(0x1FDC2626), night = Color(0x33F87171))
    val priceDownBg = ColorProvider(day = Color(0x1F059669), night = Color(0x3334D399))
    val priceNeutral = sub

    // System status colours stay the standard green / amber / red.
    val statusLive = ColorProvider(day = Color(0xFF059669), night = Color(0xFF34D399))
    val warn = ColorProvider(day = Color(0xFFB45309), night = Color(0xFFFBBF24))
    val solidBadgeBg = ColorProvider(day = Color(0xFFF3F1EC), night = Color(0xFF161D28))
    val glassBadgeBg = ColorProvider(day = Color(0x260F172A), night = Color(0x29FFFFFF))

    /** ARGB of the sparkline stroke, which is drawn into a bitmap and so needs a concrete colour. */
    fun sparklineArgb(trend: WidgetTrend, night: Boolean): Int = when (trend) {
        WidgetTrend.UP -> if (night) 0xFFF87171.toInt() else 0xFFDC2626.toInt()
        WidgetTrend.DOWN -> if (night) 0xFF34D399.toInt() else 0xFF059669.toInt()
        WidgetTrend.NONE -> if (night) 0xFFCBD5E1.toInt() else 0xFF525B69.toInt()
    }

    fun freshnessColor(freshness: DataFreshness): GlanceColor = when (freshness) {
        DataFreshness.LIVE -> statusLive
        DataFreshness.DELAYED, DataFreshness.CACHED -> warn
        DataFreshness.UNAVAILABLE -> sub
    }

    fun freshnessStatusColor(freshness: DataFreshness, ageTier: FreshnessAgeTier): GlanceColor = when {
        freshness == DataFreshness.UNAVAILABLE || ageTier == FreshnessAgeTier.UNAVAILABLE -> priceUp
        ageTier == FreshnessAgeTier.CRITICAL_RED -> priceUp
        ageTier == FreshnessAgeTier.STALE_AMBER -> warn
        else -> freshnessColor(freshness)
    }

    fun trendColor(direction: PriceTrendDirection): GlanceColor = when (direction) {
        PriceTrendDirection.UP -> priceUp
        PriceTrendDirection.DOWN -> priceDown
        PriceTrendDirection.NEUTRAL -> priceNeutral
    }

    fun trendColor(trend: WidgetTrend): GlanceColor = when (trend) {
        WidgetTrend.UP -> priceUp
        WidgetTrend.DOWN -> priceDown
        WidgetTrend.NONE -> priceNeutral
    }

    fun levelColor(level: WidgetFreshnessLevel): GlanceColor = when (level) {
        WidgetFreshnessLevel.LIVE -> statusLive
        WidgetFreshnessLevel.DELAYED, WidgetFreshnessLevel.STALE -> warn
        WidgetFreshnessLevel.OFFLINE -> priceUp
    }
}

/**
 * The colours one widget draws with. On Android 12+ with the solid (non-glass) background the widget
 * follows the wallpaper's Material You palette; otherwise it keeps the fixed, contrast-checked colours
 * that sit on the glass and solid drawables.
 */
internal class WidgetPalette(
    /** Non-null when the background is the Material You surface rather than a drawable. */
    val surface: GlanceColor?,
    val title: GlanceColor,
    val sub: GlanceColor,
    val accent: GlanceColor,
    val divider: GlanceColor,
    val badgeBg: GlanceColor
)

internal fun usesDynamicColors(prefs: AppPreferences): Boolean =
    !prefs.widgetTranslucent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
internal fun widgetPalette(prefs: AppPreferences): WidgetPalette {
    if (usesDynamicColors(prefs)) {
        val colors = GlanceTheme.colors
        return WidgetPalette(
            surface = colors.widgetBackground,
            title = colors.onSurface,
            sub = colors.onSurfaceVariant,
            accent = colors.primary,
            divider = colors.outline,
            badgeBg = colors.secondaryContainer
        )
    }
    return WidgetPalette(
        surface = null,
        title = WidgetColors.title,
        sub = WidgetColors.sub,
        accent = WidgetColors.title,
        divider = if (prefs.widgetTranslucent) WidgetColors.glassDivider else WidgetColors.solidDivider,
        badgeBg = if (prefs.widgetTranslucent) WidgetColors.glassBadgeBg else WidgetColors.solidBadgeBg
    )
}

@DrawableRes
internal fun widgetBackgroundDrawableRes(prefs: AppPreferences): Int {
    if (!prefs.widgetTranslucent) return R.drawable.widget_bg_solid
    return when {
        prefs.widgetOpacityPercent <= 58 -> R.drawable.widget_bg_glass_50
        prefs.widgetOpacityPercent >= 78 -> R.drawable.widget_bg_glass_85
        else -> R.drawable.widget_bg_glass_70
    }
}

/** Root modifier of every redesigned widget: the surface, its corners and the app-widget background id. */
internal fun widgetRootModifier(prefs: AppPreferences, palette: WidgetPalette): GlanceModifier {
    val base = GlanceModifier.fillMaxSize().appWidgetBackground()
    val surface = palette.surface
    return if (surface != null) {
        base.background(surface).cornerRadius(20.dp)
    } else {
        base.background(ImageProvider(widgetBackgroundDrawableRes(prefs)))
    }
}

internal fun isNightMode(context: Context): Boolean =
    (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

/** `▲ +1.2%` on a tinted chip; a muted `⚠` for a stale price; `—` when there is no price at all. */
@Composable
internal fun ChangeChip(row: WidgetRowModel, palette: WidgetPalette, fontSize: TextUnit) {
    val change = row.changeText
    when {
        row.isUnavailable -> Text(
            text = "—",
            style = TextStyle(color = palette.sub, fontSize = fontSize, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        change != null -> Box(
            modifier = GlanceModifier
                .background(if (row.trend == WidgetTrend.UP) WidgetColors.priceUpBg else WidgetColors.priceDownBg)
                .cornerRadius(6.dp)
                .padding(horizontal = 5.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = change,
                style = TextStyle(
                    color = WidgetColors.trendColor(row.trend),
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
        }
        row.isStale -> Text(
            text = WidgetFreshnessModel.GLYPH_STALE,
            style = TextStyle(color = WidgetColors.warn, fontSize = fontSize, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        else -> Unit
    }
}

/** `● ۲ دقیقه پیش` / `⚠ قدیمی · ۳ ساعت پیش` / `⊘ منبع در دسترس نیست`. */
@Composable
internal fun FreshnessLine(model: WidgetFreshnessModel, palette: WidgetPalette, fontSize: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = model.glyph,
            style = TextStyle(color = WidgetColors.levelColor(model.level), fontSize = fontSize),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.width(3.dp))
        Text(
            text = model.text,
            style = TextStyle(
                color = if (model.level == WidgetFreshnessLevel.LIVE) palette.sub else WidgetColors.levelColor(model.level),
                fontSize = fontSize,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

/** Refresh button; while a refresh the user started is running it turns into a small spinner. */
@Composable
internal fun RefreshButton(
    refreshing: Boolean,
    palette: WidgetPalette,
    strings: WidgetStrings,
    touchSize: Dp = 28.dp
) {
    Box(
        modifier = GlanceModifier
            .size(touchSize)
            .clickable(actionRunCallback<RefreshAllWidgetsAction>())
            .semantics { contentDescription = if (refreshing) strings.refreshing else strings.refreshAction },
        contentAlignment = Alignment.Center
    ) {
        if (refreshing) {
            CircularProgressIndicator(
                modifier = GlanceModifier.size(touchSize * 0.5f),
                color = palette.accent
            )
        } else {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_refresh),
                contentDescription = strings.refreshAction,
                modifier = GlanceModifier.size(touchSize * 0.6f),
                colorFilter = ColorFilter.tint(palette.sub)
            )
        }
    }
}

@Composable
internal fun AssetBadge(text: String, palette: WidgetPalette, size: Dp, glyphSize: TextUnit) {
    Box(
        modifier = GlanceModifier
            .size(size)
            .background(palette.badgeBg)
            .cornerRadius(size / 2),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, style = TextStyle(fontSize = glyphSize), maxLines = 1)
    }
}

/** Tiny trend line from the stored sparkline; draws nothing for a stale row or a short series. */
@Composable
internal fun Sparkline(row: WidgetRowModel, width: Dp, height: Dp) {
    if (row.isStale || row.sparkline.isEmpty()) return
    val context = LocalContext.current
    // Capped at 2x: the line is 1.5–3px wide, so a denser bitmap only costs RemoteViews payload.
    val density = context.resources.displayMetrics.density.coerceAtMost(2f)
    val bitmap = WidgetSparkline.render(
        values = row.sparkline,
        widthPx = (width.value * density).toInt(),
        heightPx = (height.value * density).toInt(),
        color = WidgetColors.sparklineArgb(row.trend, isNightMode(context))
    ) ?: return
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = null,
        modifier = GlanceModifier.width(width).height(height),
        contentScale = ContentScale.FillBounds
    )
}
