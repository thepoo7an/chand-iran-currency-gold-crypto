package ir.thepoo7an.chand.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import ir.thepoo7an.chand.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-progress marker for a refresh the user started from a widget.
 *
 * It lives in memory only: if the process dies mid-refresh the marker is simply gone and the widget
 * shows its normal state, so a spinner can never get stuck. [isVisible] also caps the spinner at
 * [MAX_VISIBLE_MILLIS] in case the refresh outlives its own bookkeeping.
 */
object WidgetRefreshState {

    const val MAX_VISIBLE_MILLIS: Long = 45_000L

    private val _startedAtMillis = MutableStateFlow(0L)
    val startedAtMillis: StateFlow<Long> = _startedAtMillis.asStateFlow()

    fun markStarted(nowMillis: Long = System.currentTimeMillis()) {
        _startedAtMillis.value = nowMillis
    }

    fun markFinished() {
        _startedAtMillis.value = 0L
    }

    fun isVisible(startedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (startedAtMillis <= 0L) return false
        val elapsed = nowMillis - startedAtMillis
        return elapsed in 0L until MAX_VISIBLE_MILLIS
    }
}

/**
 * Widget row → the asset's detail sheet. The widget starts [MainActivity] with the asset id; the
 * activity hands it to [pendingAssetId] and the app opens the sheet once that asset is loaded.
 */
object WidgetDeepLink {

    const val ACTION_OPEN_ASSET = "ir.thepoo7an.chand.action.WIDGET_OPEN_ASSET"
    const val EXTRA_ASSET_ID = "ir.thepoo7an.chand.extra.WIDGET_ASSET_ID"
    private val VALID_ID = Regex("^[A-Za-z0-9_]{1,32}$")

    private val _pendingAssetId = MutableStateFlow<String?>(null)
    val pendingAssetId: StateFlow<String?> = _pendingAssetId.asStateFlow()

    fun isValidAssetId(id: String?): Boolean = id != null && VALID_ID.matches(id)

    fun intentFor(context: Context, assetId: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_ASSET
            // A distinct data URI per asset keeps each row's PendingIntent distinct.
            data = Uri.parse("nerkhnama://widget/asset/" + Uri.encode(assetId))
            putExtra(EXTRA_ASSET_ID, assetId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

    /** Reads the asset id from a launch intent (MainActivity is exported, so the id is validated). */
    fun assetIdFrom(intent: Intent?): String? {
        if (intent?.action != ACTION_OPEN_ASSET) return null
        return intent.getStringExtra(EXTRA_ASSET_ID)?.takeIf { isValidAssetId(it) }
    }

    fun offer(intent: Intent?) {
        assetIdFrom(intent)?.let { _pendingAssetId.value = it }
    }

    fun consume(assetId: String) {
        _pendingAssetId.compareAndSet(assetId, null)
    }
}
