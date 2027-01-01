package com.jossephus.valet.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.valet.service.ime.Clip
import com.jossephus.valet.ui.theme.ValetTheme

/**
 * Clipboard history (Wereket board 22): two columns of cards, tap to paste, hold for Pin and
 * Delete. Clear keeps pinned clips.
 */
@Composable
internal fun ClipboardPanel(clips: List<Clip>, actions: KeyboardActions, onBack: () -> Unit) {
    val colors = ValetTheme.colors
    var held by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "CLIPBOARD",
                style =
                    TextStyle(
                        color = colors.textMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.96.sp,
                    ),
                modifier = Modifier.weight(1f),
            )
            if (clips.any { !it.pinned }) {
                BasicText(
                    "Clear",
                    style =
                        TextStyle(
                            color = colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    modifier =
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = actions::onClearClips)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
        if (clips.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                BasicText(
                    "Copied text shows up here",
                    style = TextStyle(color = colors.textMuted, fontSize = 14.sp),
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(clips, key = { it.text }) { clip ->
                    ClipCard(
                        clip,
                        held = held == clip.text,
                        onPaste = { actions.onPasteClip(clip.text) },
                        onHold = { held = clip.text },
                        onPin = {
                            actions.onToggleClipPin(clip.text)
                            held = null
                        },
                        onDelete = {
                            actions.onDeleteClip(clip.text)
                            held = null
                        },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "Tap to paste · hold to pin or delete · clears after an hour",
                style = TextStyle(color = colors.textMuted, fontSize = 12.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            BasicText(
                "ABC",
                style =
                    TextStyle(
                        color = colors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                modifier =
                    Modifier.clip(RoundedCornerShape(50))
                        .background(colors.keySpecial)
                        .clickable(onClick = onBack)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ClipCard(
    clip: Clip,
    held: Boolean,
    onPaste: () -> Unit,
    onHold: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = ValetTheme.colors
    val paste by rememberUpdatedState(onPaste)
    val hold by rememberUpdatedState(onHold)
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.key)
                .pointerInput(clip.text) {
                    detectTapGestures(onTap = { paste() }, onLongPress = { hold() })
                }
    ) {
        if (held) {
            Row(Modifier.fillMaxSize()) {
                CardAction(
                    if (clip.pinned) "Unpin" else "Pin",
                    colors.accent,
                    Modifier.weight(1f),
                    onPin,
                )
                CardAction("Delete", colors.recording, Modifier.weight(1f), onDelete)
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    clip.text.replace('\n', ' '),
                    style = TextStyle(color = colors.text, fontSize = 14.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    if (clip.pinned) "Pinned" else age(clip.at),
                    style =
                        TextStyle(
                            color = if (clip.pinned) colors.accent else colors.textMuted,
                            fontSize = 11.sp,
                            fontWeight = if (clip.pinned) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                )
            }
        }
    }
}

@Composable
private fun CardAction(label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxSize().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        BasicText(
            label,
            style = TextStyle(color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

private fun age(at: Long): String {
    val minutes = (System.currentTimeMillis() - at) / 60_000
    return if (minutes < 1) "Just now" else "$minutes min ago"
}
