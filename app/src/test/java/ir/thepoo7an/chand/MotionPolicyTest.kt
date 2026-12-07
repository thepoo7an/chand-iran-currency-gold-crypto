package ir.thepoo7an.chand

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.ui.components.MotionPolicy
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Battery rule for the two decorations that used to animate forever: when the platform says "remove
 * animations", nothing may be scheduled at all. `ANIMATOR_DURATION_SCALE` is the same switch the "Remove
 * animations" developer setting and the OEM accessibility toggles write, so honouring it keeps the app
 * consistent with the rest of the system.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MotionPolicyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun restoreAnimations() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test
    fun `animations are on by default`() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        assertTrue(MotionPolicy.systemAnimationsEnabled(context))
    }

    @Test
    fun `a zero animator duration scale disables motion`() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertFalse(MotionPolicy.systemAnimationsEnabled(context))
    }

    @Test
    fun `a reduced but non-zero scale keeps motion on`() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0.5f)
        assertTrue(MotionPolicy.systemAnimationsEnabled(context))
    }
}
