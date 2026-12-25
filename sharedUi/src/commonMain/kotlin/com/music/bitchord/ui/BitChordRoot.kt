package com.music.bitchord.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource as composeStringResource
import com.music.bitchord.auth.AuthUi
import com.music.bitchord.auth.WebSessionMode
import com.music.bitchord.auth.WebSessionScreen
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.UiState
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.explore
import com.music.bitchord.sharedui.resources.home
import com.music.bitchord.sharedui.resources.library
import com.music.bitchord.sharedui.resources.radio
import com.music.bitchord.sharedui.resources.search
import com.music.bitchord.sharedui.resources.settings
import com.music.bitchord.ui.components.BottomTab
import com.music.bitchord.ui.components.FloatingBottomBar
import com.music.bitchord.ui.components.FrostedTopBar
import com.music.bitchord.ui.components.TopBarAccountButton
import com.music.bitchord.ui.components.TopBarDownloadButton
import com.music.bitchord.ui.components.topBarContentPadding
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.navigation.AppNavigator
import com.music.bitchord.ui.navigation.AppRoute
import com.music.bitchord.ui.screens.ExploreScreen
import com.music.bitchord.ui.screens.HomeScreen
import com.music.bitchord.ui.screens.LibraryScreen
import com.music.bitchord.ui.screens.MixesScreen
import com.music.bitchord.ui.screens.SearchScreen
import com.music.bitchord.ui.screens.SettingsChoicePage
import com.music.bitchord.ui.screens.SettingsScreen
import com.music.bitchord.ui.theme.BitChordTheme
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.MutableStateFlow

private const val TAB_HOME = 0
private const val TAB_EXPLORE = 1
private const val TAB_RADIO = 2
private const val TAB_LIBRARY = 3
private const val TAB_SEARCH = 4

