package com.forgeai.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.forgeai.studio.data.AiProviderType
import com.forgeai.studio.data.DiscoveredModel
import com.forgeai.studio.data.ModelTierBadge
import com.forgeai.studio.ui.theme.StudioColors
import kotlinx.coroutines.delay

@Composable
fun ProvidersTab(state: StudioUiState, vm: StudioViewModel) {
    val activeProvider = state.providerConfig.activeProvider
    val currentKey = state.apiKeyInputs[activeProvider].orEmpty()
    val models = state.discoveredModels[activeProvider].orEmpty()

    // Auto-debounced model fetch when a valid-looking API key is pasted
    LaunchedEffect(activeProvider, currentKey) {
        if (currentKey.length >= 24 && models.isEmpty() && !state.isFetchingModels) {
            delay(650)
            vm.saveAndFetchModels(activeProvider)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("AI Providers & Free-Tier Routing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProviderType.entries.forEach { provider ->
                    FilterChip(
                        selected = activeProvider == provider,
                        onClick = { vm.selectProvider(provider) },
                        label = { Text(provider.displayName) }
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                border = BorderStroke(1.dp, StudioColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${activeProvider.displayName} API Key (Encrypted)", fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = currentKey,
                        onValueChange = { vm.updateApiKeyInput(activeProvider, it) },
                        label = { Text("Paste API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (activeProvider == AiProviderType.OPENAI_COMPATIBLE) {
                        OutlinedTextField(
                            value = state.providerConfig.customBaseUrl,
                            onValueChange = { url ->
                                vm.updateProviderConfig { it.copy(customBaseUrl = url) }
                            },
                            label = { Text("Custom Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { vm.saveAndFetchModels(activeProvider) },
                            enabled = !state.isFetchingModels,
                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                        ) {
                            if (state.isFetchingModels) {
                                CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Save & Fetch Models")
                        }
                        Text(
                            text = "${models.size} models",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.TextMuted
                        )
                    }

                    state.modelFetchStatus?.let { status ->
                        Text(status, style = MaterialTheme.typography.bodySmall, color = StudioColors.AccentEmerald)
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                border = BorderStroke(1.dp, StudioColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dual-Model Routing", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Use Fast/Lite model for simple XML/UI edits & Primary model for logic/bugs",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextMuted
                            )
                        }
                        Switch(
                            checked = state.providerConfig.dualModelRouting,
                            onCheckedChange = { enabled ->
                                vm.updateProviderConfig { it.copy(dualModelRouting = enabled) }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Free-Tier RPM Pacer & 429 Auto-Retry", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Throttles requests to ${state.providerConfig.maxRpm} RPM and auto-resumes on HTTP 429",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextMuted
                            )
                        }
                        Switch(
                            checked = state.providerConfig.freeTierPacerEnabled,
                            onCheckedChange = { enabled ->
                                vm.updateProviderConfig { it.copy(freeTierPacerEnabled = enabled) }
                            }
                        )
                    }

                    if (state.providerConfig.freeTierPacerEnabled) {
                        Slider(
                            value = state.providerConfig.maxRpm.toFloat(),
                            onValueChange = { rpm ->
                                vm.updateProviderConfig { it.copy(maxRpm = rpm.toInt().coerceIn(2, 30)) }
                            },
                            valueRange = 2f..30f,
                            steps = 27
                        )
                    }

                    Text(
                        "Primary: ${state.providerConfig.primaryModelId} | Fast Worker: ${state.providerConfig.fastModelId}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.AccentBlue
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                border = BorderStroke(1.dp, StudioColors.BorderHairline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Live Token & Cost Counter", fontWeight = FontWeight.SemiBold)
                        val totalTok = state.tokenUsage.promptTokens + state.tokenUsage.completionTokens
                        Text(
                            "Requests: ${state.tokenUsage.totalRequests} · Tokens: $totalTok · Est: $${"%.4f".format(state.tokenUsage.estimatedCostUsd)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioColors.TextMuted
                        )
                    }
                    OutlinedButton(onClick = { vm.resetTokenStats() }) {
                        Text("Reset")
                    }
                }
            }
        }

        if (models.isNotEmpty()) {
            item {
                Text("Discovered Models (Tap to Set Primary or Fast)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            items(models, key = { it.id }) { model ->
                ModelCard(
                    model = model,
                    isPrimary = model.id == state.providerConfig.primaryModelId,
                    isFast = model.id == state.providerConfig.fastModelId,
                    onSelectPrimary = { vm.updateProviderConfig { it.copy(primaryModelId = model.id) } },
                    onSelectFast = { vm.updateProviderConfig { it.copy(fastModelId = model.id) } }
                )
            }
        }
    }
}

@Composable
private fun ModelCard(
    model: DiscoveredModel,
    isPrimary: Boolean,
    isFast: Boolean,
    onSelectPrimary: () -> Unit,
    onSelectFast: () -> Unit
) {
    val badgeColor = when (model.badge) {
        ModelTierBadge.FREE_PRIMARY -> StudioColors.AccentEmerald
        ModelTierBadge.FREE_FAST -> StudioColors.AccentBlue
        ModelTierBadge.PAID_REQUIRED -> StudioColors.AccentAmber
        ModelTierBadge.STANDARD -> StudioColors.TextMuted
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        border = BorderStroke(
            1.dp,
            if (isPrimary) StudioColors.AccentBlue else StudioColors.BorderHairline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectPrimary() }
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(model.id, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Surface(color = badgeColor.copy(alpha = 0.16f), shape = MaterialTheme.shapes.small) {
                    Text(
                        text = model.badge.label,
                        color = badgeColor,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (model.tierNote.isNotBlank()) {
                Text(model.tierNote, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSelectPrimary) {
                    Text(if (isPrimary) "Primary ✓" else "Set Primary")
                }
                OutlinedButton(onClick = onSelectFast) {
                    Text(if (isFast) "Fast Worker ✓" else "Set Fast")
                }
            }
        }
    }
}
