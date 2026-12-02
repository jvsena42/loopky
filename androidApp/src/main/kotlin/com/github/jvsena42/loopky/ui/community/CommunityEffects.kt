package com.github.jvsena42.loopky.ui.community

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.ErrorReason
import com.github.jvsena42.loopky.presentation.community.CommunityEffect
import com.github.jvsena42.loopky.ui.components.errorMessage
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import com.github.jvsena42.loopky.ui.util.openUrl
import com.github.jvsena42.loopky.ui.util.toast
import com.github.jvsena42.loopky.ui.util.truncatedPubky
import kotlinx.coroutines.flow.Flow

/** Where the Community screens leave to. */
data class CommunityNavigation(
    val openThread: (uri: String) -> Unit,
    val openProfile: (pubky: String) -> Unit,
    val openDeck: (deckId: String, author: String) -> Unit,
    /** The Anki + AI import, answering the request at [request]. */
    val makeDeck: (request: String) -> Unit,
    /** The thread itself went away: its root was deleted. */
    val leave: () -> Unit = {},
)

/** The one-off things a Community screen is asked to do, and the dialog one of them raises. */
@Stable
internal class CommunityEffectState {
    var pubkyAppOffer by mutableStateOf<CommunityEffect.OfferPubkyAppProfile?>(null)
    var failure by mutableStateOf<ErrorReason?>(null)
}

@Composable
internal fun CollectCommunityEffects(effects: Flow<CommunityEffect>, navigation: CommunityNavigation) {
    val state = remember { CommunityEffectState() }
    val context = LocalContext.current
    val nav by rememberUpdatedState(navigation)
    LaunchedEffect(effects) {
        effects.collect { effect ->
            when (effect) {
                is CommunityEffect.OpenThread -> nav.openThread(effect.uri.value)
                is CommunityEffect.OpenProfile -> nav.openProfile(effect.pubky)
                is CommunityEffect.OfferPubkyAppProfile -> state.pubkyAppOffer = effect
                is CommunityEffect.OpenDeck -> nav.openDeck(effect.deckId, effect.authorPubky)
                is CommunityEffect.MakeDeck -> nav.makeDeck(effect.request.value)
                CommunityEffect.LoadFailed -> context.toast(R.string.community_load_failed)
                is CommunityEffect.ActionFailed -> state.failure = effect.reason
                CommunityEffect.PostDeleted -> context.toast(R.string.community_deleted)
                CommunityEffect.ThreadGone -> nav.leave()
            }
        }
    }
    state.failure?.let { reason ->
        val message = errorMessage(reason)
        LaunchedEffect(reason, message) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            state.failure = null
        }
    }
    state.pubkyAppOffer?.let { offer ->
        PubkyAppProfileDialog(
            pubky = offer.pubky,
            onOpen = {
                state.pubkyAppOffer = null
                context.openUrl(offer.url)
            },
            onDismiss = { state.pubkyAppOffer = null },
        )
    }
}

/** [pubky] has no Loopky profile: ask before leaving the app for pubky.app. */
@Composable
private fun PubkyAppProfileDialog(pubky: String, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val colors = LoopkyTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceCard,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = {
            Text(
                text = stringResource(R.string.community_pubky_app_title),
                color = colors.foregroundPrimary,
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.community_pubky_app_body, truncatedPubky(pubky)),
                color = colors.foregroundSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onOpen, modifier = Modifier.testTag("community_pubky_app_open")) {
                Text(
                    text = stringResource(R.string.community_pubky_app_open),
                    color = colors.accentPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("community_pubky_app_cancel")) {
                Text(stringResource(R.string.community_cancel), color = colors.foregroundMuted)
            }
        },
    )
}
