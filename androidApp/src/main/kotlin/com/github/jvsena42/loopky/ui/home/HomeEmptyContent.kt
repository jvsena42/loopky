package com.github.jvsena42.loopky.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.ui.components.LoopkyPrimaryButton
import com.github.jvsena42.loopky.ui.components.LoopkySecondaryButton
import com.github.jvsena42.loopky.ui.kids.LocalKidsMode
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

/**
 * "No decks yet" empty state. Discover is the primary action: a new reader is far likelier to
 * want an existing deck than to author one before they have studied anything. The request link is
 * for the reader who already looked and found nothing — the one neither button helps.
 */
@Composable
fun HomeEmptyContent(
    onImportClick: () -> Unit,
    onDiscoverClick: () -> Unit,
    onRequestDeckClick: () -> Unit = {},
) {
    HomeEmptyCard()
    HomeEmptyActions(
        onImportClick = onImportClick,
        onDiscoverClick = onDiscoverClick,
        onRequestDeckClick = onRequestDeckClick,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun HomeEmptyCard(modifier: Modifier = Modifier) {
    val colors = LoopkyTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 24.dp,
                shape = RoundedCornerShape(28.dp),
                ambientColor = colors.shadowElevationHigh,
                spotColor = colors.shadowElevationHigh,
            )
            .clip(RoundedCornerShape(28.dp))
            .background(colors.surfaceCard)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(colors.accentPrimarySoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = colors.accentPrimary,
                modifier = Modifier.size(48.dp),
            )
        }
        Text(
            text = stringResource(R.string.home_empty_title),
            color = colors.foregroundPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.home_empty_subtitle),
            color = colors.foregroundMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            lineHeight = 21.sp,
        )
    }
}

@Composable
fun HomeEmptyActions(
    onImportClick: () -> Unit,
    onDiscoverClick: () -> Unit,
    onRequestDeckClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LoopkyPrimaryButton(
            label = stringResource(R.string.home_discover_decks),
            onClick = onDiscoverClick,
            modifier = Modifier.testTag("home_discover"),
        )
        LoopkySecondaryButton(
            text = stringResource(R.string.home_import_or_ask_ai),
            onClick = onImportClick,
            modifier = Modifier
                .testTag("home_import_deck")
                .fillMaxWidth(),
        )
        if (!LocalKidsMode.current) {
            TextButton(
                onClick = onRequestDeckClick,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("home_request_deck"),
            ) {
                Text(
                    text = stringResource(R.string.home_request_deck_link),
                    color = colors.accentPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Preview
@Composable
private fun HomeEmptyContentPreview() {
    LoopkyTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LoopkyTheme.colors.surfacePrimary)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            HomeEmptyContent(
                onImportClick = {},
                onDiscoverClick = {},
            )
        }
    }
}
