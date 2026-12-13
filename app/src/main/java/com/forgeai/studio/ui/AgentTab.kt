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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forgeai.studio.data.AgentMessage
import com.forgeai.studio.data.MessageRole
import com.forgeai.studio.data.ToolCallRecord
import com.forgeai.studio.ui.theme.StudioColors

@Composable
fun AgentTab(state: StudioUiState, vm: StudioViewModel) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Safe Auto-Fix Mode Header Bar
        Surface(
            color = StudioColors.SurfaceCard,
            border = BorderStroke(1.dp, StudioColors.BorderHairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Model: ${state.providerConfig.primaryModelId}",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.TextMuted
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Safe Auto-Fix", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = state.safeAutoFixEnabled,
                        onCheckedChange = { vm.toggleSafeAutoFix(it) }
                    )
                }
            }
        }

        // Free-Tier 429 / RPM Pacer Countdown Banner
        if (state.rateLimitState.isCoolingDown) {
            Surface(
                color = StudioColors.AccentAmber.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, StudioColors.AccentAmber.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Timer, contentDescription = null, tint = StudioColors.AccentAmber)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${state.rateLimitState.reason}: resuming in ${state.rateLimitState.remainingSeconds}s",
                        color = StudioColors.AccentAmber,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (state.isAgentBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = StudioColors.AccentBlue
            )
            state.activeToolStatus?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.AccentBlue,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.chatMessages, key = { it.id }) { msg ->
                AgentMessageCard(
                    message = msg,
                    onRollback = { cpId -> vm.rollbackToCheckpoint(cpId) }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = state.agentInputDraft,
                onValueChange = { vm.updateAgentInputDraft(it) },
                placeholder = { Text("Ask AI to build features, fix bugs, or edit UI...") },
                modifier = Modifier.weight(1f),
                maxLines = 4
            )
            IconButton(
                enabled = !state.isAgentBusy && state.agentInputDraft.isNotBlank(),
                onClick = { vm.sendAgentPrompt(state.agentInputDraft) }
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = StudioColors.AccentBlue)
            }
        }
    }
}

@Composable
private fun AgentMessageCard(
    message: AgentMessage,
    onRollback: (String) -> Unit
) {
    val bgColor = when (message.role) {
        MessageRole.USER -> StudioColors.AccentBlue.copy(alpha = 0.14f)
        MessageRole.ASSISTANT -> StudioColors.SurfaceCard
        MessageRole.SYSTEM -> StudioColors.SurfaceElevated
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(1.dp, StudioColors.BorderHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when (message.role) {
                        MessageRole.USER -> "You"
                        MessageRole.ASSISTANT -> "ForgeAI Agent (${message.modelUsed ?: "active"})"
                        MessageRole.SYSTEM -> "Studio"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioColors.TextMuted
                )
                if (message.tokensUsed > 0) {
                    Text("${message.tokensUsed} tok", style = MaterialTheme.typography.labelSmall, color = StudioColors.TextMuted)
                }
            }

            Text(message.content, style = MaterialTheme.typography.bodyMedium)

            if (message.toolCalls.isNotEmpty()) {
                message.toolCalls.forEach { tc ->
                    CollapsibleToolCard(tc)
                }
            }

            if (message.role == MessageRole.ASSISTANT && message.checkpointId != null) {
                OutlinedButton(onClick = { onRollback(message.checkpointId) }) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Undo / Rollback")
                }
            }
        }
    }
}

@Composable
private fun CollapsibleToolCard(record: ToolCallRecord) {
    var expanded by remember { mutableStateOf(false) }
    val statusColor = if (record.success) StudioColors.AccentEmerald else StudioColors.AccentRed
    Surface(
        color = StudioColors.SurfaceElevated,
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${record.toolName}: ${record.summary} (${record.durationMs}ms)",
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = StudioColors.TextMuted
                )
            }
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                Text("Args: ${record.argumentsPreview}", style = MaterialTheme.typography.labelSmall, color = StudioColors.TextMuted)
                Text("Result: ${record.resultPreview}", style = MaterialTheme.typography.labelSmall, color = StudioColors.TextPrimary)
            }
        }
    }
}