/**
 * The root the iOS app mounts: [BitChordTheme], the five shared pages behind
 * the real [FloatingBottomBar], the floating [FrostedTopBar] with the account
 * affordance that opens Settings, and the settings stack over the tabs.
 *
 * Android keeps drawing [com.music.bitchord.MainActivity]'s own root (the
 * full `BitChordApp`) until the MainViewModel wave moves that wiring here —
 * both roots draw these same sharedUi screens. Until that wave, the tabs are
 * fed [UiState.Loading] skeletons and the settings rows whose pages still
 * live app-side answer with the standing no-op; the real data feeds grow in
 * behind each E4 wave, and every callback here is answered as that wiring
 * lands.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BitChordRoot() {
    BitChordTheme {
        var selectedTab by rememberSaveable { mutableIntStateOf(TAB_HOME) }
        val hazeState = remember { HazeState() }
        val homeList = rememberLazyListState()
        val exploreList = rememberLazyListState()
        val mixesList = rememberLazyListState()
        val libraryList = rememberLazyListState()
        val searchList = rememberLazyListState()
        val pull = rememberPullToRefreshState()
        // The two settings FloatingBottomBar reads; real feeds arrive with the
        // settings wave, false is the honest standing answer until then.
        val reduceDynamicBlur = remember { MutableStateFlow(false) }
        val reduceAnimation = remember { MutableStateFlow(false) }

        // The one back stack: settings and its pages push over the tabs. No
        // release pages exist here yet, so depth is pinned at zero and pop
        // never defers to a detail stack.
        val navigator = remember {
            AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = { })
        }
        val entry = navigator.visibleEntry()

        // The in-app browser, up over everything — Android's `webSession`
        // state in its own root. Signed-in and account answer from the auth
        // host: the standing host is signed out until a capture persists.
        var webSession by remember { mutableStateOf<WebSessionMode?>(null) }
        val signedIn by AuthUi.host.signedIn.collectAsStateWithLifecycle()
        val account by AuthUi.host.account.collectAsStateWithLifecycle()

        val tabs = listOf(
            BottomTab(composeStringResource(Res.string.home), BitChordIcons.Home),
            BottomTab(composeStringResource(Res.string.explore), BitChordIcons.TabExplore),
            BottomTab(composeStringResource(Res.string.radio), BitChordIcons.TabRadio),
            BottomTab(composeStringResource(Res.string.library), BitChordIcons.TabLibrary),
            BottomTab(composeStringResource(Res.string.search), BitChordIcons.TabSearch),
        )
        val homeLabel = composeStringResource(Res.string.home)
        val radioLabel = composeStringResource(Res.string.radio)

        val activeList = when (selectedTab) {
            TAB_HOME -> homeList
            TAB_EXPLORE -> exploreList
            TAB_RADIO -> mixesList
            TAB_LIBRARY -> libraryList
            else -> searchList
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val windowWidth: Dp = maxWidth
            val direction = LocalLayoutDirection.current

            Box(Modifier.fillMaxSize()) {
                Scaffold(
                    bottomBar = {
                        FloatingBottomBar(
                            tabs = tabs,
                            selectedIndex = selectedTab,
                            onTabSelected = { selectedTab = it },
                            hazeState = hazeState,
                            reduceDynamicBlurFlow = reduceDynamicBlur,
                            reduceAnimationFlow = reduceAnimation,
                            liquidGlass = false,
                        )
                    },
                ) { inner ->
                    // The bar floats over the page rather than sitting in a
                    // Scaffold slot, so the clearance is measured from the
                    // bar's own number — as MainActivity's listPadding does.
                    val contentPadding = PaddingValues(
                        top = topBarContentPadding(),
                        bottom = inner.calculateBottomPadding(),
                        start = inner.calculateStartPadding(direction),
                        end = inner.calculateEndPadding(direction),
                    )
                    val pagePadding = PaddingValues(
                        top = topBarContentPadding(),
                        bottom = inner.calculateBottomPadding(),
                    )

                    when {
                        entry == null -> when (selectedTab) {
                            TAB_HOME -> HomeScreen(
                                state = UiState.Loading,
                                listState = homeList,
                                onItemClick = { _, _ -> },
                                onRetry = {},
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                                title = homeLabel,
                            )

                            TAB_EXPLORE -> ExploreScreen(
                                state = UiState.Loading,
                                listState = exploreList,
                                onCategoryClick = {},
                                onRetry = {},
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                            )

                            TAB_RADIO -> MixesScreen(
                                title = radioLabel,
                                state = UiState.Loading,
                                signedIn = signedIn,
                                listState = mixesList,
                                onItemClick = {},
                                onRetry = {},
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                            )

                            TAB_LIBRARY -> LibraryScreen(
                                signedIn = signedIn,
                                state = UiState.Loading,
                                listState = libraryList,
                                onShelfItemClick = {},
                                onShelfItemLongPress = {},
                                onNewPlaylist = {},
                                onShowAll = {},
                                replay = {},
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                onRetry = {},
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                                links = emptyList(),
                                deviceItems = emptyList(),
                            )

                            else -> SearchScreen(
                                query = "",
                                onQueryChange = {},
                                filter = SearchFilter.ALL,
                                currentSong = null,
                                isPlaying = false,
                                onFilterChange = {},
                                results = null,
                                loadingMore = false,
                                onLoadMore = {},
                                listState = searchList,
                                scrollResetTrigger = 0,
                                focusRequested = false,
                                onFocusHandled = {},
                                onSongClick = { _, _ -> },
                                onSongLongPress = {},
                                onSongSwipe = {},
                                onTopResultPlay = {},
                                onTopResultPlaylist = {},
                                onBrowseClick = {},
                                history = emptyList(),
                                suggestions = emptyList(),
                                typeaheadResults = emptyList(),
                                onSubmit = {},
                                onSuggestionClick = {},
                                onHistoryClick = {},
                                onHistoryRemove = {},
                                onHistoryClear = {},
                                contentPadding = PaddingValues(
                                    bottom = inner.calculateBottomPadding(),
                                    start = inner.calculateStartPadding(direction),
                                    end = inner.calculateEndPadding(direction),
                                ),
                                topPadding = topBarContentPadding(),
                            )
                        }

                        entry.route == AppRoute.Settings || entry.route is AppRoute.SettingsSection ->
                            SettingsScreen(
                                windowWidth = windowWidth,
                                signedIn = signedIn,
                                account = account,
                                // The app-side sub-pages wire in behind their
                                // own waves; the rows are the settings parity
                                // this root ships with.
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                onSignOut = { AuthUi.host.signOut() },
                                onAccountScrobbling = {},
                                onEqualizer = {},
                                onOpenReplay = {},
                                onDriveBackup = {},
                                onLyricsSources = {},
                                onCustomizeHome = {},
                                onTranslationLanguage = {},
                                onSources = {},
                                onListenTogether = {},
                                onWearOs = {},
                                onSpotifyCanvasAuth = {},
                                onAppLanguage = {},
                                onEditSignatureApi = {},
                                onConfirmBitPerfect = {},
                                onConfirmFixedVolume = {},
                                contentPadding = pagePadding,
                                section = (entry.route as? AppRoute.SettingsSection)?.category,
                                onOpenSection = { navigator.push(AppRoute.SettingsSection(it)) },
                                onOpenChoice = { navigator.push(AppRoute.SettingsChoice(it)) },
                            )

                        entry.route is AppRoute.SettingsChoice ->
                            SettingsChoicePage(
                                choice = (entry.route as AppRoute.SettingsChoice).choice,
                                onChosen = { navigator.pop() },
                                onConfirmBitPerfect = {},
                                contentPadding = pagePadding,
                            )

                        // Routes whose pages still live app-side never get
                        // pushed from here — their settings rows hold the
                        // standing no-op until the routes wave moves them.
                        // The tab shows underneath rather than a blank page.
                        else -> when (selectedTab) {
                            TAB_HOME -> HomeScreen(
                                state = UiState.Loading,
                                listState = homeList,
                                onItemClick = { _, _ -> },
                                onRetry = {},
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                                title = homeLabel,
                            )

                            TAB_EXPLORE -> ExploreScreen(
                                state = UiState.Loading,
                                listState = exploreList,
                                onCategoryClick = {},
                                onRetry = {},
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                            )

                            TAB_RADIO -> MixesScreen(
                                title = radioLabel,
                                state = UiState.Loading,
                                signedIn = signedIn,
                                listState = mixesList,
                                onItemClick = {},
                                onRetry = {},
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                            )

                            TAB_LIBRARY -> LibraryScreen(
                                signedIn = signedIn,
                                state = UiState.Loading,
                                listState = libraryList,
                                onShelfItemClick = {},
                                onShelfItemLongPress = {},
                                onNewPlaylist = {},
                                onShowAll = {},
                                replay = {},
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                onRetry = {},
                                refreshing = false,
                                onRefresh = {},
                                pullState = pull,
                                contentPadding = contentPadding,
                                links = emptyList(),
                                deviceItems = emptyList(),
                            )

                            else -> SearchScreen(
                                query = "",
                                onQueryChange = {},
                                filter = SearchFilter.ALL,
                                currentSong = null,
                                isPlaying = false,
                                onFilterChange = {},
                                results = null,
                                loadingMore = false,
                                onLoadMore = {},
                                listState = searchList,
                                scrollResetTrigger = 0,
                                focusRequested = false,
                                onFocusHandled = {},
                                onSongClick = { _, _ -> },
                                onSongLongPress = {},
                                onSongSwipe = {},
                                onTopResultPlay = {},
                                onTopResultPlaylist = {},
                                onBrowseClick = {},
                                history = emptyList(),
                                suggestions = emptyList(),
                                typeaheadResults = emptyList(),
                                onSubmit = {},
                                onSuggestionClick = {},
                                onHistoryClick = {},
                                onHistoryRemove = {},
                                onHistoryClear = {},
                                contentPadding = PaddingValues(
                                    bottom = inner.calculateBottomPadding(),
                                    start = inner.calculateStartPadding(direction),
                                    end = inner.calculateEndPadding(direction),
                                ),
                                topPadding = topBarContentPadding(),
                            )
                        }
                    }
                }

                // Drawn over the pages, as MainActivity draws it: transparent
                // backdrop, floating circular controls, title only once the
                // page under it has scrolled.
                FrostedTopBar(
                    title = when (val route = entry?.route) {
                        AppRoute.Settings -> composeStringResource(Res.string.settings)
                        is AppRoute.SettingsSection -> composeStringResource(route.category.title)
                        is AppRoute.SettingsChoice -> composeStringResource(route.choice.title)
                        else -> tabs[selectedTab].label
                    },
                    scrolled = {
                        activeList.firstVisibleItemIndex > 0 ||
                            activeList.firstVisibleItemScrollOffset > 24
                    },
                    transparentBackdrop = true,
                    artworkPageChrome = true,
                    backButtonHazeState = hazeState,
                    onBack = if (entry != null) {
                        { navigator.pop() }
                    } else {
                        null
                    },
                    pullFraction = { pull.distanceFraction },
                    actions = {
                        if (entry?.route != AppRoute.Downloads) {
                            TopBarDownloadButton(onClick = { navigator.push(AppRoute.Downloads) })
                        }
                        // Signed out — as Android's own bar is until a session
                        // exists — the person glyph, tapping through to the
                        // Settings where the account lives.
                        TopBarAccountButton(
                            account = account,
                            onClick = { navigator.push(AppRoute.Settings) },
                        )
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                // The browser page Android raises over its whole root, with
                // the same landing on acceptance: clear the stack and open
                // Library, where the signed-in listener's music lives.
                webSession?.let { mode ->
                    WebSessionScreen(
                        mode = mode,
                        onClosed = { webSession = null },
                        onSignedIn = {
                            navigator.clear()
                            selectedTab = TAB_LIBRARY
                        },
                    )
                }
            }
        }
    }
}
