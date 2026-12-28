package ir.thepoo7an.chand.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * Lays out a formatted number left-to-right - except when the number is Persian.
 *
 * Why: a Latin number (`292,890`, `25.64M`) is a single left-to-right run and must not inherit the
 * screen's RTL direction, or its punctuation lands on the wrong side. A *Persian* number now carries a
 * Persian scale word (`۲۵٬۶۴ میلیون`) and a Persian percent sign (`-۰٫۶٪`), which are right-to-left text:
 * forcing LTR around them puts the word before the digits (`میلیون ۲۵٬۶۴`) and turns a delta chip into
 * `٪هزار ۱٬۶۳ • ۰٫۶-`. So the direction is forced only for the Latin form, and the Persian form keeps the
 * ambient direction of the line it belongs to.
 */
@Composable
fun NumberDirection(usePersianDigits: Boolean, content: @Composable () -> Unit) {
    if (usePersianDigits) {
        content()
    } else {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
    }
}
