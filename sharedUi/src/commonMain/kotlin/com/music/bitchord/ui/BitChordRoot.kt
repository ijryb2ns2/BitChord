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
import androidx.compose.runtime.LaunchedEffect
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
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.withoutVideos
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.explore
import com.music.bitchord.sharedui.resources.home
import com.music.bitchord.sharedui.resources.library
import com.music.bitchord.sharedui.resources.library_empty
import com.music.bitchord.sharedui.resources.library_sign_in_description
import com.music.bitchord.sharedui.resources.listen_now
import com.music.bitchord.sharedui.resources.nothing_to_explore
import com.music.bitchord.sharedui.resources.something_went_wrong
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
 * both roots draw these same sharedUi screens. The tabs are fed by
 * [FeedsState] from the same common repository the phone's view model reads.
 * What still answers with the standing no-op is only what has no iOS
 * counterpart yet: tapping through to a release page or starting playback
 * (the routes/player waves) and the settings rows whose pages still live
 * app-side. Every callback here is answered as that wiring lands.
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
        // The two settings FloatingBottomBar reads, out of the same prefs
        // the settings sheet writes.
        val reduceDynamicBlur = AppSettings.reduceDynamicBlur
        val reduceAnimation = AppSettings.reduceAnimation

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

        // The five tabs' feeds: the repository answers, this root only lays
        // the results out. The message strings are resolved here because
        // FeedsState has no composition to read resources from.
        val nothingToExplore = composeStringResource(Res.string.nothing_to_explore)
        val libraryEmptyMessage = composeStringResource(Res.string.library_empty)
        val librarySignInDescription = composeStringResource(Res.string.library_sign_in_description)
        val somethingWentWrong = composeStringResource(Res.string.something_went_wrong)
        val feeds = remember(nothingToExplore, libraryEmptyMessage, librarySignInDescription, somethingWentWrong) {
            FeedsState(
                nothingToExplore = nothingToExplore,
                libraryEmpty = libraryEmptyMessage,
                librarySignInDescription = librarySignInDescription,
                somethingWentWrong = somethingWentWrong,
            )
        }
        val homeState by feeds.home.collectAsStateWithLifecycle()
        val homeRefreshing by feeds.homeRefreshing.collectAsStateWithLifecycle()
        val homeLoadingMore by feeds.homeLoadingMore.collectAsStateWithLifecycle()
        val homeRecentlyPlayedLoading by feeds.homeRecentlyPlayedLoading.collectAsStateWithLifecycle()
        val homeChips by feeds.chips.collectAsStateWithLifecycle()
        val selectedChip by feeds.selectedChip.collectAsStateWithLifecycle()
        val homeChipFeed by feeds.chipFeed.collectAsStateWithLifecycle()
        val chipRefreshing by feeds.chipRefreshing.collectAsStateWithLifecycle()
        val chipLoadingMore by feeds.chipLoadingMore.collectAsStateWithLifecycle()
        val exploreState by feeds.explore.collectAsStateWithLifecycle()
        val exploreRefreshing by feeds.exploreRefreshing.collectAsStateWithLifecycle()
        val mixesState by feeds.mixes.collectAsStateWithLifecycle()
        val mixesRefreshing by feeds.mixesRefreshing.collectAsStateWithLifecycle()
        val libraryState by feeds.library.collectAsStateWithLifecycle()
        val libraryRefreshing by feeds.libraryRefreshing.collectAsStateWithLifecycle()
        val searchQuery by feeds.query.collectAsStateWithLifecycle()
        val searchFilter by feeds.filter.collectAsStateWithLifecycle()
        val searchResults by feeds.results.collectAsStateWithLifecycle()
        val searchLoadingMore by feeds.searchLoadingMore.collectAsStateWithLifecycle()
        val searchScrollReset by feeds.searchScrollReset.collectAsStateWithLifecycle()
        val searchSuggestions by feeds.suggestions.collectAsStateWithLifecycle()
        val typeaheadResults by feeds.typeaheadResults.collectAsStateWithLifecycle()
        val searchHistory by feeds.history.collectAsStateWithLifecycle()

        // Explore, Radio and Library load the first time their tab is shown,
        // as the phone's tabs do; Home and search run from the start.
        LaunchedEffect(selectedTab) {
            when (selectedTab) {
                TAB_EXPLORE -> feeds.onExploreShown()
                TAB_RADIO -> feeds.onMixesShown()
                TAB_LIBRARY -> feeds.onLibraryShown()
                else -> Unit
            }
        }

        // Only what Home draws: the settings-backed row filters, applied
        // exactly as MainActivity applies them to the same feed.
        val hideHomeVideos by AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
        val hideRecents by AppSettings.hideRecents.collectAsStateWithLifecycle()
        val hideHomeChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()
        LaunchedEffect(hideHomeChips) {
            if (hideHomeChips && feeds.selectedChip.value != null) feeds.selectHomeChip(null)
        }
        val visibleHomeState = remember(homeState, hideHomeVideos, hideRecents) {
            val loaded = homeState as? UiState.Success
            if (loaded != null && (hideHomeVideos || hideRecents)) {
                var shelves = loaded.data
                if (hideRecents) shelves = shelves.filterNot { it.title == YtMusicRepository.RECENT_TITLE }
                if (hideHomeVideos) shelves = shelves.withoutVideos()
                UiState.Success(shelves)
            } else {
                homeState
            }
        }
        val visibleHomeChipFeed = remember(homeChipFeed, hideHomeVideos) {
            val loaded = homeChipFeed as? UiState.Success
            if (loaded != null && hideHomeVideos) UiState.Success(loaded.data.withoutVideos()) else homeChipFeed
        }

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
                        // Settings is a pushed page, not a tab: the bar steps
                        // aside for it (and the content padding follows), the
                        // way a pushed page covers the tabs on the phone.
                        if (entry == null) FloatingBottomBar(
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

                    // The tab pages, drawn for a tab itself and underneath
                    // any pushed route this root does not own — the same
                    // pages either way, so the fallthrough shows them too
                    // rather than a blank page.
                    val tabPages: @Composable () -> Unit = {
                        when (selectedTab) {
                            TAB_HOME -> HomeScreen(
                                state = if (selectedChip != null) visibleHomeChipFeed else visibleHomeState,
                                listState = homeList,
                                onItemClick = { _, _ -> },
                                onRetry = {
                                    selectedChip?.let(feeds::selectHomeChip) ?: feeds.loadHome()
                                },
                                refreshing = if (selectedChip != null) chipRefreshing else homeRefreshing,
                                onRefresh = {
                                    if (selectedChip != null) feeds.refreshHomeChip() else feeds.refreshHome()
                                },
                                pullState = pull,
                                contentPadding = contentPadding,
                                title = composeStringResource(Res.string.listen_now),
                                signedIn = signedIn,
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                onLoadMore = {
                                    if (selectedChip != null) feeds.loadMoreHomeChip() else feeds.loadMoreHome()
                                },
                                loadingMore = if (selectedChip != null) chipLoadingMore else homeLoadingMore,
                                recentlyPlayedLoading = homeRecentlyPlayedLoading,
                                chips = homeChips,
                                selectedChip = selectedChip,
                                onChipSelect = feeds::selectHomeChip,
                            )

                            TAB_EXPLORE -> ExploreScreen(
                                state = exploreState,
                                listState = exploreList,
                                onCategoryClick = {},
                                onRetry = feeds::loadExplore,
                                refreshing = exploreRefreshing,
                                onRefresh = feeds::refreshExplore,
                                pullState = pull,
                                contentPadding = contentPadding,
                            )

                            TAB_RADIO -> MixesScreen(
                                title = radioLabel,
                                state = mixesState,
                                signedIn = signedIn,
                                listState = mixesList,
                                onItemClick = {},
                                onRetry = feeds::loadMixes,
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                refreshing = mixesRefreshing,
                                onRefresh = feeds::refreshMixes,
                                pullState = pull,
                                contentPadding = contentPadding,
                            )

                            TAB_LIBRARY -> LibraryScreen(
                                signedIn = signedIn,
                                state = libraryState,
                                listState = libraryList,
                                onShelfItemClick = {},
                                onShelfItemLongPress = {},
                                onNewPlaylist = {},
                                onShowAll = {},
                                replay = {},
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                onRetry = feeds::loadLibrary,
                                refreshing = libraryRefreshing,
                                onRefresh = feeds::refreshLibrary,
                                pullState = pull,
                                contentPadding = contentPadding,
                                links = emptyList(),
                                deviceItems = emptyList(),
                            )

                            else -> SearchScreen(
                                query = searchQuery,
                                onQueryChange = feeds::onQueryChange,
                                filter = searchFilter,
                                currentSong = null,
                                isPlaying = false,
                                onFilterChange = feeds::onFilterChange,
                                results = searchResults,
                                loadingMore = searchLoadingMore,
                                onLoadMore = feeds::loadMoreSearchResults,
                                listState = searchList,
                                scrollResetTrigger = searchScrollReset,
                                focusRequested = false,
                                onFocusHandled = {},
                                onSongClick = { _, _ -> },
                                onSongLongPress = {},
                                onSongSwipe = {},
                                onTopResultPlay = {},
                                onTopResultPlaylist = {},
                                onBrowseClick = {},
                                history = searchHistory,
                                suggestions = searchSuggestions,
                                typeaheadResults = typeaheadResults,
                                onSubmit = feeds::submitSearch,
                                onSuggestionClick = feeds::searchFor,
                                // A history row carries its entity's artwork;
                                // until history taps open entities directly
                                // (the routes wave), its title is the search.
                                onHistoryClick = { feeds.searchFor(it.title) },
                                onHistoryRemove = feeds::removeSearch,
                                onHistoryClear = feeds::clearSearchHistory,
                                contentPadding = PaddingValues(
                                    bottom = inner.calculateBottomPadding(),
                                    start = inner.calculateStartPadding(direction),
                                    end = inner.calculateEndPadding(direction),
                                ),
                                topPadding = topBarContentPadding(),
                            )
                        }                    }

                    when {
                        entry == null -> tabPages()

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

                        else -> tabPages()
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
