package ir.thepoo7an.chand.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.AssetBadge
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.WidgetConfigStrings
import ir.thepoo7an.chand.ui.theme.ChandTheme
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import kotlinx.coroutines.launch

data class WidgetAssetOption(
    val id: String,
    val category: AssetCategory,
    val badgeText: String,
    val symbol: String,
    val nameFa: String,
    val nameEn: String,
    val accentHex: Long
)

internal data class WidgetConfigureProfile(
    val maxSelection: Int,
    val cryptoOnly: Boolean,
    val titleFa: String,
    val titleEn: String
)

class WidgetConfigureActivity : ComponentActivity() {

    /**
     * The provider class of the placed widget that owns [appWidgetId], or null when this app owns no such
     * widget. Used instead of trusting an Intent extra: the caller of an exported activity is unknown, but
     * [AppWidgetManager.getAppWidgetInfo] is the platform's own answer.
     */
    private fun ownedWidgetProviderClass(appWidgetId: Int): String? {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val providerClass = runCatching {
            AppWidgetManager.getInstance(applicationContext)
                .getAppWidgetInfo(appWidgetId)
                ?.provider
                ?.className
        }.getOrNull() ?: return null
        return providerClass.takeIf { name -> WidgetBindings.all.any { it.receiverClass.name == name } }
    }

    companion object {

        internal fun resolveProfile(receiverClassName: String?): WidgetConfigureProfile = when (receiverClassName) {
            ChandSingleWidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 1,
                cryptoOnly = false,
                titleFa = "تنظیم ویجت تک‌نرخ",
                titleEn = "Hero Rate Widget"
            )
            ChandCompact2x1WidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 3,
                cryptoOnly = false,
                titleFa = "تنظیم نوار ۲×۱",
                titleEn = "2×1 Ticker Widget"
            )
            ChandCryptoWidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 4,
                cryptoOnly = true,
                titleFa = "تنظیم ویجت رمزارز",
                titleEn = "Crypto Widget"
            )
            ChandLockScreenWidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 3,
                cryptoOnly = false,
                titleFa = "تنظیم ویجت لاک‌اسکرین",
                titleEn = "Lock Screen Widget"
            )
            ChandSamsungWideRowWidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 3,
                cryptoOnly = false,
                titleFa = "تنظیم نوار تمام‌عرض",
                titleEn = "Full-Width Row"
            )
            ChandSamsungPanelWidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 6,
                cryptoOnly = false,
                titleFa = "تنظیم پنل تمام‌عرض",
                titleEn = "Full-Width Panel"
            )
            ChandWidgetReceiver::class.java.name -> WidgetConfigureProfile(
                maxSelection = 8,
                cryptoOnly = false,
                titleFa = "تنظیم ویجت فهرست",
                titleEn = "Watchlist Widget"
            )
            // Not a widget this app ships: the caller passed something we do not recognise, so the
            // narrowest useful profile is used and nothing else about it is trusted.
            else -> WidgetConfigureProfile(
                maxSelection = 1,
                cryptoOnly = false,
                titleFa = "تنظیم ویجت",
                titleEn = "Widget"
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)

        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val appContext = applicationContext
        val prefsRepo = PreferencesRepository(appContext)
        // This activity has to be exported for the launcher to start it, so the only trustworthy answer
        // to "which widget is this?" comes from the platform: a bound widget always has an info record,
        // so a missing one (or one belonging to another app) means the id was invented and nothing is
        // written, updated or remembered for it.
        val receiverClassName = ownedWidgetProviderClass(appWidgetId)
        if (receiverClassName == null) {
            finish()
            return
        }
        val profile = resolveProfile(receiverClassName)

        setContent {
            var prefs by remember { mutableStateOf(AppPreferences()) }
            var cachedAssets by remember { mutableStateOf<List<MarketAsset>>(emptyList()) }
            var loaded by remember { mutableStateOf(false) }

            LaunchedEffect(appWidgetId) {
                prefs = runCatching { prefsRepo.getPreferences() }.getOrDefault(AppPreferences())
                cachedAssets = runCatching { prefsRepo.loadCachedSnapshot()?.assets.orEmpty() }.getOrDefault(emptyList())
                loaded = true
            }

            ChandTheme(
                themeMode = prefs.themeMode,
                language = prefs.language
            ) {
                if (loaded) {
                    val options = remember(cachedAssets, profile.cryptoOnly) {
                        buildOptions(cachedAssets, profile.cryptoOnly)
                    }
                    val initialSelected = remember(prefs, appWidgetId, options) {
                        val existing = prefs.widgetInstanceAssets[appWidgetId].orEmpty()
                            .filter { id -> options.any { it.id == id } }
                        if (existing.isNotEmpty()) {
                            existing.take(profile.maxSelection)
                        } else {
                            when (receiverClassName) {
                                ChandSingleWidgetReceiver::class.java.name -> listOf(prefs.widgetHeroAssetId)
                                ChandCryptoWidgetReceiver::class.java.name -> WidgetAssetSelection.CRYPTO_DEFAULTS
                                ChandCompact2x1WidgetReceiver::class.java.name ->
                                    (listOf(prefs.widgetHeroAssetId) + WidgetAssetSelection.TICKER_DEFAULTS).distinct().take(3)
                                ChandLockScreenWidgetReceiver::class.java.name ->
                                    listOf("USD", "EUR", "GOLD_18K")
                                else -> WidgetAssetSelection.GLANCE_DEFAULTS
                            }.filter { id -> options.any { it.id == id } }.take(profile.maxSelection)
                        }
                    }

                    val scope = rememberCoroutineScope()
                    WidgetConfigureContent(
                        appWidgetId = appWidgetId,
                        profile = profile,
                        options = options,
                        initialSelectedIds = initialSelected,
                        prefs = prefs,
                        onSave = { pickedIds ->
                            scope.launch {
                                prefsRepo.setWidgetInstanceAssets(appWidgetId, pickedIds)
                                WidgetSyncCoordinator.updateWidgetById(appContext, appWidgetId)
                                setResult(
                                    RESULT_OK,
                                    Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                )
                                finish()
                            }
                        },
                        onUseDefaults = {
                            scope.launch {
                                prefsRepo.clearWidgetInstanceAssets(appWidgetId)
                                WidgetSyncCoordinator.updateWidgetById(appContext, appWidgetId)
                                setResult(
                                    RESULT_OK,
                                    Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                )
                                finish()
                            }
                        },
                        onCancel = { finish() }
                    )
                }
            }
        }
    }
}

