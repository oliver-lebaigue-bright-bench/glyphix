package com.glyphix.app.ui.SecondaryScreens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.glyphix.app.BuildConfig
import com.glyphix.app.R
import com.glyphix.app.ui.*
import com.glyphix.app.logic.update.ContributorRefreshPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.Date
import java.text.DateFormat

@Composable
internal fun AboutScreen(
    viewModel: MainViewModel,
    onDismiss: (() -> Unit)? = null
) {
    val scrollState = rememberScrollState()
    val uriHandler = LocalUriHandler.current
    val appUpdateStatus by viewModel.appUpdateStatus.collectAsStateWithLifecycle()

    var depressedClickCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        if (appUpdateStatus is MainViewModel.AppUpdateStatus.Idle) {
            viewModel.checkAppUpdate()
        }
    }

    val context = LocalContext.current.applicationContext
    var contributorSnapshot by remember { mutableStateOf<GitHubContributorStats.Snapshot?>(null) }
    LaunchedEffect(context) {
        while (true) {
            contributorSnapshot = withContext(Dispatchers.IO) { GitHubContributorStats.refresh(context) }
            delay(ContributorRefreshPolicy.INTERVAL_MS)
        }
    }

    // Curated attribution stays visible even if live GitHub counts are unavailable.
    val glyphixCredits = listOf(
        CreditEntry("Aleks-Levet", "Core Contributor", "Aleks-Levet"),
        CreditEntry("Oliver Lebaigue", stringResource(R.string.credit_oliver_role), "oliver-lebaigue-bright-bench"),
        CreditEntry("rKyzen", stringResource(R.string.credit_rkyzen_role), "rKyzen"),
        CreditEntry("Nicouschulas", "Glyphix Contributor", "Nicouschulas"),
        CreditEntry("m_uvex", stringResource(R.string.credit_muvex_role), "m-uvex"),
        CreditEntry("Colm Lenehan", "Glyphix Contributor", "colmlenehan-gh"),
        CreditEntry("Oliver Lebaigue (Alt)", "Glyphix Contributor", "oliver-lebaigue-2-bright-bench"),
        CreditEntry("cookiedcdev", "Glyphix Contributor", "cookiedcdev"),
        CreditEntry("bugycugy", "Glyphix Contributor", "bugycugy"),
        CreditEntry("Interlastic", "Glyphix Contributor", "Interlastic"),
        CreditEntry("Earendel-lab", "Glyphix Contributor", "Earendel-lab"),
        CreditEntry("hrenpoymikto", stringResource(R.string.credit_hrenpoymikto_role), "hrenpoymikto"),
        CreditEntry("AbdullahMRiad", "Glyphix Contributor", "AbdullahMRiad"),
        CreditEntry("SebiAi", "Glyphix Contributor", "SebiAi"),
        CreditEntry("MystiKitsu", "Glyphix Contributor", "MystiKitsu"),
        CreditEntry("P.1749", stringResource(R.string.credit_p1749_role), "p-1749"),
        CreditEntry("nyxalune", "Glyphix Contributor", "nyxalune"),
        CreditEntry("GabiBrawl", stringResource(R.string.credit_gabibrawl_role), "gabibrawl"),
        CreditEntry("Logan Hills", stringResource(R.string.credit_social_media_role), null),
    )

    val counts = contributorSnapshot?.counts.orEmpty()
    val known = glyphixCredits.mapNotNull { it.githubUsername?.lowercase(Locale.ROOT) }.toSet()
    val additional = counts.keys.filterNot { it in known }.map { CreditEntry(it, "Glyphix Contributor", it) }
    val glyphixContributors = (glyphixCredits + additional).sortedByDescending { counts[it.githubUsername?.lowercase(Locale.ROOT)] ?: -1 }.map { credit ->
        val count = counts[credit.githubUsername?.lowercase(Locale.ROOT)]
        if (count != null) credit.copy(role = credit.role + " · $count ${if (count == 1) "commit" else "commits"}") else credit
    }

    // All contributors from shubh72010/Greeny-Goblins (JusPlayer / ArchiveTune) since 2024-12-21
    val jusPlayerContributors = listOf(
        CreditEntry("rukamori", "ArchiveTune / JusPlayer Core · 3,190 commits", "rukamori"),
        CreditEntry("mikooochi", "JusPlayer Contributor · 235 commits", "mikooochi"),
        CreditEntry("Windowstechtips", "JusPlayer Contributor · 141 commits", "Windowstechtips"),
        CreditEntry("shubh72010", "JusPlayer (Greeny-Goblins) Lead · 89 commits", "shubh72010"),
        CreditEntry("adam-adrian", "JusPlayer Contributor · 22 commits", "adam-adrian"),
        CreditEntry("sang765", "JusPlayer Contributor · 16 commits", "sang765"),
        CreditEntry("UnaverageDeveloper", "JusPlayer Contributor · 11 commits", "UnaverageDeveloper"),
        CreditEntry("ValteMCPE", "JusPlayer Contributor · 6 commits", "ValteMCPE"),
        CreditEntry("GoldenWarriorM", "JusPlayer Contributor · 6 commits", "GoldenWarriorM"),
        CreditEntry("lumihepott", "JusPlayer Contributor · 5 commits", "lumihepott"),
        CreditEntry("harshal20m", "JusPlayer Contributor · 3 commits", "harshal20m"),
        CreditEntry("siggi1984", "JusPlayer Contributor · 2 commits", "siggi1984"),
        CreditEntry("MrBoomDeveloper", "JusPlayer Contributor · 2 commits", "MrBoomDeveloper"),
        CreditEntry("Mickael81", "JusPlayer Contributor · 2 commits", "Mickael81"),
        CreditEntry("MicheDePainn", "JusPlayer Contributor · 2 commits", "MicheDePainn"),
        CreditEntry("Davidzinco", "JusPlayer Contributor · 2 commits", "Davidzinco"),
        CreditEntry("naturbrilian", "JusPlayer Contributor · 1 commit", "naturbrilian"),
        CreditEntry("arifpedia", "JusPlayer Contributor · 1 commit", "arifpedia"),
        CreditEntry("Mizuuta", "JusPlayer Contributor · 1 commit", "Mizuuta"),
    )

    // SimpMusic Fallback Engine attribution
    val simpMusicContributors = listOf(
        CreditEntry("maxrave-dev & SimpMusic Team", "SimpMusic Fallback Music Engine (GPL-3.0)", "maxrave-dev"),
    )

    BackHandler { onDismiss?.invoke() }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Transparent
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = LocalAppSpacing.current.edge)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))

            if (onDismiss != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphixBackButton(onClick = { onDismiss.invoke() })
                    Spacer(modifier = Modifier.width(16.dp))
                    ScreenTitle(text = stringResource(R.string.about_title), modifier = Modifier.padding(bottom = 0.dp))
                }
            } else {
                Spacer(Modifier.height(16.dp))
                ScreenTitle(text = stringResource(R.string.about_title))
            }

            ExpressiveCard {
                CardHeader(title = "App info")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFD5FC2D),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                        modifier = Modifier
                            .size(48.dp)
                            .clickable {
                                depressedClickCount++
                                if (depressedClickCount >= 10) {
                                    viewModel.onDevDepressed()
                                    depressedClickCount = 0
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = null,
                                modifier = Modifier.size(42.dp),
                                tint = Color.Unspecified
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.version_info, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                        if (com.glyphix.app.music.MusicIntegration.available) {
                            Text(
                                text = "Dual-Engine Music · JusPlayer + SimpMusic Fallback",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    thickness = 4.dp,
                    color = MaterialTheme.colorScheme.surfaceVariant
                )

                InfoRow(
                    icon = Icons.Rounded.Campaign,
                    title = stringResource(R.string.app_news),
                    subtitle = "Latest updates and announcements",
                    onClick = { viewModel.showAnnouncementHistory() }
                )

                InfoRow(
                    icon = Icons.Rounded.Code,
                    title = "Glyphix Repository",
                    subtitle = "oliver-lebaigue-bright-bench/glyphix",
                    onClick = { uriHandler.openUri("https://github.com/oliver-lebaigue-bright-bench/glyphix") }
                )

                InfoRow(
                    icon = Icons.Rounded.LibraryMusic,
                    title = "JusPlayer (Greeny-Goblins)",
                    subtitle = "shubh72010/Greeny-Goblins · Primary music engine",
                    onClick = { uriHandler.openUri("https://github.com/shubh72010/Greeny-Goblins") }
                )

                InfoRow(
                    icon = Icons.Rounded.SwapHoriz,
                    title = "SimpMusic",
                    subtitle = "maxrave-dev/SimpMusic · Fallback music engine",
                    onClick = { uriHandler.openUri("https://github.com/maxrave-dev/SimpMusic") }
                )

                InfoRow(
                    icon = Icons.Rounded.Gavel,
                    title = stringResource(R.string.license_agreement),
                    subtitle = stringResource(R.string.read_license),
                    onClick = { viewModel.showLicense() }
                )

                InfoRow(
                    icon = Icons.Rounded.BarChart,
                    title = stringResource(R.string.analytics_disclaimer_title),
                    subtitle = stringResource(R.string.analytics_disclaimer_text)
                )

                val statusText = when (val status = appUpdateStatus) {
                    is MainViewModel.AppUpdateStatus.Checking -> "Checking for updates..."
                    is MainViewModel.AppUpdateStatus.Available -> "Update available: ${status.version}"
                    is MainViewModel.AppUpdateStatus.Downloading -> "Downloading: ${(status.progress * 100).toInt()}%"
                    is MainViewModel.AppUpdateStatus.UpToDate -> "Latest version installed"
                    is MainViewModel.AppUpdateStatus.Error -> "Error: ${status.message}"
                    else -> "Check for software updates"
                }

                InfoRow(
                    icon = Icons.Rounded.SyncAlt,
                    title = "Software Update",
                    subtitle = statusText,
                    onClick = {
                        val status = appUpdateStatus
                        if (status is MainViewModel.AppUpdateStatus.Available) {
                            if (status.apkUrl != null) {
                                viewModel.downloadAndInstallUpdate(status.apkUrl, status.version)
                            } else {
                                uriHandler.openUri(status.url)
                            }
                        } else if (status !is MainViewModel.AppUpdateStatus.Downloading) {
                            viewModel.checkAppUpdate()
                        }
                    },
                    trailingContent = {
                        val status = appUpdateStatus
                        if (status is MainViewModel.AppUpdateStatus.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else if (status is MainViewModel.AppUpdateStatus.Downloading) {
                            CircularProgressIndicator(
                                progress = { status.progress },
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else if (status is MainViewModel.AppUpdateStatus.Available) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ) {
                                Text(
                                    "UPDATE",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                            )
                        }
                    }
                )
            }

            SectionHeader(text = "Glyphix Contributors (${glyphixContributors.size})")
            Text(
                contributorSnapshot?.let { "GitHub default-branch counts · last synced ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.fetchedAt))}. Refreshes hourly while open." }
                    ?: "Live GitHub counts unavailable. Credits are retained without outdated numbers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ContributorsCardList(credits = glyphixContributors, onOpenUrl = { uriHandler.openUri(it) })

            SectionHeader(text = "JusPlayer · Greeny-Goblins Contributors (${jusPlayerContributors.size})")
            ContributorsCardList(credits = jusPlayerContributors, onOpenUrl = { uriHandler.openUri(it) })

            SectionHeader(text = "SimpMusic Fallback Credits")
            ContributorsCardList(credits = simpMusicContributors, onOpenUrl = { uriHandler.openUri(it) })

            Spacer(modifier = Modifier.height(70.dp))
        }
    }
}

@Composable
private fun ContributorsCardList(
    credits: List<CreditEntry>,
    onOpenUrl: (String) -> Unit,
) {
    SegmentedConnectList(items = credits) { credit, _ ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (credit.githubUsername != null) {
                        Modifier.clickable { onOpenUrl("https://github.com/${credit.githubUsername}") }
                    } else Modifier
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = credit.name.take(1).uppercase(),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (credit.githubUsername != null) {
                    AsyncImage(
                        model = "https://github.com/${credit.githubUsername}.png?size=96",
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    credit.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (credit.role.isNotBlank()) {
                    Text(
                        credit.role,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
                if (credit.githubUsername != null) {
                    Text(
                        "@${credit.githubUsername}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (credit.githubUsername != null) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                )
            }
        }
    }
}

private data class CreditEntry(
    val name: String,
    val role: String,
    val githubUsername: String?,
)

@Composable
private fun InfoRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onClick()
                } else Modifier
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
        if (trailingContent != null) {
            trailingContent()
        } else if (onClick != null) {
            Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f))
        }
    }
}
