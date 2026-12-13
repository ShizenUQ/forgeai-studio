package com.forgeai.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forgeai.studio.ui.theme.StudioColors

@Composable
fun CodeLogsTab(state: StudioUiState, vm: StudioViewModel) {
    val files = state.projectFiles.filter { !it.isDirectory }
    var draftContent by remember(state.selectedFilePath, state.selectedFileContent) {
        mutableStateOf(state.selectedFileContent)
    }

    LaunchedEffect(state.selectedFileContent) {
        draftContent = state.selectedFileContent
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Horizontal File Explorer Strip
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(files, key = { it.relativePath }) { node ->
                FilterChip(
                    selected = node.relativePath == state.selectedFilePath,
                    onClick = { vm.selectCodeFile(node.relativePath) },
                    label = { Text("${node.name} (${node.lineCount}L)") }
                )
            }
        }

        // Code Editor with Line Numbers
        Surface(
            color = StudioColors.SurfaceCard,
            border = BorderStroke(1.dp, StudioColors.BorderHairline),
            modifier = Modifier
                .weight(0.62f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        state.selectedFilePath ?: "Select a file",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = state.selectedFilePath != null,
                        onClick = {
                            state.selectedFilePath?.let { path ->
                                vm.saveEditedCodeFile(path, draftContent)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Text(" Save")
                    }
                }

                val vScroll = rememberScrollState()
                val hScroll = rememberScrollState()
                val lineNumbers = remember(draftContent) {
                    (1..draftContent.lines().size.coerceAtLeast(1)).joinToString("\n")
                }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(vScroll)
                        .padding(8.dp)
                ) {
                    Text(
                        text = lineNumbers,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = StudioColors.TextMuted
                        ),
                        modifier = Modifier.padding(end = 10.dp)
                    )
                    BasicTextField(
                        value = draftContent,
                        onValueChange = { draftContent = it },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = StudioColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(StudioColors.AccentBlue),
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(hScroll)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Build / Compiler / Sandbox Console Logs
        Surface(
            color = StudioColors.CanvasBg,
            border = BorderStroke(1.dp, StudioColors.BorderHairline),
            modifier = Modifier
                .weight(0.38f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text("Compiler & Sandbox Console", style = MaterialTheme.typography.labelMedium, color = StudioColors.AccentBlue)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = state.consoleLogs,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = StudioColors.TextMuted
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                )
            }
        }
    }
}
