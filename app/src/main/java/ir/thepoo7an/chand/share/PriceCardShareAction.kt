package ir.thepoo7an.chand.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import ir.thepoo7an.chand.BuildConfig
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.strings.ShareCardStrings
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Returns a callback that renders the given assets into a price card and opens the system share
 * sheet. Rendering and the PNG write run off the main thread; nothing touches the network.
 */
@Composable
fun rememberPriceCardShareAction(prefs: AppPreferences): (List<MarketAsset>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentPrefs = rememberUpdatedState(prefs)
    val busy = remember { AtomicBoolean(false) }
    return remember(context, scope) {
        { assets: List<MarketAsset> ->
            if (busy.compareAndSet(false, true)) {
                val p = currentPrefs.value
                val strings = ShareCardStrings.forLanguage(p.language == AppLanguage.FA)
                scope.launch {
                    try {
                        val prepared = withContext(Dispatchers.Default) { prepare(context, assets, p) }
                        if (prepared == null) {
                            toast(context, strings.nothingToShare)
                        } else {
                            context.startActivity(prepared)
                        }
                    } catch (e: ActivityNotFoundException) {
                        toast(context, strings.shareFailed)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        AppLog.w("Price card share failed: ${e.javaClass.simpleName}")
                        toast(context, strings.shareFailed)
                    } finally {
                        busy.set(false)
                    }
                }
            }
        }
    }
}

private fun prepare(context: Context, assets: List<MarketAsset>, prefs: AppPreferences): android.content.Intent? {
    val now = System.currentTimeMillis()
    val content = ShareCardBuilder.build(
        assets = assets,
        language = prefs.language,
        usePersianDigits = prefs.usePersianDigits,
        nowMillis = now,
        palette = ShareCardPalette.forTheme(prefs.themeMode),
        githubRepository = BuildConfig.GITHUB_REPOSITORY,
        // Store builds must not point users to another download channel.
        showRepositoryHint = DistributionChannel.selfUpdateEnabled
    )
    if (content.rows.isEmpty()) return null
    val bitmap = ShareCardRenderer.render(context, content)
    val file = try {
        PriceCardSharer.writePng(context, bitmap)
    } finally {
        bitmap.recycle()
    }
    val uri = PriceCardSharer.contentUri(context, file)
    val strings = ShareCardStrings.forLanguage(content.isRtl)
    val caption = "${content.appName} · ${content.dateText} · ${content.timeText}"
    return PriceCardSharer.chooserIntent(uri, strings.chooserTitle, caption).apply {
        if (context !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

private fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
