package com.github.jvsena42.loopky.ui.decks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.HiddenReason
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.StudyFeature
import com.github.jvsena42.loopky.presentation.decks.CardPreviewModel
import com.github.jvsena42.loopky.presentation.decks.DeckDetailEffect
import com.github.jvsena42.loopky.presentation.decks.DeckDetailUiState
import com.github.jvsena42.loopky.presentation.decks.DeckDetailViewModel
import com.github.jvsena42.loopky.ui.components.AuthorRow
import com.github.jvsena42.loopky.ui.components.BlockedAccountNotice
import com.github.jvsena42.loopky.ui.components.CardPreviewRow
import com.github.jvsena42.loopky.ui.components.ExpandableLinkedText
import com.github.jvsena42.loopky.ui.components.LoopkyLoadingScreen
import com.github.jvsena42.loopky.ui.components.LoopkyPrimaryButton
import com.github.jvsena42.loopky.ui.components.ReportSheetHost
import com.github.jvsena42.loopky.ui.components.ReportedAccountNotice
import com.github.jvsena42.loopky.ui.components.ShareLinkSheetHost
import com.github.jvsena42.loopky.ui.components.ShareLinkTarget
import com.github.jvsena42.loopky.ui.components.SharePromptDialog
import com.github.jvsena42.loopky.ui.components.SignInPromptDialog
import com.github.jvsena42.loopky.ui.components.announceReport
import com.github.jvsena42.loopky.ui.components.errorMessage
import com.github.jvsena42.loopky.ui.components.errorTitle
import com.github.jvsena42.loopky.ui.layout.PaneWidth
import com.github.jvsena42.loopky.ui.layout.StatusBarScrim
import com.github.jvsena42.loopky.ui.layout.contentPane
import com.github.jvsena42.loopky.ui.layout.horizontalOnly
import com.github.jvsena42.loopky.ui.layout.screenEdges
import com.github.jvsena42.loopky.ui.layout.windowWidthClass
import com.github.jvsena42.loopky.ui.layout.withoutBottom
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import com.github.jvsena42.loopky.ui.util.label
import com.github.jvsena42.loopky.ui.util.toast
import kotlinx.coroutines.flow.collectLatest
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Composable
fun DeckDetailRoute(
    deckId: String,
    authorPubky: String? = null,
    onBack: () -> Unit = {},
    onEditDeck: (String) -> Unit = {},
    onEditCard: (String, String) -> Unit = { _, _ -> },
    onStudy: (String) -> Unit = {},
    /** Flip through a deck the reader has not kept — no grading, no session. */
    onPreview: (String) -> Unit = {},
    onOpenTag: (String) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    onOpenClone: (String) -> Unit = {},
    /** Leave for the sign-in flow, when a signed-out visitor reaches for an action that writes. */
    onSignIn: () -> Unit = {},
) {
    val viewModel = koinViewModel<DeckDetailViewModel> { parametersOf(deckId, authorPubky) }

    val context = LocalContext.current
    val currentBack by rememberUpdatedState(onBack)
    val currentEditDeck by rememberUpdatedState(onEditDeck)
    val currentEditCard by rememberUpdatedState(onEditCard)
    val currentStudy by rememberUpdatedState(onStudy)
    val currentPreview by rememberUpdatedState(onPreview)
    val currentOpenTag by rememberUpdatedState(onOpenTag)
    val currentOpenProfile by rememberUpdatedState(onOpenProfile)
    val currentOpenClone by rememberUpdatedState(onOpenClone)

    var shareTarget by remember { mutableStateOf<ShareLinkTarget?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                DeckDetailEffect.NavigateBack -> currentBack()
                is DeckDetailEffect.NavigateEditDeck -> currentEditDeck(effect.deckId)
                DeckDetailEffect.NavigateStudy -> currentStudy(deckId)
                DeckDetailEffect.NavigateStudyPreview -> currentPreview(deckId)
                is DeckDetailEffect.Share -> shareTarget = ShareLinkTarget(
                    title = effect.title,
                    link = effect.uri,
                    message = context.getString(R.string.share_deck_body, effect.title, effect.uri),
                    chooserTitle = R.string.share_deck_chooser_title,
                )
                DeckDetailEffect.Deleted -> currentBack()
                DeckDetailEffect.PostDeleteFailed -> context.toast(R.string.deck_detail_delete_post_failed)
                is DeckDetailEffect.Reported -> context.announceReport(effect.blocked, currentBack)
                is DeckDetailEffect.Cloned -> currentOpenClone(effect.deckId)
                DeckDetailEffect.Shared -> context.toast(R.string.share_prompt_posted)
                DeckDetailEffect.ShareFailed -> context.toast(R.string.share_prompt_failed)
            }
        }
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    DeckDetailScreen(
        state = state,
        onOpenTag = currentOpenTag,
        onOpenProfile = currentOpenProfile,
        onBackClick = viewModel::onBackClick,
        onShareClick = viewModel::onShareClick,
        onStudyClick = viewModel::onStudyClick,
        onCardClick = { cardId -> currentEditCard(deckId, cardId) },
        onEditClick = viewModel::onEditClick,
        onDeleteClick = viewModel::onDeleteDeck,
        onReportClick = viewModel::onReportClick,
        onShowAnyway = viewModel::onShowAnyway,
        onConfirmDelete = viewModel::onConfirmDelete,
        onDismissDelete = viewModel::onDismissDelete,
        onToggleFollow = viewModel::onToggleFollow,
        onConfirmClone = viewModel::onConfirmClone,
        onDismissClone = viewModel::onDismissClone,
        onStudyOptionChange = viewModel::onStudyOptionChange,
        onResetStudyOptions = viewModel::onResetStudyOptions,
        onSaveStudyOptions = viewModel::onSaveStudyOptions,
        onCopyFromStudyOptions = viewModel::onCopyFromStudyOptions,
        onDismissStudyOptions = viewModel::onDismissStudyOptions,
        onDismissError = viewModel::onDismissError,
        onRetry = viewModel::onRefresh,
    )

    // Over the loaded deck, which stays fully readable: the manifest and the cards are public
    // records, and only Follow and the copy behind Edit need somewhere to write.
    (state as? DeckDetailUiState.Content)?.signInPrompt?.let { reason ->
        SignInPromptDialog(
            reason = reason,
            onSignIn = {
                viewModel.onDismissSignInPrompt()
                onSignIn()
            },
            onDismiss = viewModel::onDismissSignInPrompt,
        )
    }

    DeletePostDialog(state, onConfirm = viewModel::onConfirmPostDelete, onKeep = viewModel::onKeepPost)

    // Raised by a follow or a clone, over the loaded deck. A clone's navigation waits on it: the
    // screen would otherwise move to the copy and take the unanswered offer with it (#39).
    (state as? DeckDetailUiState.Content)?.sharePrompt?.let { prompt ->
        SharePromptDialog(
            prompt = prompt,
            onConfirm = viewModel::onShareConfirm,
            onDismiss = viewModel::onShareDismiss,
            onNeverAsk = viewModel::onShareNeverAsk,
        )
    }

    DeckReportSheet(state, onDismiss = viewModel::onReportDismiss, onSent = viewModel::onReportSent)

    ShareLinkSheetHost(target = shareTarget, onDismiss = { shareTarget = null })
}

