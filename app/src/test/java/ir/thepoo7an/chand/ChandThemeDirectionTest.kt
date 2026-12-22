package ir.thepoo7an.chand

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.ui.theme.ChandTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies [ChandTheme] layout direction under the hermetic test application without booting
 * [ChandApplication] or [MainActivity].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChandThemeDirectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `ChandTheme applies RTL layout direction for FA and LTR for EN`() {
        var faDirection: LayoutDirection? = null
        var enDirection: LayoutDirection? = null
        composeRule.setContent {
            ChandTheme(language = AppLanguage.FA) {
                faDirection = LocalLayoutDirection.current
            }
            ChandTheme(language = AppLanguage.EN) {
                enDirection = LocalLayoutDirection.current
            }
        }
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Rtl, faDirection)
        assertEquals(LayoutDirection.Ltr, enDirection)
    }
}
