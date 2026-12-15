package ir.thepoo7an.chand.notices

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ir.thepoo7an.chand.MainActivity
import ir.thepoo7an.chand.R
import ir.thepoo7an.chand.alerts.PriceAlertNotifier
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.RemoteLiveNotice
import ir.thepoo7an.chand.ui.strings.LiveNoticeStrings

/**
 * Posts the operator's live notice as a **local** notification, so a message reaches the user without the
 * app being open.
 *
 * Deliberately narrow:
 * - the content is the notice's own text from the **signature-verified** live config — nothing is bundled in
 *   the APK and no executable payload is ever loaded (same rule as the banner);
 * - the language picks `titleFa`/`bodyFa` (or the English pair) from the user's setting, with a fallback to
 *   the other language when only one was written;
 * - posting needs the notification permission the app already asks for price alerts — no new permission;
 * - tapping opens the app; there is no deep link, no web fetch and no tracking.
 */
object LiveNoticeNotifier {

    const val CHANNEL_ID = "chand_live_notices"

    /** One stable id: a newer notice replaces the previous one instead of stacking. */
    const val NOTIFICATION_ID = 4711

    /**
     * What the notification would say, before any platform call. Pure so it can be tested, and it is the
     * single place the "one language missing" fallback is decided.
     */
    fun textFor(notice: RemoteLiveNotice, language: AppLanguage): Pair<String, String> {
        val isFa = language == AppLanguage.FA
        val title = if (isFa) notice.titleFa.ifBlank { notice.titleEn } else notice.titleEn.ifBlank { notice.titleFa }
        val body = if (isFa) notice.bodyFa.ifBlank { notice.bodyEn } else notice.bodyEn.ifBlank { notice.bodyFa }
        return title.trim() to body.trim()
    }

    /** Posts the notice; returns `false` when it could not be shown (no permission, blank text, blocked). */
    fun post(context: Context, notice: RemoteLiveNotice, language: AppLanguage): Boolean {
        val (title, body) = textFor(notice, language)
        if (title.isBlank()) return false
        // The same platform check the price alerts use: permission granted *and* notifications not turned off.
        if (!PriceAlertNotifier.areNotificationsEnabled(context)) return false
        ensureChannel(context, language)

        val openApp = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun ensureChannel(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val strings = LiveNoticeStrings.forLanguage(language == AppLanguage.FA)
        val channel = NotificationChannel(
            CHANNEL_ID,
            strings.channelName,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = strings.channelDescription
        }
        manager.createNotificationChannel(channel)
    }
}