@Composable
private fun DeckReportSheet(state: DeckDetailUiState, onDismiss: () -> Unit, onSent: (Boolean) -> Unit) {
    val deck = (state as? DeckDetailUiState.Content)?.reportingDeck ?: return
    ReportSheetHost(accountPubky = deck.authorPubky, deck = deck, onDismiss = onDismiss, onSent = onSent)
}

@Composable
fun DeckDetailScreen(
    state: DeckDetailUiState,
    onOpenTag: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onStudyClick: () -> Unit,
    /** Null for a deck you do not own — a followed deck's cards are not yours to edit. */
    onCardClick: (String) -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onReportClick: () -> Unit,
    onShowAnyway: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onToggleFollow: () -> Unit,
    onConfirmClone: (String) -> Unit,
    onDismissClone: () -> Unit,
    onStudyOptionChange: (StudyFeature, Boolean) -> Unit,
    onResetStudyOptions: () -> Unit,
    onSaveStudyOptions: () -> Unit,
    onCopyFromStudyOptions: () -> Unit,
    onDismissStudyOptions: () -> Unit,
    onDismissError: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = LoopkyTheme.colors

    when (state) {
        DeckDetailUiState.Loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.surfacePrimary),
            ) {
                LoopkyLoadingScreen(message = stringResource(R.string.deck_detail_loading))
            }
        }

        DeckDetailUiState.Blocked, is DeckDetailUiState.HiddenByReport -> HiddenDeck(
            hiddenReason = (state as? DeckDetailUiState.HiddenByReport)?.reason,
            onBackClick = onBackClick,
            onShowAnyway = onShowAnyway,
        )

        is DeckDetailUiState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.surfacePrimary)
                    .windowInsetsPadding(WindowInsets.screenEdges),
            ) {
                // Without this the screen is a trap: after a deck is deleted the stale tile
                // still opens here, "Deck not found" can never be retried away, and the only
                // way out is the system back gesture.
                HeaderCircleButton(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.deck_detail_back),
                    iconSize = 24.dp,
                    onClick = onBackClick,
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("deck_detail_back"),
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = errorTitle(state.reason),
                        color = colors.foregroundPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = errorMessage(state.reason),
                        color = colors.foregroundMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    // Retrying a deck that no longer exists can only fail again.
                    if (state.canRetry) {
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.deck_detail_retry), color = colors.accentPrimary)
                        }
                    }
                    TextButton(onClick = onBackClick, modifier = Modifier.testTag("deck_detail_back_to_decks")) {
                        Text(
                            text = stringResource(R.string.deck_detail_back_to_decks),
                            color = if (state.canRetry) colors.foregroundMuted else colors.accentPrimary,
                        )
                    }
                }
            }
        }

        is DeckDetailUiState.Content -> {
            DeckDetailContent(
                state = state,
                onOpenTag = onOpenTag,
                onOpenProfile = onOpenProfile,
                onBackClick = onBackClick,
                onShareClick = onShareClick,
                onStudyClick = onStudyClick,
                onCardClick = onCardClick,
                onEditClick = onEditClick,
                onDeleteClick = onDeleteClick,
                onReportClick = onReportClick,
                onToggleFollow = onToggleFollow,
            )
            if (state.showDeleteConfirm) {
                DeleteDeckDialog(
                    deckTitle = state.title,
                    onConfirm = onConfirmDelete,
                    onDismiss = onDismissDelete,
                )
            }
            state.studyOptions?.let { options ->
                StudyOptionsSheet(
                    options = options,
                    onChange = onStudyOptionChange,
                    onReset = onResetStudyOptions,
                    onSave = onSaveStudyOptions,
                    onCopy = onCopyFromStudyOptions,
                    onDismiss = onDismissStudyOptions,
                )
            }
            if (state.showCloneConfirm) {
                CloneDeckDialog(
                    sourceTitle = state.title,
                    cardCount = state.totalCards,
                    isSourceName = state::isSourceName,
                    onConfirm = onConfirmClone,
                    onDismiss = onDismissClone,
                )
            }
            // A failed follow or clone leaves the loaded deck on screen — there is nothing wrong
            // with it, only with the write — so it reports in a dialog rather than an Error state.
            state.errorReason?.let { reason ->
                RecoverableErrorDialog(reason = reason, onDismiss = onDismissError)
            }
            if (state.isDeleting || state.isCloning) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.surfacePrimary),
                ) {
                    LoopkyLoadingScreen(
                        message = stringResource(
                            if (state.isCloning) {
                                R.string.deck_detail_cloning
                            } else {
                                R.string.deck_detail_deleting
                            },
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeckDetailContent(
    state: DeckDetailUiState.Content,
    onOpenTag: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onStudyClick: () -> Unit,
    onCardClick: (String) -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onReportClick: () -> Unit,
    onToggleFollow: () -> Unit,
) {
    val colors = LoopkyTheme.colors

    Scaffold(
        containerColor = colors.surfacePrimary,
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            // *Study* is offered only for a deck you have kept. Grading a deck you are merely
            // browsing would strand review state under something that never reaches your
            // library or your due queue — progress you can neither see nor resume. Keeping the
            // deck is what earns it, so Follow sits up in the header instead, next to the stats
            // it acts on, and this stays a single unambiguous action.
            //
            // On a deck nobody has kept, that same button offers a *preview* instead: a handful
            // of its cards, graded nowhere. It is what makes the deck worth opening for someone
            // who has not signed in — and for a signed-in reader looking at a stranger's deck it
            // is the honest version of the button, since there is nothing of theirs to be due.
            if (state.isOwned || state.isFollowing || state.canPreview) {
                LoopkyPrimaryButton(
                    label = studyCtaLabel(state),
                    onClick = onStudyClick,
                    // Nothing due and nothing unseen means this button leads straight to
                    // "All done!" — a primary CTA whose only outcome is a dead end (#101 §8).
                    // A preview always has cards, or canPreview would be false.
                    enabled = state.canStudy || state.canPreview,
                    // Floating over the list rather than a bar under it: as a bar it reserved a
                    // strip of every screenful, and the card list ended above it instead of
                    // running to the bottom of the window. It keeps its full width — the pill is
                    // the screen's one action, and shrunk to its label it reads as a chip.
                    modifier = Modifier
                        .contentPane(PaneWidth.Reading)
                        .padding(horizontal = 20.dp)
                        .testTag("deck_study"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = colors.foregroundOnAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        if (windowWidthClass().isExpanded) {
            WideDeckDetail(
                state = state,
                onOpenTag = onOpenTag,
                onOpenProfile = onOpenProfile,
                onBackClick = onBackClick,
                onShareClick = onShareClick,
                onCardClick = onCardClick,
                onEditClick = onEditClick,
                onDeleteClick = onDeleteClick,
                onReportClick = onReportClick,
                onToggleFollow = onToggleFollow,
                // The header bar stays pinned below the status bar; the panes under it run to the
                // bottom edge and pad for the navigation bar themselves.
                modifier = Modifier.padding(innerPadding.withoutBottom()),
            )
            return@Scaffold
        }
        // A LazyColumn rather than a scrolling Column: the card list below is as long as the
        // deck, and a 500-card deck would otherwise compose every row up front.
        // The insets go in contentPadding, not around the list, so the list runs under the bars.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding.horizontalOnly())
                .consumeWindowInsets(innerPadding)
                // Card rows are front-and-back pairs. Given a landscape tablet's full width they
                // put the prompt at one edge and the answer at the other, which is unreadable as
                // a pair — and the cover art above them becomes a letterbox.
                .contentPane(PaneWidth.Reading)
                .testTag("deck_detail_content"),
            // The floating button reserves no height of its own, so the list has to leave it
            // room — without this the last card row sits under the pill and cannot be read.
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp + innerPadding.calculateTopPadding(),
                bottom = STUDY_CTA_CLEARANCE + innerPadding.calculateBottomPadding(),
            ),
        ) {
            // Everything above the card list is a fixed set of sections that are on screen
            // together anyway, so they stay in one item and keep their shared 20.dp rhythm.
            item(key = "header") {
                DeckDetailHeader(
                    state = state,
                    showHeaderBar = true,
                    onOpenTag = onOpenTag,
                    onOpenProfile = onOpenProfile,
                    onBackClick = onBackClick,
                    onShareClick = onShareClick,
                    onEditClick = onEditClick,
                    onDeleteClick = onDeleteClick,
                    onReportClick = onReportClick,
                    onToggleFollow = onToggleFollow,
                )
            }

            // Cards. Shown for decks you don't own too — being able to look through the cards
            // before studying is what makes a shared deck worth opening.
            item(key = "cards_heading") {
                CardsHeading(
                    count = state.cardPreviews.size,
                    modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
                )
            }

            if (state.cardPreviews.isEmpty()) {
                item(key = "cards_empty") {
                    CardsEmptyState(isOwned = state.isOwned)
                }
            } else {
                items(state.cardPreviews, key = { it.id }) { card ->
                    CardPreviewRow(
                        frontText = card.frontText,
                        backText = card.backText,
                        frontImageRef = card.frontImageRef,
                        deckId = state.deckId,
                        // The deck's author, not the reader — a followed deck's blobs live on
                        // their pubky.
                        authorPubky = state.author.pubky,
                        // Only on a deck you own: these rows look like cards and did nothing at
                        // all, while the only way to reach a card was Edit deck → the same row.
                        onClick = if (state.isOwned) {
                            { onCardClick(card.id) }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("deck_card_row"),
                    )
                }
            }
        }
        StatusBarScrim(color = colors.surfacePrimary)
    }
}

/** Room under the card list for the floating Study pill, so the last row clears it. */
private val STUDY_CTA_CLEARANCE = 96.dp

@Composable
internal fun CardsHeading(count: Int, modifier: Modifier = Modifier) {
    val colors = LoopkyTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.deck_detail_cards_heading),
            color = colors.foregroundPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.W800,
        )
        Text(
            text = "$count",
            color = colors.foregroundMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.W700,
        )
    }
}

@Composable
internal fun CardsEmptyState(isOwned: Boolean) {
    val colors = LoopkyTheme.colors
    Text(
        text = if (isOwned) {
            stringResource(R.string.deck_detail_cards_empty_owned)
        } else {
            stringResource(R.string.deck_detail_cards_empty_foreign)
        },
        color = colors.foregroundMuted,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("deck_cards_empty"),
    )
}

/**
 * Follow/Following pill for a deck you don't own — since #254 the *only* action there.
 *
 * Clone used to sit beside it as an equal choice, which asked a reader who had just found a deck
 * to decide between two words whose difference they had no reason to know yet. The copy now lives
 * behind Edit, where the difference is the question being asked. The alpha while pending matches
 * [AuthorRow]'s author-follow pill — the same optimistic flip.
 */
@Composable
internal fun FollowDeckButton(
    isFollowing: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    // A Material Button rather than a hand-rolled Box: it sits next to LoopkyPrimaryButton, and a
    // padded Box does not agree with Material's own button metrics — the two pills came out
    // different heights. Same component, same shape, same type scale; only the tint differs, which
    // is the native-first rule (brand tokens *on* the native component).
    Button(
        onClick = onClick,
        modifier = modifier.testTag("deck_follow"),
        enabled = !isPending,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFollowing) colors.accentSecondarySoft else colors.accentSecondary,
            contentColor = if (isFollowing) colors.accentSecondary else colors.foregroundOnAccent,
            // Dimmed while the write is in flight, not greyed out: the state has already flipped
            // optimistically, so it must still read as the state it is claiming.
            disabledContainerColor = (
                if (isFollowing) colors.accentSecondarySoft else colors.accentSecondary
                ).copy(alpha = FOLLOW_PENDING_ALPHA),
            disabledContentColor = (
                if (isFollowing) colors.accentSecondary else colors.foregroundOnAccent
                ).copy(alpha = FOLLOW_PENDING_ALPHA),
        ),
        contentPadding = ButtonDefaults.ContentPadding,
    ) {
        // Icon + label, matching the Clone pill beside it — a bare word next to an iconed button
        // read as the lesser of the two. Check vs Add also carries the state on its own, so the
        // Follow/Following flip is legible without reading the label.
        Icon(
            imageVector = if (isFollowing) Icons.Default.Check else Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.size(10.dp))
        Text(
            text = stringResource(
                if (isFollowing) R.string.deck_detail_following else R.string.deck_detail_follow,
            ),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * Cover in priority order: remote URL → homeserver blob (Base64 bytes loaded by the ViewModel) →
 * the accent-soft emoji box. Coil renders both a URL string and a decoded [ByteArray] directly.
 */
@OptIn(ExperimentalEncodingApi::class)
@Composable
internal fun CoverSection(
    coverEmoji: String,
    coverImageUrl: String?,
    coverImageBase64: String?,
    isOwned: Boolean,
) {
    val colors = LoopkyTheme.colors
    val coverHeight = if (isOwned) 120.dp else 160.dp
    val emojiSize = if (isOwned) 64.sp else 80.sp

    val coverModel: Any? = remember(coverImageUrl, coverImageBase64) {
        when {
            !coverImageUrl.isNullOrEmpty() -> coverImageUrl
            !coverImageBase64.isNullOrEmpty() -> runCatching { Base64.decode(coverImageBase64) }.getOrNull()
            else -> null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(coverHeight)
            .clip(RoundedCornerShape(28.dp))
            .background(colors.accentPrimarySoft),
        contentAlignment = Alignment.Center,
    ) {
        if (coverModel != null) {
            AsyncImage(
                model = coverModel,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = coverEmoji,
                fontSize = emojiSize,
            )
        }
    }
}

/**
 * A publish that died part-way leaves the deck claimed but short of cards. The count comes from
 * the manifest, so without this the deck looks complete while holding fewer cards than it says.
 */
@Composable
internal fun IncompleteWarning() {
    val colors = LoopkyTheme.colors
    Text(
        text = stringResource(R.string.deck_incomplete_warning),
        fontSize = 13.sp,
        color = colors.srsAgain,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
internal fun OwnedBadgeRow() {
    val colors = LoopkyTheme.colors
    // The "last studied" date is not tracked yet, so only the library badge is shown for now.
    AssistChip(
        onClick = {},
        label = {
            Text(
                text = stringResource(R.string.deck_detail_in_your_library),
                fontSize = 11.sp,
                fontWeight = FontWeight.W700,
                letterSpacing = 0.5.sp,
            )
        },
        shape = RoundedCornerShape(50),
        colors = AssistChipDefaults.assistChipColors(
            containerColor = colors.srsGood,
            labelColor = colors.foregroundOnAccent,
        ),
        border = null,
    )
}

@Composable
internal fun TitleSection(title: String, description: String?) {
    val colors = LoopkyTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = colors.foregroundPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.W800,
        )
        if (!description.isNullOrBlank()) {
            ExpandableLinkedText(
                text = description,
                color = colors.foregroundSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier.testTag("deck_detail_description"),
            )
        }
    }
}

/** A deck by a blocked account, or one a followee reported: nothing of it, and a way back. */
@Composable
private fun HiddenDeck(hiddenReason: HiddenReason?, onBackClick: () -> Unit, onShowAnyway: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LoopkyTheme.colors.surfacePrimary)
            .windowInsetsPadding(WindowInsets.screenEdges),
    ) {
        HeaderCircleButton(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.deck_detail_back),
            iconSize = 24.dp,
            onClick = onBackClick,
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("deck_detail_back"),
        )
        val noticeModifier = Modifier
            .align(Alignment.Center)
            .contentPane(PaneWidth.Focused)
            .padding(20.dp)
        if (hiddenReason == null) {
            BlockedAccountNotice(modifier = noticeModifier.testTag("deck_detail_blocked"))
        } else {
            ReportedAccountNotice(
                reason = hiddenReason,
                onShowAnyway = onShowAnyway,
                modifier = noticeModifier.testTag("deck_detail_reported"),
            )
        }
    }
}

@Preview
@Composable
private fun DeckDetailScreenPreview() {
    LoopkyTheme {
        DeckDetailScreen(
            onOpenTag = {},
            onOpenProfile = {},
            state = DeckDetailUiState.Content(
                deckId = "deck1",
                title = "Spanish Essentials",
                description = "Core vocabulary for everyday conversations.",
                coverEmoji = "🇪🇸",
                author = PubkyIdentity("abcdef123456xyz", "Alex", avatarUrl = null, bio = null),
                isOwned = true,
                tags = listOf("language", "spanish", "beginner"),
                totalCards = 42,
                dueLabel = "8",
                newCards = 12,
                masteredPercent = "65%",
                listenEnabled = true,
                speakEnabled = true,
                typeEnabled = true,
                reverseEnabled = true,
                cardPreviews = listOf(
                    CardPreviewModel(id = "c1", frontText = "Hola", backText = "Hello"),
                    CardPreviewModel(id = "c2", frontText = "Gracias", backText = "Thank you"),
                    CardPreviewModel(id = "c3", frontText = "Adiós", backText = "Goodbye"),
                ),
            ),
            onBackClick = {},
            onShareClick = {},
            onStudyClick = {},
            onCardClick = {},
            onEditClick = {},
            onDeleteClick = {},
            onReportClick = {},
            onShowAnyway = {},
            onConfirmDelete = {},
            onDismissDelete = {},
            onToggleFollow = {},
            onConfirmClone = {},
            onDismissClone = {},
            onStudyOptionChange = { _, _ -> },
            onResetStudyOptions = {},
            onSaveStudyOptions = {},
            onCopyFromStudyOptions = {},
            onDismissStudyOptions = {},
            onDismissError = {},
            onRetry = {},
        )
    }
}

@Preview
@Composable
private fun DeckDetailEmptyCardsPreview() {
    LoopkyTheme {
        DeckDetailScreen(
            onOpenTag = {},
            onOpenProfile = {},
            state = DeckDetailUiState.Content(
                deckId = "deck2",
                title = "Kanji N5",
                description = null,
                coverEmoji = "🇯🇵",
                author = PubkyIdentity("zyxwvu987654abc", "Mei", avatarUrl = null, bio = null),
                isOwned = false,
                isFollowing = true,
                followerCount = 12,
                clonedCount = 3,
                tags = listOf("japanese"),
                totalCards = 0,
                dueLabel = "0",
                newCards = 0,
                canStudy = false,
                masteredPercent = "—",
                // Only two on, so the preview also shows the row leaving out what the author
                // did not enable.
                listenEnabled = true,
                reverseEnabled = true,
                cardPreviews = emptyList(),
            ),
            onBackClick = {},
            onShareClick = {},
            onStudyClick = {},
            onCardClick = {},
            onEditClick = {},
            onDeleteClick = {},
            onReportClick = {},
            onShowAnyway = {},
            onConfirmDelete = {},
            onDismissDelete = {},
            onToggleFollow = {},
            onConfirmClone = {},
            onDismissClone = {},
            onStudyOptionChange = { _, _ -> },
            onResetStudyOptions = {},
            onSaveStudyOptions = {},
            onCopyFromStudyOptions = {},
            onDismissStudyOptions = {},
            onDismissError = {},
            onRetry = {},
        )
    }
}

/** Matches AuthorRow's follow pill: dimmed while the write is in flight, not disabled-looking. */
private const val FOLLOW_PENDING_ALPHA = 0.5f
