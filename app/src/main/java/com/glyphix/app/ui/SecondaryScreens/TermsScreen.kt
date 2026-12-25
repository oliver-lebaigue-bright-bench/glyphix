package com.glyphix.app.ui.SecondaryScreens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glyphix.app.R
import com.glyphix.app.logic.terms.TermsAcceptancePolicy

/** Static, non-flashing first-launch consent. No ViewModel, capture or third-party calls. */
@Composable
internal fun TermsScreen(
    onAccept: (Boolean, Boolean) -> Boolean,
    onDecline: () -> Unit,
) {
    var terms by rememberSaveable { mutableStateOf(false) }
    var warning by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }

    BackHandler { onDecline() }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.terms_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.terms_version_label, TermsAcceptancePolicy.VERSION),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TermsAndSafetyContent()
                ConsentRow(stringResource(R.string.terms_check_terms), terms) { terms = it; error = false }
                ConsentRow(stringResource(R.string.terms_check_warning), warning) { warning = it; error = false }
            }
            if (error) {
                Text(stringResource(R.string.terms_save_failed), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = { if (!onAccept(terms, warning)) error = true },
                enabled = TermsAcceptancePolicy.canAccept(terms, warning),
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.terms_accept)) }
            OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.terms_decline))
            }
        }
    }
}

@Composable
private fun ConsentRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = change)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Reusable read-only presentation in About/License. Content never animates. */
@Composable
internal fun TermsAndSafetyContent() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.terms_safety_heading), fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.terms_safety_body), color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
    TermsSection(R.string.terms_permissions_heading, R.string.terms_permissions_body)
    TermsSection(R.string.terms_music_heading, R.string.terms_music_body)
    TermsSection(R.string.terms_privacy_heading, R.string.terms_privacy_body)
    TermsSection(R.string.terms_responsible_heading, R.string.terms_responsible_body)
    TermsSection(R.string.terms_rights_heading, R.string.terms_rights_body)
}

@Composable
private fun TermsSection(title: Int, description: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Text(stringResource(description), style = MaterialTheme.typography.bodyMedium)
}
