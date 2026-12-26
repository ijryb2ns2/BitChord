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
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.innertube.InnertubeParser
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.lyrics.YouTubeMusicLyrics
import com.music.bitchord.data.lyrics.YouTubeTranscriptLyrics
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.ui.player.SongActionsSheet
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.sharedui.resources.downloads
import com.music.bitchord.sharedui.resources.ios_feature_unavailable
import com.music.bitchord.sharedui.resources.sources
import com.music.bitchord.ui.player.MiniPlayer
import com.music.bitchord.ui.player.NowPlayingScreen
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.player.createPlaybackHandle
import com.music.bitchord.ui.screens.SettingsPlatform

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
    val themeMode by AppSettings.themeMode.collectAsStateWithLifecycle()
    val appFont by AppSettings.appFont.collectAsStateWithLifecycle()
    BitChordTheme(
        darkTheme = when (themeMode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        },
        font = appFont,
    ) {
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
        // Playback: the platform handle (AVPlayer on iOS) and whether the
        // full player is raised over the tabs.
        val playback = remember { createPlaybackHandle() }
        var playerExpanded by remember { mutableStateOf(false) }
        val iosUnavailable = composeStringResource(Res.string.ios_feature_unavailable)
        val pbSong by playback.currentSong.collectAsStateWithLifecycle()
        val pbIsPlaying by playback.isPlaying.collectAsStateWithLifecycle()


        // What the player shows for this track: the account's stated rating
        // (so the star and the thumbs agree with it, dislikes included) and
        // its words where YouTube has them. The full multi-source lyrics
        // race stays with the JVM repository; YouTube's own timed lyrics
        // are the source every platform here can ask the same way.
        val playerSongId = pbSong?.videoId
        var playerLyrics by remember { mutableStateOf<List<LyricLine>?>(null) }
        var playerLyricsChecked by remember { mutableStateOf(false) }
        LaunchedEffect(playerSongId) {
            playerLyrics = null
            playerLyricsChecked = false
            val videoId = playerSongId ?: return@LaunchedEffect
            YtMusicRepository.songMenu(videoId).onSuccess { menu ->
                LikeState.rememberStated(videoId, menu.likeStatus)
            }
            playerLyrics = YouTubeMusicLyrics.lyrics(videoId)
                ?: YouTubeTranscriptLyrics.lyrics(videoId)
            playerLyricsChecked = true
        }
        // The background liked-sync seeds every row's heart/star; start it
        // with the session instead of waiting for a first Library visit.
        LaunchedEffect(signedIn) {
            if (signedIn) feeds.onLibraryShown()
        }
        val pbIsLoading by playback.isLoading.collectAsStateWithLifecycle()
        val pbQueue by playback.queue.collectAsStateWithLifecycle()
        val pbQueueIndex by playback.queueIndex.collectAsStateWithLifecycle()
        val pbDurationMs by playback.durationMs.collectAsStateWithLifecycle()
        val pbShuffle by playback.shuffleEnabled.collectAsStateWithLifecycle()
        val pbRepeat by playback.repeatMode.collectAsStateWithLifecycle()
        val pbAutoplay by playback.autoplayEnabled.collectAsStateWithLifecycle()
        val likeOverrides by LikeState.overrides.collectAsStateWithLifecycle()
        // The song menu every long-press (and the player's own "more")
        // opens: one sheet for the whole root, its transport asked of the
        // playback handle, its ratings written through LikeState.
        var menuSong by remember { mutableStateOf<Song?>(null) }
        val rootScope = rememberCoroutineScope()
        fun rateSong(song: Song, status: LikeStatus) {
            val previous = LikeState.overrides.value[song.videoId] ?: LikeStatus.INDIFFERENT
            LikeState.set(song.videoId, status)
            rootScope.launch {
                YtMusicRepository.rate(song.videoId, status).onFailure {
                    LikeState.set(song.videoId, previous)
                }
            }
        }
        SongActionsSheet(
            song = menuSong,
            signedIn = signedIn,
            likeStatus = menuSong?.let { likeOverrides[it.videoId] } ?: LikeStatus.INDIFFERENT,
            onDismiss = { menuSong = null },
            onPlayNext = { playback.playNext(it) },
            onAddToQueue = { playback.addToQueue(it) },
            onStartRadio = { song ->
                rootScope.launch {
                    YtMusicRepository.radio(song.videoId).onSuccess { songs ->
                        if (songs.isNotEmpty()) playback.playQueue(songs, 0)
                    }
                }
            },
            onUnavailable = { PlayerPlatform.host.showMessage(iosUnavailable) },
        )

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
        val hideDislikedSongs by AppSettings.hideDislikedSongs.collectAsStateWithLifecycle()
        val hideRecents by AppSettings.hideRecents.collectAsStateWithLifecycle()
        val hideHomeChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()
        LaunchedEffect(hideHomeChips) {
            if (hideHomeChips && feeds.selectedChip.value != null) feeds.selectHomeChip(null)
        }
        /** These shelves without the songs the listener disliked, and without any shelf left empty. */
        fun List<HomeShelf>.withoutDisliked(overrides: Map<String, LikeStatus>): List<HomeShelf> =
            mapNotNull { shelf ->
                val kept = shelf.items.filter { item -> overrides[item.videoId] != LikeStatus.DISLIKE }
                when {
                    kept.isEmpty() -> null
                    kept.size == shelf.items.size -> shelf
                    else -> shelf.copy(items = kept)
                }
            }

        val visibleHomeState = remember(homeState, hideHomeVideos, hideRecents, hideDislikedSongs, likeOverrides) {
            val loaded = homeState as? UiState.Success
            if (loaded != null && (hideHomeVideos || hideRecents || hideDislikedSongs)) {
                var shelves = loaded.data
                if (hideRecents) shelves = shelves.filterNot { it.title == YtMusicRepository.RECENT_TITLE }
                if (hideHomeVideos) shelves = shelves.withoutVideos()
                if (hideDislikedSongs) shelves = shelves.withoutDisliked(likeOverrides)
                UiState.Success(shelves)
            } else {
                homeState
            }
        }
        val visibleHomeChipFeed = remember(homeChipFeed, hideHomeVideos, hideDislikedSongs, likeOverrides) {
            val loaded = homeChipFeed as? UiState.Success
            if (loaded != null && (hideHomeVideos || hideDislikedSongs)) {
                var shelves = loaded.data
                if (hideHomeVideos) shelves = shelves.withoutVideos()
                if (hideDislikedSongs) shelves = shelves.withoutDisliked(likeOverrides)
                UiState.Success(shelves)
            } else {
                homeChipFeed
            }
        }
        val visibleSearchResults = remember(searchResults, hideDislikedSongs, likeOverrides) {
            val loaded = searchResults as? UiState.Success<List<SearchResult>>
            if (loaded != null && hideDislikedSongs) {
                UiState.Success(loaded.data.filterNot { result ->
                    val videoId = when (result) {
                        is SearchResult.Track -> result.song.videoId
                        is SearchResult.TopTrack -> result.song.videoId
                        is SearchResult.Browse -> null
                    }
                    videoId != null && likeOverrides[videoId] == LikeStatus.DISLIKE
                })
            } else {
                searchResults
            }
        }

        // A shelf card with a track plays it in its shelf's company; a card
        // without one opens its page — the detail wave's business, still a
        // no-op here.

        fun shelfSong(item: ShelfItem): Song? = item.videoId?.let { videoId ->
            Song(
                videoId = videoId,
                title = item.title,
                artist = InnertubeParser.artistFromSubtitle(item.subtitle),
                thumbnailUrl = item.thumbnailUrl,
                isVideo = item.isVideo,
            )
        }

        fun playShelf(shelf: HomeShelf?, song: Song) {
            val songs = shelf?.items?.mapNotNull { shelfSong(it) }.orEmpty()
            val start = songs.indexOfFirst { it.videoId == song.videoId }
            if (songs.isEmpty() || start < 0) {
                playback.playQueue(listOf(song), 0)
            } else {
                playback.playQueue(songs, start)
            }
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
            val windowHeight: Dp = maxHeight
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
                                onItemClick = { item, shelfTitle ->
                                    shelfSong(item)?.let { song ->
                                        val shelves = if (selectedChip != null) {
                                            (visibleHomeChipFeed as? UiState.Success<List<HomeShelf>>)?.data
                                        } else {
                                            (visibleHomeState as? UiState.Success<List<HomeShelf>>)?.data
                                        }
                                        playShelf(shelves?.firstOrNull { it.title == shelfTitle }, song)
                                    }
                                },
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
                                currentSong = pbSong,
                                onSignIn = { webSession = WebSessionMode.SIGN_IN },
                                onLoadMore = {
                                    if (selectedChip != null) feeds.loadMoreHomeChip() else feeds.loadMoreHome()
                                },
                                loadingMore = if (selectedChip != null) chipLoadingMore else homeLoadingMore,
                                recentlyPlayedLoading = homeRecentlyPlayedLoading,
                                chips = homeChips,
                                selectedChip = selectedChip,
                                onChipSelect = feeds::selectHomeChip,
                                onItemLongPress = { item -> shelfSong(item)?.let { menuSong = it } },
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
                                onItemClick = { item ->
                                    shelfSong(item)?.let { playback.playQueue(listOf(it), 0) }
                                },
                                onItemLongPress = { item -> shelfSong(item)?.let { menuSong = it } },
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
                                onShelfItemClick = { item ->
                                    shelfSong(item)?.let { song ->
                                        val shelves = (libraryState as? UiState.Success<List<HomeShelf>>)?.data
                                        playShelf(
                                            shelves?.firstOrNull { shelf ->
                                                shelf.items.any { it.videoId == song.videoId }
                                            },
                                            song,
                                        )
                                    }
                                },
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
                                currentSong = pbSong,
                                isPlaying = pbIsPlaying,
                                onFilterChange = feeds::onFilterChange,
                                results = visibleSearchResults,
                                loadingMore = searchLoadingMore,
                                onLoadMore = feeds::loadMoreSearchResults,
                                listState = searchList,
                                scrollResetTrigger = searchScrollReset,
                                focusRequested = false,
                                onFocusHandled = {},
                                onSongClick = { songs, index -> playback.playQueue(songs, index) },
                                onSongLongPress = { menuSong = it },
                                onSongSwipe = {},
                                onTopResultPlay = { playback.playQueue(listOf(it), 0) },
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
                                onAccountScrobbling = { navigator.push(AppRoute.AccountScrobbling) },
                                onEqualizer = { navigator.push(AppRoute.Equalizer) },
                                onOpenReplay = { navigator.push(AppRoute.Replay) },
                                onDriveBackup = { navigator.push(AppRoute.DriveBackup) },
                                onLyricsSources = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                onCustomizeHome = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                onTranslationLanguage = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                onSources = { navigator.push(AppRoute.Sources) },
                                onListenTogether = { navigator.push(AppRoute.ListenTogether) },
                                onWearOs = { navigator.push(AppRoute.WearOs) },
                                onSpotifyCanvasAuth = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                onAppLanguage = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                onEditSignatureApi = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                onConfirmBitPerfect = { AppSettings.setBitPerfectMode(it) },
                                onConfirmFixedVolume = { PlayerPlatform.host.showMessage(iosUnavailable) },
                                contentPadding = pagePadding,
                                section = (entry.route as? AppRoute.SettingsSection)?.category,
                                onOpenSection = { navigator.push(AppRoute.SettingsSection(it)) },
                                onOpenChoice = { navigator.push(AppRoute.SettingsChoice(it)) },
                            )

                        entry.route is AppRoute.SettingsChoice ->
                            SettingsChoicePage(
                                choice = (entry.route as AppRoute.SettingsChoice).choice,
                                onChosen = { navigator.pop() },
                                onConfirmBitPerfect = { AppSettings.setBitPerfectMode(it) },
                                contentPadding = pagePadding,
                            )

                        entry.route == AppRoute.Sources ->
                            SettingsPlatform.host.SourcesPage(pagePadding)

                        entry.route == AppRoute.Downloads ||
                        entry.route == AppRoute.AccountScrobbling ||
                        entry.route == AppRoute.Equalizer ||
                        entry.route == AppRoute.EqualizerPresets ||
                        entry.route == AppRoute.Replay ||
                        entry.route == AppRoute.DriveBackup ||
                        entry.route == AppRoute.DriveDevices ||
                        entry.route == AppRoute.ListenTogether ||
                        entry.route == AppRoute.WearOs ||
                        entry.route == AppRoute.Connect ||
                        entry.route == AppRoute.Spotify ||
                        entry.route == AppRoute.Discord ||
                        entry.route == AppRoute.History ||
                        entry.route == AppRoute.Moods ||
                        entry.route is AppRoute.LibraryShowAll ||
                        entry.route is AppRoute.ArtistShelf ->
                            IosUnavailablePage(contentPadding = pagePadding)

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
                        AppRoute.Sources -> composeStringResource(Res.string.sources)
                        AppRoute.Downloads -> composeStringResource(Res.string.downloads)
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

                // Playback over the pages: the phone's mini bar floating above
                // the tab bar, and the shared player raised over everything —
                // its phone sheet shape, its wide panel at tablet widths
                // (the window itself decides, through [windowWidth]).
                pbSong?.let { song ->
                    if (!playerExpanded) {
                        MiniPlayer(
                            song = song,
                            isPlaying = pbIsPlaying,
                            isLoading = pbIsLoading,
                            hazeState = hazeState,
                            onPlayPause = { playback.togglePlayPause() },
                            onNext = { playback.next() },
                            onPrevious = { playback.previous() },
                            onExpand = { playerExpanded = true },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = if (entry == null) 86.dp else 14.dp),
                        )
                    } else {
                        // Whole-player drag-to-dismiss: the sheet follows the
                        // finger and settles back or down past the halfway
                        // point, cooperating with the lists inside through
                        // nested scroll instead of fighting them.
                        val playerDrag = remember { AnchoredDraggableState(initialValue = PlayerSheetPos.Expanded) }
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val sheetHeightPx = with(LocalDensity.current) { maxHeight.toPx() }
                            LaunchedEffect(sheetHeightPx) {
                                playerDrag.updateAnchors(
                                    DraggableAnchors {
                                        PlayerSheetPos.Expanded at 0f
                                        PlayerSheetPos.Dismissed at sheetHeightPx
                                    },
                                )
                            }
                            LaunchedEffect(playerDrag.currentValue) {
                                if (playerDrag.currentValue == PlayerSheetPos.Dismissed) playerExpanded = false
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { translationY = playerDrag.offset ?: 0f }
                                    .anchoredDraggable(playerDrag, Orientation.Vertical),
                            ) {
                        NowPlayingScreen(
                            song = song,
                            isPlaying = pbIsPlaying,
                            isLoading = pbIsLoading,
                            position = playback.position,
                            durationMs = pbDurationMs,
                            audioVersionSwitching = false,
                            qualityUpgraded = false,
                            queue = pbQueue,
                            queueIndex = pbQueueIndex,
                            hasPrevious = pbQueueIndex > 0 || pbRepeat == 1,
                            hasNext = pbQueueIndex < pbQueue.lastIndex || pbRepeat == 1,
                            repeatMode = pbRepeat,
                            shuffleEnabled = pbShuffle,
                            autoplayEnabled = pbAutoplay,
                            signedIn = signedIn,
                            accountName = account?.name,
                            likeStatus = likeOverrides[song.videoId] ?: LikeStatus.INDIFFERENT,
                            onToggleLike = {
                                if (signedIn) playback.toggleLike(song)
                                else PlayerPlatform.host.showMessage(iosUnavailable)
                            },
                            onToggleDislike = {
                                if (signedIn) {
                                    val current = likeOverrides[song.videoId] ?: LikeStatus.INDIFFERENT
                                    rateSong(
                                        song,
                                        if (current == LikeStatus.DISLIKE) LikeStatus.INDIFFERENT else LikeStatus.DISLIKE,
                                    )
                                } else PlayerPlatform.host.showMessage(iosUnavailable)
                            },
                            onPlayPause = { playback.togglePlayPause() },
                            onNext = { playback.next() },
                            onPrevious = { playback.previous() },
                            previousRestarts = { playback.previousRestarts() },
                            currentPlaybackSong = { playback.currentSong.value },
                            onBlockedControl = {},
                            onSeek = { playback.seek(it) },
                            onSeekFraction = { playback.seekFraction(it) },
                            onToggleShuffle = { playback.toggleShuffle() },
                            onCycleRepeat = { playback.cycleRepeat() },
                            onToggleAutoplay = { playback.toggleAutoplay() },
                            onJumpTo = { playback.jumpTo(it) },
                            onRemoveFromQueue = { playback.removeFromQueue(it) },
                            onMoveInQueue = { from, to -> playback.moveInQueue(from, to) },
                            onQueueSongMenu = { _, queueSong -> menuSong = queueSong },
                            onClearQueue = { playback.clearQueue() },
                            onOpenMenu = { menuSong = song },
                            onOpenAlbum = {},
                            onOpenArtist = { _, _ -> },
                            onOpenPlaybackSource = {},
                            onListenTogether = {},
                            lyrics = playerLyrics,
                            lyricsSource = if (playerLyrics != null) LyricsSource.YOUTUBE_MUSIC else null,
                            lyricsProviderStates = emptyMap(),
                            onSelectLyricsProvider = {},
                            lyricsUnavailable = playerLyricsChecked && playerLyrics == null,
                            lyricsOffsetOpen = false,
                            onDismissLyricsOffset = {},
                            windowWidth = windowWidth,
                            windowHeight = windowHeight,
                            modifier = Modifier.fillMaxSize(),
                        )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The raised player's two resting places: open over the pages, or settled back into its bar. */
private enum class PlayerSheetPos { Expanded, Dismissed }

/**
 * A pushed route whose page still lives Android-side. The row that opens it
 * works — this is what it opens with until that page's wave lands, said
 * plainly rather than as a blank page.
 */
@Composable
private fun IosUnavailablePage(contentPadding: PaddingValues) {
    Box(Modifier.fillMaxSize().padding(contentPadding)) {
        Text(
            text = composeStringResource(Res.string.ios_feature_unavailable),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}
