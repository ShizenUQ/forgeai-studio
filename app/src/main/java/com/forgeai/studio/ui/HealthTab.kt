package com.forgeai.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forgeai.studio.ui.theme.StudioColors

@Composable
fun HealthTab(state: StudioUiState, vm: StudioViewModel) {
    val activeProvider = state.providerConfig.activeProvider
    val hasKey = state.apiKeyInputs[activeProvider].orEmpty().isNotBlank()
    val modelSelected = state.providerConfig.primaryModelId.isNotBlank()
    val allCrossErrors = state.projects.flatMap { summary ->
        summary.issues.map { issue -> summary.project to issue }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("System & Toolchain Diagnostics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { vm.refreshHealthAndProjects() }) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Re-check")
                }
            }
        }

        // Compiler Engine Checks
        items(state.toolchainStatus?.checks.orEmpty(), key = { it.id }) { check ->
            HealthCheckRow(
                title = check.title,
                ok = check.ok,
                detail = check.detail,
                remediation = check.remediation
            )
        }

        // API & Model Readiness
        item {
            Text("API & Model Readiness", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        item {
            HealthCheckRow(
                title = "Active Provider Key (${activeProvider.displayName})",
                ok = hasKey,
                detail = if (hasKey) "Encrypted key configured" else "No API key saved for ${activeProvider.displayName}",
                remediation = if (!hasKey) "Open Providers tab to save your API key." else null
            )
        }
        item {
            HealthCheckRow(
                title = "Selected Model & Network",
                ok = modelSelected && state.networkOnline,
                detail = "Primary: ${state.providerConfig.primaryModelId} · Network: ${if (state.networkOnline) "Online" else "Offline"} · 429 Cooldown: ${if (state.rateLimitState.isCoolingDown) "${state.rateLimitState.remainingSeconds}s" else "Clear"}",
                remediation = if (!state.networkOnline) "Connect to Wi-Fi or mobile data for AI agent requests." else null
            )
        }

        // Cross-Project Feature Errors
        item {
            Spacer(Modifier.height(6.dp))
            Text(
                "Cross-Project Feature Errors (${allCrossErrors.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }

        if (allCrossErrors.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                    border = BorderStroke(1.dp, StudioColors.BorderHairline)
                ) {
                    Text(
                        "All projects pass static Manifest, XML, permission, and crash checks.",
                        color = StudioColors.AccentEmerald,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(allCrossErrors, key = { "${it.first.id}_${it.second.id}" }) { (proj, issue) ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                    border = BorderStroke(1.dp, StudioColors.AccentRed.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${proj.name} · ${issue.title}", fontWeight = FontWeight.SemiBold, color = StudioColors.AccentRed)
                        Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextMuted)
                        Text("${issue.filePath}:${issue.line}", style = MaterialTheme.typography.labelMedium, color = StudioColors.TextMuted)
                        Button(
                            onClick = { vm.openProject(proj, autoFixPrompt = issue.autoFixPrompt) },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                        ) {
                            Text("Open & Auto-Fix")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthCheckRow(
    title: String,
    ok: Boolean,
    detail: String,
    remediation: String? = null
) {
    val iconColor = if (ok) StudioColors.AccentEmerald else StudioColors.AccentRed
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        border = BorderStroke(1.dp, StudioColors.BorderHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Error,
                contentDescription = null,
                tint = iconColor
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextMuted)
                if (!remediation.isNullOrBlank()) {
                    Text(remediation, style = MaterialTheme.typography.bodySmall, color = StudioColors.AccentAmber)
                }
            }
        }
    }
}
