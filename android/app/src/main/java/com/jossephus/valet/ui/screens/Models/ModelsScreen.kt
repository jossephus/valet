package com.jossephus.valet.ui.screens.Models

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.service.asr.VoiceModels
import com.jossephus.valet.ui.screens.Dictation.DictationViewModel
import com.jossephus.valet.ui.screens.Label
import com.jossephus.valet.ui.screens.ModelList
import com.jossephus.valet.ui.theme.ValetTheme

/**
 * "Change" on home's voice model row (Wereket board 16): the same list as onboarding step 2.
 * Picking one switches dictation to it; home's row then offers its download if it isn't on the
 * phone yet.
 */
@Composable
fun ModelsScreen(viewModel: DictationViewModel, onBack: () -> Unit) {
    val colors = ValetTheme.colors
    val picked by viewModel.model.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize()
            .background(colors.surface)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
    ) {
        Label(
            "‹ Back",
            15.sp,
            colors.accent,
            FontWeight.SemiBold,
            Modifier.padding(top = 20.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(vertical = 6.dp),
        )
        BasicText(
            "Voice model",
            style =
                TextStyle(
                    color = colors.text,
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.03).em,
                ),
            modifier = Modifier.padding(top = 24.dp),
        )
        BasicText(
            "Voice typing uses the model picked here. Each one downloads once and then works offline.",
            style = TextStyle(color = colors.textMuted, fontSize = 15.sp, lineHeight = 22.sp),
            modifier = Modifier.padding(top = 14.dp, bottom = 28.dp),
        )
        ModelList(VoiceModels.ALL, picked, viewModel::selectModel)
        Label(
            "More languages are coming.",
            13.sp,
            colors.textMuted,
            modifier = Modifier.padding(start = 4.dp, top = 14.dp),
        )
        Spacer(Modifier.weight(1f))
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.padding(bottom = 34.dp)
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(50))
                    .background(colors.accent)
                    .clickable(onClick = onBack),
        ) {
            Label("Done", 16.sp, colors.onAccent, FontWeight.Bold)
        }
    }
}
