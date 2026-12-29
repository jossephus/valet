package com.jossephus.valet.ui.screens.Dictation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.ui.theme.ValetTheme

@Composable
fun DictationScreen(
    viewModel: DictationViewModel,
    onMic: () -> Unit,
    onEnableKeyboard: () -> Unit,
    onPickKeyboard: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val engine by viewModel.engine.collectAsStateWithLifecycle()
    val colors = ValetTheme.colors
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Label("Valet", size = 28, color = colors.text)
        Label(engineLine(engine), size = 13, color = colors.textMuted)

        Card {
            Label("Keyboard setup", size = 16, color = colors.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("1. Enable Valet", onEnableKeyboard)
                Chip("2. Switch to Valet", onPickKeyboard)
            }
            var scratch by remember { mutableStateOf("") }
            BasicTextField(
                value = scratch,
                onValueChange = { scratch = it },
                textStyle = TextStyle(color = colors.text, fontSize = 17.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(8.dp))
                    .background(colors.background).padding(12.dp),
                decorationBox = { inner ->
                    if (scratch.isEmpty()) Label("Try the keyboard here…", size = 15, color = colors.textMuted)
                    inner()
                },
            )
        }

        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(72.dp).clip(CircleShape)
                        .background(if (state.listening) colors.recording else colors.accent)
                        .clickable(enabled = !state.stopping, onClick = onMic),
                ) {
                    Label(if (state.listening) "■" else "🎤", size = 28, color = colors.onAccent)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(
                        when {
                            state.stopping -> "Finishing…"
                            state.listening -> "Listening — speak Amharic"
                            else -> "Tap to test live recognition"
                        },
                        size = 15,
                        color = colors.text,
                    )
                    Chip(
                        (if (state.stopOnEndOfUtterance) "☑" else "☐") + " Stop at end of sentence",
                        onClick = { viewModel.setStopOnEndOfUtterance(!state.stopOnEndOfUtterance) },
                    )
                }
            }
            state.stats?.let { stats ->
                Label(
                    "%.1f s audio · %.2f s compute · %.0f× realtime · last push %.0f ms"
                        .format(stats.audioSeconds, stats.computeSeconds, stats.speedup, stats.lastPushMillis),
                    size = 12,
                    color = colors.textMuted,
                )
            }
            state.lastEou?.let { Label("end-of-turn p=%.2f at %.1f s".format(it.p, it.at), size = 12, color = colors.textMuted) }
            state.error?.let { Label(it, size = 13, color = colors.recording) }
        }

        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Transcript", size = 16, color = colors.text)
                Spacer(Modifier.weight(1f))
                Chip("Clear", viewModel::clear)
            }
            BasicText(
                buildAnnotatedString {
                    append(state.committed)
                    withStyle(SpanStyle(color = colors.textMuted)) { append(state.partial) }
                    if (state.committed.isEmpty() && state.partial.isEmpty()) {
                        withStyle(SpanStyle(color = colors.textMuted)) { append("Recognized text appears here.") }
                    }
                },
                style = TextStyle(color = colors.text, fontSize = 20.sp, lineHeight = 30.sp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            )
        }
    }
}

private fun engineLine(state: AsrEngine.State): String =
    when (state) {
        AsrEngine.State.Idle -> "Model not loaded"
        AsrEngine.State.Loading -> "Loading Amharic model…"
        is AsrEngine.State.Ready -> "Amharic model ready in ${state.loadMillis} ms · ${state.threads} threads · ${state.chunkMs} ms chunks"
        is AsrEngine.State.Failed -> "Model failed: ${state.message}"
    }

@Composable
private fun Card(content: @Composable () -> Unit) {
    val colors = ValetTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surface).padding(14.dp),
    ) { content() }
}

@Composable
private fun Chip(text: String, onClick: () -> Unit) {
    val colors = ValetTheme.colors
    BasicText(
        text,
        style = TextStyle(color = colors.text, fontSize = 13.sp),
        modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, colors.keyPressed, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun Label(text: String, size: Int, color: androidx.compose.ui.graphics.Color) {
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp))
}