@Composable
internal fun WidgetConfigureContent(
    appWidgetId: Int,
    profile: WidgetConfigureProfile,
    options: List<WidgetAssetOption>,
    initialSelectedIds: List<String>,
    prefs: AppPreferences,
    onSave: (List<String>) -> Unit,
    onUseDefaults: () -> Unit,
    onCancel: () -> Unit
) {
    val isFa = prefs.language == AppLanguage.FA
    val strings = WidgetConfigStrings.forLanguage(isFa)
    val marketColors = LocalMarketColors.current
    val selected = remember(initialSelectedIds) {
        mutableStateListOf<String>().apply { addAll(initialSelectedIds) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isFa) profile.titleFa else profile.titleEn,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("widget_config_title")
                        )
                        val hintText = if (profile.maxSelection == 1) {
                            strings.singleHint
                        } else {
                            strings.multiHint.replace(
                                "{max}",
                                NumberFormatters.applyDigits(profile.maxSelection.toString(), prefs.usePersianDigits)
                            )
                        }
                        Text(
                            text = hintText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("widget_config_close")
                    ) {
                        Icon(imageVector = Icons.Outlined.Close, contentDescription = null)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(options, key = { it.id }) { option ->
                        val orderIdx = selected.indexOf(option.id)
                        val isPicked = orderIdx >= 0
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isPicked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isPicked) MaterialTheme.colorScheme.primary else marketColors.hairline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    if (profile.maxSelection == 1) {
                                        selected.clear()
                                        selected.add(option.id)
                                    } else if (isPicked) {
                                        if (selected.size > 1) selected.remove(option.id)
                                    } else if (selected.size < profile.maxSelection) {
                                        selected.add(option.id)
                                    }
                                }
                                .testTag("widget_config_asset_${option.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AssetBadge(
                                    assetId = option.id,
                                    category = option.category,
                                    fallbackText = option.badgeText,
                                    accentHex = option.accentHex,
                                    size = 36.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isFa) option.nameFa else option.nameEn,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = option.symbol,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isPicked) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (profile.maxSelection == 1) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = NumberFormatters.applyDigits(
                                                        (orderIdx + 1).toString(),
                                                        prefs.usePersianDigits
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onUseDefaults,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("widget_config_reset_button")
                    ) {
                        Text(
                            text = strings.useGlobalDefaultsButton,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { if (selected.isNotEmpty()) onSave(selected.toList()) },
                        enabled = selected.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("widget_config_save_button")
                    ) {
                        Text(
                            text = strings.saveButton,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun buildOptions(cachedAssets: List<MarketAsset>, cryptoOnly: Boolean): List<WidgetAssetOption> {
    val fromCache = cachedAssets
        .filter { !it.isUsdPerBarrel && (!cryptoOnly || it.category == AssetCategory.CRYPTO) }
        .map {
            WidgetAssetOption(
                id = it.id,
                category = it.category,
                badgeText = it.badgeText,
                symbol = it.symbol,
                nameFa = it.nameFa,
                nameEn = it.nameEn,
                accentHex = it.accentHex
            )
        }
    if (fromCache.isNotEmpty()) return fromCache
    val fallback = listOf(
        WidgetAssetOption("USD", AssetCategory.FIAT, "🇺🇸", "USD", "دلار آمریکا", "US Dollar", 0xFF16A34A),
        WidgetAssetOption("EUR", AssetCategory.FIAT, "🇪🇺", "EUR", "یورو", "Euro", 0xFF2563EB),
        WidgetAssetOption("GBP", AssetCategory.FIAT, "🇬🇧", "GBP", "پوند انگلیس", "British Pound", 0xFFDC2626),
        WidgetAssetOption("AED", AssetCategory.FIAT, "🇦🇪", "AED", "درهم امارات", "UAE Dirham", 0xFF0EA5E9),
        WidgetAssetOption("GOLD_18K", AssetCategory.GOLD, "✨", "18K", "طلای ۱۸ عیار", "18K Gold", 0xFFF59E0B),
        WidgetAssetOption("GOLD_MESGHAL", AssetCategory.GOLD, "⚖️", "MSQ", "مثقال طلا", "Gold Mesghal", 0xFFD97706),
        WidgetAssetOption("COIN_EMAMI", AssetCategory.GOLD, "🪙", "EMAMI", "سکه امامی", "Emami Coin", 0xFFEAB308),
        WidgetAssetOption("COIN_HALF", AssetCategory.GOLD, "🪙", "HALF", "نیم سکه", "Half Coin", 0xFFEAB308),
        WidgetAssetOption("USDT", AssetCategory.CRYPTO, "₮", "USDT", "تتر", "Tether", 0xFF10B981),
        WidgetAssetOption("BTC", AssetCategory.CRYPTO, "₿", "BTC", "بیت‌کوین", "Bitcoin", 0xFFF97316),
        WidgetAssetOption("ETH", AssetCategory.CRYPTO, "Ξ", "ETH", "اتریوم", "Ethereum", 0xFF6366F1),
        WidgetAssetOption("SOL", AssetCategory.CRYPTO, "◎", "SOL", "سولانا", "Solana", 0xFF8B5CF6),
        WidgetAssetOption("TON", AssetCategory.CRYPTO, "💎", "TON", "تون‌کوین", "Toncoin", 0xFF0284C7)
    )
    return if (cryptoOnly) fallback.filter { it.category == AssetCategory.CRYPTO } else fallback
}
