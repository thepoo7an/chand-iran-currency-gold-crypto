package ir.thepoo7an.chand.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun SettingsAppearanceSection(
    prefs: AppPreferences,
    strings: ChandStrings,
    onSetIsGridView: (Boolean) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetPersianDigits: (Boolean) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val groupStrings = SettingsGroupStrings.forLanguage(prefs.language == AppLanguage.FA)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSectionHeader(
            icon = Icons.Outlined.Palette,
            title = groupStrings.appearanceGroupTitle
        )
        SettingsCardGroup {
            // Layout Style Section (2-Column Grid vs List)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.layoutSection,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectableOptionTile(
                        label = strings.layoutGrid,
                        selected = prefs.isGridView,
                        hairline = marketColors.hairline,
                        onClick = { onSetIsGridView(true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("layout_grid")
                    )
                    SelectableOptionTile(
                        label = strings.layoutList,
                        selected = !prefs.isGridView,
                        hairline = marketColors.hairline,
                        onClick = { onSetIsGridView(false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("layout_list")
                    )
                }
            }

            SettingsDivider()

            // Theme Mode Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.themeSection,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options = listOf(
                        Triple(ThemeMode.LIGHT, strings.themeLight, "theme_light"),
                        Triple(ThemeMode.DARK, strings.themeDark, "theme_dark"),
                        Triple(ThemeMode.AMOLED, strings.themeAmoled, "theme_amoled")
                    )
                    options.forEach { (mode, label, tag) ->
                        SelectableOptionTile(
                            label = label,
                            selected = prefs.themeMode == mode,
                            hairline = marketColors.hairline,
                            onClick = { onSetThemeMode(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag(tag)
                        )
                    }
                }
            }

            SettingsDivider()

            // Language Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.languageSection,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectableOptionTile(
                        label = strings.langPersian,
                        selected = prefs.language == AppLanguage.FA,
                        hairline = marketColors.hairline,
                        onClick = { onSetLanguage(AppLanguage.FA) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lang_fa")
                    )
                    SelectableOptionTile(
                        label = strings.langEnglish,
                        selected = prefs.language == AppLanguage.EN,
                        hairline = marketColors.hairline,
                        onClick = { onSetLanguage(AppLanguage.EN) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lang_en")
                    )
                }
            }

            SettingsDivider()

            // Persian Digits Toggle (full-row clickable)
            SettingsSwitchRow(
                title = strings.persianDigitsLabel,
                checked = prefs.usePersianDigits,
                onCheckedChange = onSetPersianDigits,
                switchTestTag = "persian_digits_switch"
            )
        }
    }
}

@Composable
internal fun SelectableOptionTile(
    label: String,
    selected: Boolean,
    hairline: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else hairline
        ),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
