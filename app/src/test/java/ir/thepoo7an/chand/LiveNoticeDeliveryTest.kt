package ir.thepoo7an.chand

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.RemoteLiveNotice
import ir.thepoo7an.chand.notices.LiveNoticeNotifier
import ir.thepoo7an.chand.notices.LiveNoticeSeenStore
import ir.thepoo7an.chand.ui.strings.LiveNoticeStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Delivering a live notice without opening the app.
 *
 * The rules under test are the ones a user can notice:
 *
 * - **once per notice.** The id in the signed config is the whole identity: the same id is never announced
 *   twice, and a new message (a new id) is announced again — otherwise an operator would have to choose
 *   between repeating a message and never sending another one;
 * - **the text is the config's**, in the user's language, with the other language as a fallback, and a
 *   notice with no text at all posts nothing;
 * - **the platform still decides.** Posting needs the notification permission (the one price alerts already
 *   ask for) and a channel is created for the new notification type, named for the user's language;
 * - **nothing is invented.** The worker has no other payload: no bundled message, no HTML, no remote code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class LiveNoticeDeliveryTest {

    private fun notice(
        id: String = "notice-2026-12-15",
        titleFa: String = "",
        titleEn: String = "",
        bodyFa: String = "",
        bodyEn: String = ""
    ) = RemoteLiveNotice(
        id = id,
        titleFa = titleFa,
        titleEn = titleEn,
        bodyFa = bodyFa,
        bodyEn = bodyEn
    )

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** POST_NOTIFICATIONS is a runtime permission on Android 13+, and this build targets it. */
    private fun grantNotificationPermission() {
        val app = context as android.app.Application
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    /** The real service, so channels can be read back through the API the app itself uses. */
    private fun notificationManager(): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** The shadow, for the list of what was actually posted. */
    private fun shadowNotifications(): ShadowNotificationManager =
        org.robolectric.Shadows.shadowOf(notificationManager())

    // ------------------------------------------------------------------ once per notice id

    @Test
    fun `a notice is announced once and a new id is announced again`() {
        assertTrue("the first sighting of an id is worth a notification", LiveNoticeSeenStore.shouldNotify("n1", ""))
        assertFalse("the same message must not be announced twice", LiveNoticeSeenStore.shouldNotify("n1", "n1"))
        assertTrue("a new message carries a new id", LiveNoticeSeenStore.shouldNotify("n2", "n1"))
        assertFalse("an id-less notice is not a message", LiveNoticeSeenStore.shouldNotify("", ""))
        assertFalse(LiveNoticeSeenStore.shouldNotify("   ", "n1"))
    }

    @Test
    fun `the remembered id survives a new store instance and starts empty`() {
        val store = LiveNoticeSeenStore(context)
        assertEquals("a fresh install has announced nothing", "", store.lastNotifiedNoticeId)

        store.lastNotifiedNoticeId = "notice-2026-12-15"

        assertEquals(
            "a second worker run must see what the first one announced",
            "notice-2026-12-15",
            LiveNoticeSeenStore(context).lastNotifiedNoticeId
        )
    }

    // ------------------------------------------------------------------ the text is the config's

    @Test
    fun `the user's language picks the text and the other language is the fallback`() {
        val both = notice(titleFa = "عنوان", titleEn = "Title", bodyFa = "متن", bodyEn = "Body")

        assertEquals("عنوان" to "متن", LiveNoticeNotifier.textFor(both, AppLanguage.FA))
        assertEquals("Title" to "Body", LiveNoticeNotifier.textFor(both, AppLanguage.EN))

        val faOnly = notice(titleFa = "فقط فارسی", bodyFa = "متن فارسی")
        assertEquals(
            "an English user still sees a message written in Persian rather than nothing",
            "فقط فارسی" to "متن فارسی",
            LiveNoticeNotifier.textFor(faOnly, AppLanguage.EN)
        )
    }

    @Test
    fun `a notice with no text posts nothing at all`() {
        val empty = notice()
        assertEquals("" to "", LiveNoticeNotifier.textFor(empty, AppLanguage.FA))
        assertFalse(LiveNoticeNotifier.post(context, empty, AppLanguage.FA))
        assertNull(
            "an empty notice must not create a silent notification",
            shadowNotifications().allNotifications.firstOrNull()
        )
    }

    // ------------------------------------------------------------------ the platform decides

    @Test
    fun `a posted notice carries the title, the body and a channel in the user's language`() {
        grantNotificationPermission()
        val posted = LiveNoticeNotifier.post(
            context,
            notice(titleFa = "به‌روزرسانی", titleEn = "Update", bodyFa = "نسخهٔ تازه در دسترس است", bodyEn = "A new version"),
            AppLanguage.FA
        )

        assertTrue("a granted permission must let the notice through", posted)
        val posted2 = shadowNotifications().allNotifications
        assertEquals("one message per notice, never a stack", 1, posted2.size)
        val notification = posted2.single()
        assertEquals("به‌روزرسانی", notification.extras.getCharSequence("android.title")?.toString())
        assertEquals("نسخهٔ تازه در دسترس است", notification.extras.getCharSequence("android.text")?.toString())

        val channel = notificationManager().getNotificationChannel(LiveNoticeNotifier.CHANNEL_ID)
        assertEquals(LiveNoticeStrings.FA.channelName, channel?.name?.toString())
    }

    @Test
    fun `every language has a channel name, and they are not the same string`() {
        assertTrue(LiveNoticeStrings.FA.channelName.isNotBlank())
        assertTrue(LiveNoticeStrings.EN.channelName.isNotBlank())
        assertFalse(LiveNoticeStrings.FA.channelName == LiveNoticeStrings.EN.channelName)
        assertEquals(LiveNoticeStrings.FA, LiveNoticeStrings.forLanguage(true))
        assertEquals(LiveNoticeStrings.EN, LiveNoticeStrings.forLanguage(false))
    }
}
