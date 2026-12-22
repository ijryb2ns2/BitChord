package com.music.bitchord.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import org.jetbrains.compose.resources.stringResource
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.UiState
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.explore
import com.music.bitchord.sharedui.resources.home
import com.music.bitchord.sharedui.resources.library
import com.music.bitchord.sharedui.resources.radio
import com.music.bitchord.sharedui.resources.search
import com.music.bitchord.ui.components.BottomTab
import com.music.bitchord.ui.components.FloatingBottomBar
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.screens.ExploreScreen
import com.music.bitchord.ui.screens.HomeScreen
import com.music.bitchord.ui.screens.LibraryScreen
import com.music.bitchord.ui.screens.MixesScreen
import com.music.bitchord.ui.screens.SearchScreen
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
 * the real [FloatingBottomBar], and nothing platform of its own.
 *
 * Android keeps drawing [com.music.bitchord.MainActivity]'s own root (the
 * full `BitChordApp`) until the MainViewModel wave moves that wiring here —
 * both roots draw these same sharedUi screens. Until that wave, the pages
 * are fed [UiState.Loading] skeletons: the real data feeds grow in behind
 * each E4 wave, and every callback here is answered as that wiring lands.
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

        val tabs = listOf(
            BottomTab(stringResource(Res.string.home), BitChordIcons.Home),
            BottomTab(stringResource(Res.string.explore), BitChordIcons.TabExplore),
            BottomTab(stringResource(Res.string.radio), BitChordIcons.TabRadio),
            BottomTab(stringResource(Res.string.library), BitChordIcons.TabLibrary),
            BottomTab(stringResource(Res.string.search), BitChordIcons.TabSearch),
        )
        val homeLabel = stringResource(Res.string.home)
        val radioLabel = stringResource(Res.string.radio)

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
            when (selectedTab) {
                TAB_HOME -> HomeScreen(
                    state = UiState.Loading,
                    listState = homeList,
                    onItemClick = { _, _ -> },
                    onRetry = {},
                    refreshing = false,
                    onRefresh = {},
                    pullState = pull,
                    contentPadding = inner,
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
                    contentPadding = inner,
                )

                TAB_RADIO -> MixesScreen(
                    title = radioLabel,
                    state = UiState.Loading,
                    signedIn = false,
                    listState = mixesList,
                    onItemClick = {},
                    onRetry = {},
                    onSignIn = {},
                    refreshing = false,
                    onRefresh = {},
                    pullState = pull,
                    contentPadding = inner,
                )

                TAB_LIBRARY -> LibraryScreen(
                    signedIn = false,
                    state = UiState.Loading,
                    listState = libraryList,
                    onShelfItemClick = {},
                    onShelfItemLongPress = {},
                    onNewPlaylist = {},
                    onShowAll = {},
                    replay = {},
                    onSignIn = {},
                    onRetry = {},
                    refreshing = false,
                    onRefresh = {},
                    pullState = pull,
                    contentPadding = inner,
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
                    contentPadding = PaddingValues(bottom = inner.calculateBottomPadding()),
                    topPadding = inner.calculateTopPadding(),
                )
            }
        }
    }
}
