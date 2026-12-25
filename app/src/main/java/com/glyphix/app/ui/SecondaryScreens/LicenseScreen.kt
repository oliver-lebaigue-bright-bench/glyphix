package com.glyphix.app.ui.SecondaryScreens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import com.glyphix.app.ui.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glyphix.app.R
import com.glyphix.app.ui.BodyText
import com.glyphix.app.ui.ExpressiveCard
import com.glyphix.app.ui.LocalAppSpacing
import com.glyphix.app.ui.MainViewModel
import com.glyphix.app.ui.ScreenTitle

@Composable
internal fun LicenseScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }
    val scrollState = rememberScrollState()
    val licenseStatus by viewModel.licenseStatus.collectAsStateWithLifecycle()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = LocalAppSpacing.current.edge)
                .verticalScroll(scrollState),
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            
            GlyphixBackButton(
                onClick = onDismiss,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            ScreenTitle(text = stringResource(R.string.license_title).uppercase())
            var showTerms by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            TextButton(onClick = { showTerms = !showTerms }) {
                Text(stringResource(R.string.terms_review_title))
            }
            if (showTerms) {
                Text(stringResource(R.string.terms_version_label, com.glyphix.app.logic.terms.TermsAcceptancePolicy.VERSION),
                    style = MaterialTheme.typography.bodySmall)
                TermsAndSafetyContent()
                Spacer(Modifier.height(12.dp))
            }


            if (com.glyphix.app.music.MusicIntegration.available) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val jusPlayerLicense = androidx.compose.runtime.remember {
                    runCatching {
                        context.assets.open("JusPlayer-GPL-3.0.txt").bufferedReader().use { it.readText() }
                    }.getOrElse {
                        "GNU General Public License v3.0 — https://github.com/shubh72010/Greeny-Goblins/blob/main/LICENSE"
                    }
                }
                val simpMusicLicense = androidx.compose.runtime.remember {
                    runCatching {
                        context.assets.open("SimpMusic-GPL-3.0.txt").bufferedReader().use { it.readText() }
                    }.getOrElse {
                        "GNU General Public License v3.0 — https://github.com/maxrave-dev/SimpMusic/blob/main/LICENSE"
                    }
                }
                var expandedJus by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                var expandedSimp by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

                ExpressiveCard {
                    Text("JusPlayer (Greeny-Goblins / ArchiveTune)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Primary built-in music engine by shubh72010, rukamori (ArchiveTune) and contributors. Licensed under GPL-3.0.")
                    TextButton(onClick = { expandedJus = !expandedJus }) {
                        Text(if (expandedJus) "Hide GPL-3.0 licence" else "Read GPL-3.0 licence")
                    }
                    if (expandedJus) Text(jusPlayerLicense, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                ExpressiveCard {
                    Text("SimpMusic and SimpMusic core", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Fallback built-in music engine by maxrave-dev and contributors. Native Glyphix integration modifications are provided under GPL-3.0-only. Original Glyphix source retains its MIT notice.")
                    TextButton(onClick = { expandedSimp = !expandedSimp }) {
                        Text(if (expandedSimp) "Hide GPL-3.0 licence" else "Read GPL-3.0 licence")
                    }
                    if (expandedSimp) Text(simpMusicLicense, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                val thirdParty = androidx.compose.runtime.remember {
                    runCatching { context.assets.open("Third-Party-Notices.txt").bufferedReader().use { it.readText() } }.getOrNull()
                }
                val pipePipeLicense = androidx.compose.runtime.remember {
                    runCatching { context.assets.open("PipePipe-GPL-3.0.txt").bufferedReader().use { it.readText() } }.getOrNull()
                }
                var expandedNotices by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                ExpressiveCard {
                    Text("Third-party attribution", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { expandedNotices = !expandedNotices }) {
                        Text(if (expandedNotices) "Hide notices" else "Read notices and PipePipe licence")
                    }
                    if (expandedNotices) {
                        if (thirdParty != null) Text(thirdParty, style = MaterialTheme.typography.bodySmall)
                        if (pipePipeLicense != null) Text(pipePipeLicense, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            ExpressiveCard {
                when (val status = licenseStatus) {
                    is MainViewModel.LicenseStatus.Loading -> {
                        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    is MainViewModel.LicenseStatus.Success -> {
                        DynamicLicenseText(status.content)
                    }
                    is MainViewModel.LicenseStatus.Error -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Failed to load current license.", color = MaterialTheme.colorScheme.error)
                            Button(onClick = { viewModel.fetchLicense() }) {
                                Text("Retry")
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))
                            LicenseText()
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun DynamicLicenseText(content: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val lines = content.lineSequence().filter { it.isNotBlank() }.toList()
        
        lines.forEachIndexed { index, line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("# ") -> {
                    Text(
                        text = trimmed.removePrefix("# "),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (index == 0) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))
                    }
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = trimmed.removePrefix("## "),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                trimmed.startsWith("### ") -> {
                    Text(
                        text = trimmed.removePrefix("### "),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("* ") -> {
                    Row(modifier = Modifier.padding(start = 8.dp)) {
                        Text("• ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        BodyText(text = trimmed.removePrefix("* "), size = 13.sp)
                    }
                }
                trimmed.contains(":") && isMetadataLine(trimmed) -> {
                    val parts = trimmed.split(":", limit = 2)
                    Column {
                        Text(parts[0].trim(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(parts.getOrElse(1) { "" }.trim(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    }
                    // Add a divider after the metadata section (usually ends with Organization)
                    if (trimmed.startsWith("Organization")) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))
                    }
                }
                trimmed == "END OF LICENSE AGREEMENT" -> {
                    Text(trimmed, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                else -> {
                    BodyText(text = trimmed, size = 14.sp)
                }
            }
        }
    }
}

private fun isMetadataLine(line: String): Boolean {
    val prefixes = listOf("Version", "Date", "Licensor", "Project Founder", "Organization")
    return prefixes.any { line.startsWith(it) }
}

@Composable
private fun LicenseText() {
    Text("The original Glyphix source uses the MIT licence. Integrated components retain their applicable open-source licences. If the bundled notice cannot be loaded, see the exact release source and licence notices at the official Glyphix repository.")
}
