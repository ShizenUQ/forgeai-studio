package com.forgeai.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forgeai.studio.data.WiringStatus
import com.forgeai.studio.ui.theme.StudioColors

@Composable
fun FeaturesTab(state: StudioUiState, vm: StudioViewModel) {
    val bp = state.blueprint
    if (bp == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Analyzing project blueprint...", color = StudioColors.TextMuted)
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            ExpandableBlueprintSection(
                title = "5. Live Feature Errors (${bp.issues.size})",
                initiallyExpanded = bp.issues.isNotEmpty()
            ) {
                if (bp.issues.isEmpty()) {
                    Text("No broken features or missing permissions detected.", color = StudioColors.AccentEmerald)
                } else {
                    bp.issues.forEach { issue ->
                        Column(modifier = Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("🔴 ${issue.title}", fontWeight = FontWeight.SemiBold, color = StudioColors.AccentRed)
                            Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextMuted)
                            Button(
                                onClick = {
                                    vm.setWorkspaceTab(0)
                                    vm.sendAgentPrompt(issue.autoFixPrompt, isAutoFix = true)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                            ) {
                                Text("Auto-Fix")
                            }
                        }
                    }
                }
            }
        }

        item {
            ExpandableBlueprintSection(
                title = "1. UI & Screens (${bp.screens.size})",
                initiallyExpanded = true
            ) {
                bp.screens.forEach { screen ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.jumpToPreviewScreen(screen.layoutName) }
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "${screen.layoutName}.xml -> ${screen.linkedActivityClass?.substringAfterLast('.') ?: "Unlinked"}",
                            fontWeight = FontWeight.SemiBold,
                            color = StudioColors.AccentBlue
                        )
                        screen.widgets.forEach { w ->
                            val badge = when (w.wiringStatus) {
                                WiringStatus.LINKED -> "🟢 Linked to Java"
                                WiringStatus.UNWIRED_ONCLICK -> "🟡 Unwired onClick"
                                WiringStatus.MISSING_ID -> "🔴 Missing @+id"
                            }
                            Text(
                                "  • ${w.widgetType}${w.viewId?.let { "#$it" } ?: ""} ($badge)",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioColors.TextMuted
                            )
                        }
                    }
                }
            }
        }

        item {
            ExpandableBlueprintSection(
                title = "2. Features & Game Systems (${bp.featureModules.size})",
                initiallyExpanded = true
            ) {
                bp.featureModules.forEach { mod ->
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Text("${mod.className} · ${mod.category.label}", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Methods: ${mod.methods.take(8).joinToString(", ").ifEmpty { "none" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextMuted
                        )
                    }
                }
            }
        }

        item {
            ExpandableBlueprintSection(
                title = "3. Design & Assets (${bp.assets.colors.size} colors · ${bp.assets.stringCount} strings)",
                initiallyExpanded = false
            ) {
                bp.assets.colors.forEach { swatch ->
                    val parsedColor = runCatching { Color(android.graphics.Color.parseColor(swatch.hex)) }
                        .getOrDefault(StudioColors.AccentBlue)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(parsedColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("${swatch.name}: ${swatch.hex}", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (bp.assets.webAssets.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Web Assets: ${bp.assets.webAssets.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = StudioColors.TextMuted)
                }
            }
        }

        item {
            ExpandableBlueprintSection(
                title = "4. Manifest & Permissions",
                initiallyExpanded = false
            ) {
                Text("Package: ${bp.manifest.packageId}", style = MaterialTheme.typography.labelMedium)
                Text("Orientation: ${bp.manifest.orientation}", style = MaterialTheme.typography.labelMedium, color = StudioColors.TextMuted)
                Text(
                    "Permissions: ${bp.manifest.permissions.joinToString(", ") { it.substringAfterLast('.') }.ifEmpty { "None" }}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (bp.manifest.missingPermissions.isNotEmpty()) {
                    Text(
                        "Missing: ${bp.manifest.missingPermissions.joinToString(", ")}",
                        color = StudioColors.AccentRed,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandableBlueprintSection(
    title: String,
    initiallyExpanded: Boolean,
    content: @Composable () -> Unit
) {
    var expanded by remember(title) { mutableStateOf(initiallyExpanded) }
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        border = BorderStroke(1.dp, StudioColors.BorderHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontWeight = FontWeight.Bold)
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = StudioColors.TextMuted
                )
            }
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}
