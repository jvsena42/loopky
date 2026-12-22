package com.github.jvsena42.loopky.ui.nav

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import com.github.jvsena42.loopky.presentation.profile.FollowSource
import com.github.jvsena42.loopky.ui.backup.BackupReminderRoute
import com.github.jvsena42.loopky.ui.community.CommunityNavigation
import com.github.jvsena42.loopky.ui.community.CommunityRoute
import com.github.jvsena42.loopky.ui.decks.DecksRoute
import com.github.jvsena42.loopky.ui.discover.DiscoverRoute
import com.github.jvsena42.loopky.ui.home.HomeRoute
import com.github.jvsena42.loopky.ui.importflow.CreateDeckNavigation
import com.github.jvsena42.loopky.ui.kids.LocalKidsMode
import com.github.jvsena42.loopky.ui.layout.screenEdges
import com.github.jvsena42.loopky.ui.layout.windowWidthClass
import com.github.jvsena42.loopky.ui.profile.ProfileRoute
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
    /**
     * Nobody is signed in — this is where a launch with no session lands, ahead of onboarding.
     *
     * Discover is the whole shell in that case, with no tab bar at all. Today, Decks and Profile
     * are each a view onto a library, a review queue and an identity that do not exist yet, so a
     * guest tab set of four would be one working destination and three apologies. What replaces
     * them is the banner at the top of Discover, which is a way *in* rather than a wall.
     */
    isGuest: Boolean = false,
    /** Leave the guest shell for the sign-in flow. */
    onSignIn: () -> Unit = {},
    onNavigateDeckDetail: (deckId: String, author: String?) -> Unit = { _, _ -> },
    onNavigateCreateDeck: () -> Unit = {},
    onNavigateImport: () -> Unit = {},
    onNavigateImportFile: () -> Unit = {},
    onNavigateAskAi: () -> Unit = {},
    onNavigateStudy: (String?) -> Unit = {},
    onNavigateProfile: (String) -> Unit = {},
    onNavigateSettings: () -> Unit = {},
    onNavigateSessions: () -> Unit = {},
    onNavigateFollows: (pubky: String, source: FollowSource) -> Unit = { _, _ -> },
    onNavigateRecap: (year: Int) -> Unit = {},
    onNavigateCommunityThread: (uri: String) -> Unit = {},
    /** "Make this deck" on a Community request: the file import, answering it. */
    onNavigateMakeDeck: (request: String) -> Unit = {},
    /** Opens the backup menu, from Profile's card or the daily reminder sheet. */
    onBackUpNow: () -> Unit = {},
    onSignOut: () -> Unit = {},
) {
    if (isGuest) {
        DiscoverRoute(
            isGuest = true,
            onSignIn = onSignIn,
            onOpenProfile = onNavigateProfile,
            onOpenDeck = onNavigateDeckDetail,
        )
        return
    }

    // Kids mode drops Community from the tabs. The pager is keyed on the list and the selection is
    // held as a tab, not a page index, so switching the mode never lands on a neighbouring tab.
    val kidsMode = LocalKidsMode.current
    val tabs = remember(kidsMode) { LoopkyTab.entries.filter { !kidsMode || it != LoopkyTab.COMMUNITY } }
    var lastTab by rememberSaveable { mutableStateOf(LoopkyTab.STUDY) }
    val pagerState = key(tabs) {
        rememberPagerState(initialPage = tabs.indexOf(lastTab).coerceAtLeast(0), pageCount = { tabs.size })
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { lastTab = tabs[it] }
    }
    val scope = rememberCoroutineScope()
    val selectedTab = tabs[pagerState.currentPage.coerceIn(0, tabs.lastIndex)]
    val onTabSelected: (LoopkyTab) -> Unit = { tab ->
        scope.launch { pagerState.animateScrollToPage(tabs.indexOf(tab)) }
    }

    // Wide windows put the destinations down the leading edge instead of across the bottom: five
    // tabs stretched over a landscape tablet leave the content squeezed under a bar it never
    // needed, and the thumb that a bottom bar is designed for isn't where the hand is on a tablet.
    // The rail and the bar are otherwise interchangeable — same tabs, same tags, same callback —
    // so the pager below is written once and neither branch owns it.
    val useRail = windowWidthClass().isExpanded

    BackupReminderRoute(onBackUpNow = onBackUpNow)

    Row(modifier = Modifier.fillMaxSize()) {
        if (useRail) {
            LoopkyNavRail(
                selectedTab = selectedTab,
                onTabSelected = onTabSelected,
                tabs = tabs,
                // Held below the status bar rather than painted behind it. The rail's container is
                // dark and the app runs edge-to-edge with dark status-bar icons, so a full-bleed
                // rail puts a black clock on a black strip; the tab screens beside it already
                // inset themselves the same way, so the cream reads as one continuous top edge.
                modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars),
            )
        }
        Scaffold(
            // The rail already sits inside the start edge's cutout or navigation bar, so the tab
            // screens beside it must not pad for that edge a second time.
            modifier = if (useRail) {
                Modifier.consumeWindowInsets(WindowInsets.screenEdges.only(WindowInsetsSides.Start))
            } else {
                Modifier
            },
            // The tab screens each apply their own insets, less the ones consumed here and below.
            // Zero out the Scaffold's content insets so the status-bar height isn't added twice
            // above each page title.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!useRail) {
                    LoopkyTabBar(
                        selectedTab = selectedTab,
                        onTabSelected = onTabSelected,
                        tabs = tabs,
                    )
                }
            },
        ) { innerPadding ->
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            ) { page ->
                when (tabs[page]) {
                    LoopkyTab.STUDY -> HomeRoute(
                        // The author travels with the id so a followed deck resolves on a cold cache.
                        onOpenDeck = onNavigateDeckDetail,
                        createDeck = CreateDeckNavigation(
                            onAskAi = onNavigateAskAi,
                            onImportFile = onNavigateImportFile,
                            onPaste = onNavigateImport,
                        ),
                        onDiscover = {
                            onTabSelected(LoopkyTab.DISCOVER)
                        },
                        onSeeAllDecks = {
                            onTabSelected(LoopkyTab.DECKS)
                        },
                        onStartStudy = { onNavigateStudy(null) },
                        onOpenRecap = onNavigateRecap,
                        onSignedOut = onSignOut,
                        isVisible = pagerState.settledPage == page && !pagerState.isScrollInProgress,
                    )
                    LoopkyTab.DECKS -> DecksRoute(
                        onDeckClick = onNavigateDeckDetail,
                        createDeck = CreateDeckNavigation(
                            onAskAi = onNavigateAskAi,
                            onImportFile = onNavigateImportFile,
                            onPaste = onNavigateImport,
                        ),
                        onCreateDeckClick = onNavigateCreateDeck,
                    )
                    LoopkyTab.DISCOVER -> DiscoverRoute(
                        onOpenProfile = onNavigateProfile,
                        onOpenDeck = onNavigateDeckDetail,
                        onOpenSessions = onNavigateSessions,
                    )
                    LoopkyTab.COMMUNITY -> CommunityRoute(
                        navigation = CommunityNavigation(
                            openThread = onNavigateCommunityThread,
                            openProfile = onNavigateProfile,
                            openDeck = onNavigateDeckDetail,
                            makeDeck = onNavigateMakeDeck,
                        ),
                    )
                    LoopkyTab.PROFILE -> ProfileRoute(
                        onSignedOut = onSignOut,
                        onOpenSettings = onNavigateSettings,
                        onOpenFollows = onNavigateFollows,
                        onBackUpNow = onBackUpNow,
                    )
                }
            }
        }
    }
}
