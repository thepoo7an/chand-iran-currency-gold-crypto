package ir.thepoo7an.chand.notices

import android.content.Context

/**
 * Remembers which live notice the user has already been *notified* about.
 *
 * This is bookkeeping, not a user setting: it lives in its own tiny `SharedPreferences` file so the
 * signed live config can announce a new notice once without touching the DataStore settings model (which
 * is the user's backup surface). Dismissing the banner is a separate fact, stored next to the banner's
 * own state — a notice the user dismissed on the market screen must not be re-announced as an
 * OS notification, and a notice already announced must not be announced again on the next check.
 *
 * Nothing here is sent anywhere, and the only value written is the notice's own `id`.
 */
class LiveNoticeSeenStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** The `id` of the last notice an OS notification was posted for (`""` when none yet). */
    var lastNotifiedNoticeId: String
        get() = prefs.getString(KEY_LAST_NOTIFIED, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_LAST_NOTIFIED, value).apply()
        }

    companion object {
        const val FILE_NAME = "chand_live_notice"

        private const val KEY_LAST_NOTIFIED = "last_notified_notice_id"

        /**
         * A notice is announced at most once: a blank id is not a notice, and the id already announced
         * means the user has seen this one. A *new* id is a new message and may be announced again.
         */
        fun shouldNotify(noticeId: String, lastNotifiedNoticeId: String): Boolean =
            noticeId.isNotBlank() && noticeId != lastNotifiedNoticeId
    }
}
