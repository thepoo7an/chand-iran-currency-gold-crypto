package ir.thepoo7an.chand.ui.components.converter

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun NumericKeypad(
    usePersianDigits: Boolean,
    onKeyPress: (String) -> Unit,
    keyHeight: Dp = 48.dp,
    rowSpacing: Dp = 8.dp,
    backspaceContentDescription: String = "Backspace",
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current

    val rows = listOf(
        listOf("7", "8", "9", "C"),
        listOf("4", "5", "6", "BACKSPACE"),
        listOf("1", "2", "3", "000"),
        listOf(".", "0")
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(rowSpacing)
        ) {
            rows.forEach { rowKeys ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowKeys.forEach { key ->
                        val isAction = key == "C" || key == "BACKSPACE"
                        val weight = if (rowKeys.size == 2 && key == "0") 3f else 1f
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = when (key) {
                                "C" -> marketColors.lossContainer
                                "BACKSPACE" -> MaterialTheme.colorScheme.primaryContainer
                                "000" -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                else -> MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isAction) Color.Transparent else marketColors.hairline
                            ),
                            modifier = Modifier
                                .weight(weight)
                                .heightIn(min = keyHeight.coerceAtLeast(48.dp))
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onKeyPress(key)
                                }
                                .testTag("keypad_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (key == "BACKSPACE") {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                        contentDescription = backspaceContentDescription,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Text(
                                        text = if (key == "C" || key == ".") key
                                        else NumberFormatters.applyDigits(key, usePersianDigits),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        color = if (key == "C") marketColors.loss
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun formatRawInput(raw: String): String {
    if (raw.isEmpty()) return "0"
    val parts = raw.split(".")
    val intPart = parts.getOrNull(0).orEmpty()
    val groupedInt = if (intPart.isEmpty()) {
        if (parts.size > 1) "0" else ""
    } else {
        buildString(intPart.length + intPart.length / 3) {
            val len = intPart.length
            for (i in 0 until len) {
                val ch = intPart[i]
                append(ch)
                val remaining = len - 1 - i
                if (ch.isDigit() && remaining > 0 && remaining % 3 == 0) {
                    append(',')
                }
            }
        }
    }
    return if (parts.size > 1) "$groupedInt.${parts[1]}" else groupedInt
}
