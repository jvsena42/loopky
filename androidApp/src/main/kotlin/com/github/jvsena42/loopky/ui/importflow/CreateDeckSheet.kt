package com.github.jvsena42.loopky.ui.importflow

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.ui.kids.LocalKidsMode
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateDeckSheet(
    navigation: CreateDeckNavigation,
    onAskCommunity: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceCard,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        // A sheet is its own window, so the activity's `testTagsAsResourceId` does not reach it.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        // Each row closes the sheet before acting, so the back gesture from the next screen lands
        // on Home or Library rather than on a sheet still open behind it.
        CreateDeckSheetContent(
            onAskAi = { onDismiss(); navigation.onAskAi() },
            onImportFile = { onDismiss(); navigation.onImportFile() },
            onPaste = { onDismiss(); navigation.onPaste() },
            onAskCommunity = { onDismiss(); onAskCommunity() },
        )
    }
}

@Composable
private fun CreateDeckSheetContent(
    onAskAi: () -> Unit,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onAskCommunity: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("create_deck_sheet")
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.create_deck_cta),
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            color = colors.foregroundPrimary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        CreateDeckRow("🤖", stringResource(R.string.create_deck_ask_ai), "create_deck_ask_ai", onAskAi)
        CreateDeckRow("📄", stringResource(R.string.decks_import_file_cta), "create_deck_import_file", onImportFile)
        CreateDeckRow("📋", stringResource(R.string.create_deck_paste), "create_deck_paste", onPaste)
        // A request is a Community post, and Kids mode hides Community.
        if (!LocalKidsMode.current) {
            CreateDeckRow(
                "💬",
                stringResource(R.string.create_deck_ask_community),
                "create_deck_ask_community",
                onAskCommunity,
            )
        }
    }
}

@Composable
private fun CreateDeckRow(emoji: String, label: String, tag: String, onClick: () -> Unit) {
    val colors = LoopkyTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surfacePrimary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.accentPrimarySoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = emoji, fontSize = 20.sp)
        }
        Text(
            text = label,
            color = colors.foregroundPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.foregroundMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Preview
@Composable
private fun CreateDeckSheetPreview() {
    LoopkyTheme {
        Box(Modifier.background(LoopkyTheme.colors.surfaceCard)) {
            CreateDeckSheetContent(onAskAi = {}, onImportFile = {}, onPaste = {}, onAskCommunity = {})
        }
    }
}
