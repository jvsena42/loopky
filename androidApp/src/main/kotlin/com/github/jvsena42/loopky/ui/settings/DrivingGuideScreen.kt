package com.github.jvsena42.loopky.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.ui.layout.PaneWidth
import com.github.jvsena42.loopky.ui.layout.StatusBarScrim
import com.github.jvsena42.loopky.ui.layout.contentPane
import com.github.jvsena42.loopky.ui.layout.screenSides
import com.github.jvsena42.loopky.ui.layout.screenTopBottom
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

/** What the car's buttons do, to be read before driving. The car says the same aloud. */
@Composable
fun DrivingGuideScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.surfacePrimary)
                .windowInsetsPadding(WindowInsets.screenSides)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.screenTopBottom)
                .contentPane(PaneWidth.Reading)
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            GuideHeader(onBack = onBack)
            GuideNote(R.string.drive_guide_intro)

            GuideSection(R.string.drive_guide_question_section) {
                GuideRow(Icons.Filled.SkipNext, R.string.drive_guide_next, R.string.drive_guide_hear_answer)
                GuideRow(Icons.Filled.SkipPrevious, R.string.drive_guide_previous, R.string.drive_guide_hear_question)
            }
            GuideSection(R.string.drive_guide_answer_section) {
                GuideRow(
                    icon = Icons.Filled.SkipNext,
                    press = R.string.drive_guide_next,
                    meaning = R.string.drive_guide_knew,
                    grade = R.string.srs_grade_good,
                )
                GuideRow(
                    icon = Icons.Filled.SkipNext,
                    press = R.string.drive_guide_next_twice,
                    meaning = R.string.drive_guide_easy,
                    grade = R.string.srs_grade_easy,
                )
                GuideRow(
                    icon = Icons.Filled.SkipPrevious,
                    press = R.string.drive_guide_previous,
                    meaning = R.string.drive_guide_missed,
                    grade = R.string.srs_grade_again,
                )
                GuideRow(
                    icon = Icons.Filled.SkipPrevious,
                    press = R.string.drive_guide_previous_twice,
                    meaning = R.string.drive_guide_hear_card,
                )
            }
            GuideSection(R.string.drive_guide_any_time_section) {
                GuideRow(Icons.Filled.Pause, R.string.drive_guide_pause, R.string.drive_guide_pause_meaning)
            }

            GuideNote(R.string.drive_guide_paused)
            GuideNote(R.string.drive_guide_silence)
            GuideNote(R.string.drive_guide_languages)
        }
        StatusBarScrim(color = colors.surfacePrimary)
    }
}

@Composable
private fun GuideHeader(onBack: () -> Unit) {
    val colors = LoopkyTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledIconButton(
            onClick = onBack,
            modifier = Modifier
                .size(40.dp)
                .testTag("driving_guide_back"),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.surfaceCard,
                contentColor = colors.foregroundPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.settings_back_content_description),
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = stringResource(R.string.drive_guide_title),
            modifier = Modifier.semantics { heading() },
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.ExtraBold,
            color = colors.foregroundPrimary,
        )
    }
}

@Composable
private fun GuideNote(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = LoopkyTheme.colors.foregroundSecondary,
    )
}

@Composable
private fun GuideSection(@StringRes title: Int, rows: @Composable () -> Unit) {
    val colors = LoopkyTheme.colors
    Text(
        text = stringResource(title),
        modifier = Modifier.semantics { heading() },
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        color = colors.foregroundPrimary,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceSecondary),
    ) {
        rows()
    }
}

@Composable
private fun GuideRow(
    icon: ImageVector,
    @StringRes press: Int,
    @StringRes meaning: Int,
    @StringRes grade: Int? = null,
) {
    val colors = LoopkyTheme.colors
    ListItem(
        headlineContent = {
            Text(
                text = stringResource(press),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.foregroundPrimary,
            )
        },
        supportingContent = {
            Text(text = stringResource(meaning), fontSize = 14.sp, color = colors.foregroundSecondary)
        },
        leadingContent = { Icon(imageVector = icon, contentDescription = null, tint = colors.accentPrimary) },
        trailingContent = grade?.let {
            {
                Text(
                    text = stringResource(it),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.foregroundPrimary,
                )
            }
        },
        colors = settingsRowColors(),
    )
}

@Preview
@Composable
private fun DrivingGuideScreenPreview() {
    LoopkyTheme { DrivingGuideScreen(onBack = {}) }
}
