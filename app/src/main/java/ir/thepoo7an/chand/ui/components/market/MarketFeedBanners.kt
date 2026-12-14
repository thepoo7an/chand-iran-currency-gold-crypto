package ir.thepoo7an.chand.ui.components.market

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.RemoteLiveNotice
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun MarketOutageBanner(
    outageBanner: String?,
    strings: ChandStrings
) {
    val marketColors = LocalMarketColors.current
    AnimatedVisibility(visible = outageBanner != null) {
        val bannerBg = marketColors.lossContainer
        val bannerFg = marketColors.loss
        Surface(
            color = bannerBg,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("market_outage_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = bannerFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = when (outageBanner) {
                        "offline_reference" -> strings.offlineReferenceBanner
                        else -> strings.offlineCachedBanner
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = bannerFg
                )
            }
        }
    }
}

@Composable
internal fun MarketLiveNoticeBanner(
    liveNotice: RemoteLiveNotice?,
    dismissedNoticeId: String,
    isFa: Boolean,
    strings: ChandStrings,
    onDismissLiveNotice: (String) -> Unit
) {
    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val showLiveNotice = liveNotice != null &&
        liveNotice.id.isNotBlank() &&
        liveNotice.id != dismissedNoticeId

    AnimatedVisibility(visible = showLiveNotice) {
        liveNotice?.let { notice ->
            val noticeBg = when (notice.severity) {
                "WARNING" -> marketColors.gold.copy(alpha = 0.14f)
                "SUCCESS" -> marketColors.gainContainer
                else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            }
            val noticeFg = when (notice.severity) {
                "WARNING" -> marketColors.gold
                "SUCCESS" -> marketColors.gain
                else -> MaterialTheme.colorScheme.primary
            }
            val noticeTitle = if (isFa) notice.titleFa.ifBlank { notice.titleEn } else notice.titleEn.ifBlank { notice.titleFa }
            val noticeBody = if (isFa) notice.bodyFa.ifBlank { notice.bodyEn } else notice.bodyEn.ifBlank { notice.bodyFa }
            val actionLabel = if (isFa) notice.actionLabelFa.ifBlank { notice.actionLabelEn } else notice.actionLabelEn.ifBlank { notice.actionLabelFa }

            Surface(
                color = noticeBg,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, noticeFg.copy(alpha = 0.28f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("live_notice_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (notice.severity == "SUCCESS") Icons.Outlined.CheckCircle else Icons.Outlined.Campaign,
                        contentDescription = null,
                        tint = noticeFg,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        if (noticeTitle.isNotBlank()) {
                            Text(
                                text = noticeTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (noticeBody.isNotBlank()) {
                            Text(
                                text = noticeBody,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (notice.actionUrl.isNotBlank() && actionLabel.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(notice.actionUrl))
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text(text = actionLabel, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (notice.dismissible) {
                        IconButton(
                            onClick = { onDismissLiveNotice(notice.id) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dismiss_live_notice_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = strings.laterButton,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmptyMarketState(
    isPinnedEmpty: Boolean,
    strings: ChandStrings
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isPinnedEmpty) Icons.Outlined.PushPin else Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = if (isPinnedEmpty) strings.emptyPinnedTitle else strings.emptySearchTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isPinnedEmpty) strings.emptyPinnedSubtitle else strings.emptySearchSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun SupportDevelopmentCard(
    repoSlug: String,
    strings: ChandStrings,
    onOpenRepo: (String) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val resolvedSlug = repoSlug.trim().ifBlank { "thepoo7an/chand-iran-currency-gold-crypto" }
    val githubUrl = "https://github.com/$resolvedSlug"

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onOpenRepo(githubUrl) }
            .testTag("support_development_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.FavoriteBorder,
                        contentDescription = strings.supportDevCardTitle,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = strings.supportDevCardTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.supportDevCardSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = strings.supportDevOpenRepo,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
