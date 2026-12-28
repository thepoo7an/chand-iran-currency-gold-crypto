package ir.thepoo7an.chand.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.AppLegalLinks
import ir.thepoo7an.chand.BuildConfig
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PrivacyStrings
import ir.thepoo7an.chand.ui.strings.SettingsNavStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

/**
 * Who made the app, which build this is, and where everything public lives.
 *
 * The privacy row is kept first on purpose: it is the app's own promise and the row UI tests look
 * for. Every other link is built by [AppLegalLinks] from the repository slug, so a fork that changed
 * the slug gets links to its own pages, and a malformed slug falls back to the canonical repository.
 */
@Composable
internal fun SettingsAboutSection(
    strings: SettingsNavStrings,
    privacy: PrivacyStrings,
    isFa: Boolean,
    usePersianDigits: Boolean,
    repoSlug: String,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val digits: (String) -> String = { NumberFormatters.applyDigits(it, usePersianDigits) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Hero: identity and build facts in one card.
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, marketColors.hairline),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).testTag("settings_about_hero")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFa) "ن" else "N",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Text(
                    text = strings.appName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.tagline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FactChip("${strings.versionLabel} ${digits(BuildConfig.VERSION_NAME)}")
                    FactChip("${strings.buildLabel} ${digits(BuildConfig.VERSION_CODE.toString())}")
                }
                val channel = if (DistributionChannel.name == "store") strings.channelStore else strings.channelGithub
                Text(
                    text = "${strings.channelLabel}: $channel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SubsectionTitle(privacy.sectionTitle)
        AboutLinkRow(
            icon = Icons.Outlined.Lock,
            title = privacy.policyTitle,
            subtitle = privacy.policySubtitle,
            contentDescription = privacy.policyOpen,
            testTag = "settings_privacy_policy",
            onClick = onOpenPrivacyPolicy
        )
        SubsectionTitle(strings.linksTitle)
        val repoUrl = AppLegalLinks.repositoryUrl(repoSlug)
        AboutLinkRow(
            icon = Icons.Outlined.Code,
            title = strings.repoTitle,
            subtitle = strings.repoSubtitle,
            contentDescription = "${strings.repoTitle}. ${strings.openAction}",
            testTag = "settings_about_repo",
            onClick = { onOpenUrl(repoUrl) }
        )
        AboutLinkRow(
            icon = Icons.Outlined.NewReleases,
            title = strings.releasesTitle,
            subtitle = strings.releasesSubtitle,
            contentDescription = "${strings.releasesTitle}. ${strings.openAction}",
            testTag = "settings_about_releases",
            onClick = { onOpenUrl(AppLegalLinks.releasesUrl(repoSlug)) }
        )
        AboutLinkRow(
            icon = Icons.Outlined.BugReport,
            title = strings.issuesTitle,
            subtitle = strings.issuesSubtitle,
            contentDescription = "${strings.issuesTitle}. ${strings.openAction}",
            testTag = "settings_about_issues",
            onClick = { onOpenUrl(AppLegalLinks.issuesUrl(repoSlug)) }
        )
        AboutLinkRow(
            icon = Icons.Outlined.Security,
            title = strings.securityTitle,
            subtitle = strings.securitySubtitle,
            contentDescription = "${strings.securityTitle}. ${strings.openAction}",
            testTag = "settings_about_security",
            onClick = { onOpenUrl(AppLegalLinks.rootFileUrl(repoSlug, "SECURITY.md")) }
        )
        AboutLinkRow(
            icon = Icons.Outlined.VolunteerActivism,
            title = strings.contributingTitle,
            subtitle = strings.contributingSubtitle,
            contentDescription = "${strings.contributingTitle}. ${strings.openAction}",
            testTag = "settings_about_contributing",
            onClick = { onOpenUrl(AppLegalLinks.rootFileUrl(repoSlug, "CONTRIBUTING.md")) }
        )
        AboutLinkRow(
            icon = Icons.Outlined.Gavel,
            title = strings.licenseTitle,
            subtitle = strings.licenseSubtitle,
            contentDescription = "${strings.licenseTitle}. ${strings.openAction}",
            testTag = "settings_about_license",
            onClick = { onOpenUrl(AppLegalLinks.rootFileUrl(repoSlug, "LICENSE")) }
        )

        Text(
            text = strings.madeBy,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        )
    }
}

@Composable
private fun SubsectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun FactChip(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun AboutLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
