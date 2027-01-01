package com.jossephus.valet.ui.screens

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.valet.R
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.asr.VoiceModel
import com.jossephus.valet.ui.theme.ValetTheme
import kotlinx.coroutines.delay

/** Pieces shared by onboarding and home, laid out as on the Wereket board. */
data class KeyboardStatus(val enabled: Boolean, val selected: Boolean)

/**
 * Whether Valet is enabled and selected. Re-read every second: the keyboard picker is a dialog over
 * this activity, so there is no resume to hook into.
 */
@Composable
fun rememberKeyboardStatus(): KeyboardStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(readKeyboardStatus(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            status = readKeyboardStatus(context)
        }
    }
    return status
}

fun readKeyboardStatus(context: Context): KeyboardStatus {
    val imm = context.getSystemService(InputMethodManager::class.java)
    val enabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
    val current =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            .orEmpty()
    return KeyboardStatus(enabled, current.startsWith(context.packageName + "/"))
}

fun mb(bytes: Long) = "%.0f MB".format(bytes / 1_000_000.0)

/** The voice models as a list of radio rows (onboarding step 2 and "Change"). */
@Composable
fun ModelList(models: List<VoiceModel>, picked: VoiceModel, onPick: (VoiceModel) -> Unit) {
    val colors = ValetTheme.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.background)) {
        models.forEachIndexed { index, model ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.keySpecial))
            val on = model == picked
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .background(
                            if (on && models.size > 1) colors.accentTint else Color.Transparent
                        )
                        .clickable(enabled = models.size > 1) { onPick(model) }
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Label(model.languageName, 15.sp, colors.text, FontWeight.SemiBold)
                    Label(
                        "${model.engine} · ${mb(model.downloadBytes)} · ${model.license}",
                        13.sp,
                        colors.textMuted,
                    )
                }
                if (models.size > 1) Radio(on)
            }
        }
    }
}

@Composable
private fun Radio(on: Boolean) {
    val colors = ValetTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(22.dp)
                .border(2.dp, if (on) colors.accent else colors.keySpecial, CircleShape),
    ) {
        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.accent))
    }
}

/** A thin bar for download progress; [fraction] is 0..1. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val colors = ValetTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(50))
            .background(colors.keySpecial)
    ) {
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.accent)
        )
    }
}

fun DownloadState.Downloading.fraction() = if (total > 0) done.toFloat() / total else 0f

/** Small pill button: evergreen with white text. */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = ValetTheme.colors
    Label(
        text,
        14.sp,
        colors.onAccent,
        FontWeight.Bold,
        modifier
            .clip(RoundedCornerShape(50))
            .background(colors.accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

@Composable
fun Logo(size: Dp, tint: Color) {
    Image(
        painter = painterResource(R.drawable.ic_valet_logo),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = Modifier.size(size),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text,
        style =
            TextStyle(
                color = ValetTheme.colors.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.08.sp * 12,
            ),
        modifier = modifier,
    )
}

@Composable
fun Label(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
) {
    BasicText(
        text,
        style = TextStyle(color = color, fontSize = size, fontWeight = weight),
        modifier = modifier,
    )
}
