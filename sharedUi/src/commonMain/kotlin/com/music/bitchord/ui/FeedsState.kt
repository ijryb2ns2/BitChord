package com.music.bitchord.ui

import com.music.bitchord.auth.AuthUi
import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.HomeChip
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.KeyedMix
import com.music.bitchord.data.model.LibraryPage
import com.music.bitchord.data.model.MoodGenreSection
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchHistoryEntity
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.model.withoutRepeatsOf
import com.music.bitchord.data.settings.SearchHistory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.concurrent.Volatile

/**
 * The five tabs' data feeds for the shared root: Home (with its chips),
 * Explore, Radio (the mixes), Library and Search.
 *
 * This is the common counterpart of the feed half of Android's
 * MainViewModel — the same repository calls, in the same shapes ([loadHome]'s
 * core-plus-supplements fan-out with the Recents shelf prepended, the chip
 * feeds, the mood artwork backfill, the Liked Music sync into [LikeState], the
 * debounced suggestion/typeahead pipelines and the search cache) — without
 * the parts that only exist on Android: playback commands, the detail stack,
 * device media, addons and account switching. Those land with their own
 * waves; nothing here pretends to answer for them.
 *
 * Everything runs on one scope confined to the main dispatcher, like the view
 * model scope it mirrors, so the generation/identity guards below never race.
 * A result whose listener identity or generation has moved on is dropped,
 * exactly as the phone drops a superseded feed.
 */
class FeedsState(
    private val nothingToExplore: String,
    private val libraryEmpty: String,
    private val librarySignInDescription: String,
    private val somethingWentWrong: String,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The listener whose feeds these are; null while signed out. */
    private var listener: String? = null

    private fun identity(): String? =
        AuthUi.host.account.value?.let { it.email.ifBlank { it.name } }

    private fun signedIn(): Boolean = AuthUi.host.signedIn.value

    private fun failureMessage(t: Throwable): String =
        t.message?.takeIf { it.isNotBlank() } ?: somethingWentWrong

    // ------------------------------------------------------------------ Home

    private val _home = MutableStateFlow<UiState<List<HomeShelf>>>(UiState.Loading)
    val home: StateFlow<UiState<List<HomeShelf>>> = _home.asStateFlow()

    private val _homeRefreshing = MutableStateFlow(false)
    val homeRefreshing: StateFlow<Boolean> = _homeRefreshing.asStateFlow()

    private val _homeLoadingMore = MutableStateFlow(false)
    val homeLoadingMore: StateFlow<Boolean> = _homeLoadingMore.asStateFlow()

    private val _homeRecentlyPlayedLoading = MutableStateFlow(false)
    val homeRecentlyPlayedLoading: StateFlow<Boolean> = _homeRecentlyPlayedLoading.asStateFlow()

    private val _chips = MutableStateFlow<List<HomeChip>>(emptyList())
    val chips: StateFlow<List<HomeChip>> = _chips.asStateFlow()

    private var homeContinuation: String? = null
    private val homeSeenTitles = mutableSetOf<String>()

    @Volatile
    private var homeGeneration = 0

    fun loadHome() {
        val identity = identity()
        val generation = ++homeGeneration
        _home.value = UiState.Loading
        homeContinuation = null
        homeSeenTitles.clear()
        clearHomeChip()
        _homeLoadingMore.value = false
        _homeRecentlyPlayedLoading.value = signedIn()
        // The core feed plus one browse per supplement; the Recents shelf has
        // its own loading flag rather than the page's, as though it lands it
        // must land at the head rather than the tail.
        scope.launch {
            coroutineScope {
                launch {
                    YtMusicRepository.home()
                        .onSuccess { feed ->
                            if (!isCurrentHomeLoad(identity, generation)) return@onSuccess
                            homeContinuation = feed.continuation
                            if (feed.chips.isNotEmpty()) _chips.value = feed.chips
                            publishHomeShelves(feed.shelves)
                        }
                        .onFailure { failure ->
                            if (isCurrentHomeLoad(identity, generation) && _home.value !is UiState.Success) {
                                _home.value = UiState.Error(failureMessage(failure))
                            }
                        }
                }
                if (signedIn()) {
                    launch {
                        YtMusicRepository.homeRecentlyPlayed()
                            .onSuccess { shelf ->
                                if (isCurrentHomeLoad(identity, generation)) {
                                    _homeRecentlyPlayedLoading.value = false
                                    shelf?.let { publishHomeShelves(listOf(it), prepend = true) }
                                }
                            }
                            .onFailure {
                                if (isCurrentHomeLoad(identity, generation)) {
                                    _homeRecentlyPlayedLoading.value = false
                                }
                            }
                    }
                } else {
                    _homeRecentlyPlayedLoading.value = false
                }
                YtMusicRepository.HOME_SUPPLEMENT_BROWSE_IDS.forEach { browseId ->
                    launch {
                        YtMusicRepository.homeSupplement(browseId).onSuccess { shelves ->
                            if (isCurrentHomeLoad(identity, generation)) publishHomeShelves(shelves)
                        }
                    }
                }
            }
        }
    }

    /** Refreshes the core feed without blanking the page first. */
    fun refreshHome() {
        val identity = identity()
        val generation = homeGeneration
        _homeRefreshing.value = true
        scope.launch {
            try {
                coroutineScope {
                    val recent = if (signedIn()) {
                        async { YtMusicRepository.homeRecentlyPlayed() }
                    } else {
                        null
                    }
                    YtMusicRepository.home().onSuccess { feed ->
                        if (identity != identity()) return@onSuccess
                        homeContinuation = feed.continuation
                        if (feed.chips.isNotEmpty()) _chips.value = feed.chips
                        homeSeenTitles.clear()
                        val shelves = feed.shelves.withoutRepeatsOf(emptyList())
                            .filter { homeSeenTitles.add(it.title.lowercase()) }
                        if (shelves.isNotEmpty()) _home.value = UiState.Success(shelves)
                        DebugLog.d("Feed", "home shelves: " + shelves.joinToString { "${it.title}[${it.items.size}]" })
                    }
                    if (generation == homeGeneration) {
                        recent?.await()?.onSuccess { shelf ->
                            if (identity == identity()) {
                                shelf?.let { publishHomeShelves(listOf(it), prepend = true) }
                            }
                        }
                    }
                    Unit
                }
            } finally {
                _homeRefreshing.value = false
            }
        }
    }

    fun loadMoreHome() {
        val token = homeContinuation ?: return
        if (_homeLoadingMore.value) return
        val identity = identity()
        _homeLoadingMore.value = true
        scope.launch {
            try {
                YtMusicRepository.moreHome(token).onSuccess { feed ->
                    if (identity == identity()) {
                        val existing = (_home.value as? UiState.Success)?.data ?: emptyList()
                        val added = feed.shelves.withoutRepeatsOf(existing)
                            .filter { homeSeenTitles.add(it.title.lowercase()) }
                        // A page with nothing new signals the feed has looped
                        // back on itself — treat it as exhausted so scrolling
                        // can't spin here.
                        homeContinuation = feed.continuation.takeIf { added.isNotEmpty() }
                        if (added.isNotEmpty()) _home.value = UiState.Success(existing + added)
                    }
                }
            } finally {
                if (identity == identity()) _homeLoadingMore.value = false
            }
        }
    }

    private fun publishHomeShelves(shelves: List<HomeShelf>, prepend: Boolean = false) {
        val existing = (_home.value as? UiState.Success)?.data.orEmpty()
        if (prepend) {
            // The dedicated history endpoint wins over any stale "Recents"
            // shelf the core feed also carried.
            val replacing = shelves.map { it.title.lowercase() }.toSet()
            homeSeenTitles.addAll(replacing)
            _home.value = UiState.Success(
                shelves + existing.filterNot { it.title.lowercase() in replacing },
            )
            return
        }
        val added = shelves.withoutRepeatsOf(existing)
            .filter { homeSeenTitles.add(it.title.lowercase()) }
        if (added.isNotEmpty()) _home.value = UiState.Success(existing + added)
    }

    private fun isCurrentHomeLoad(identity: String?, generation: Int) =
        identity == identity() && generation == homeGeneration

    // ----------------------------------------------------------------- Chips

    private val _selectedChip = MutableStateFlow<HomeChip?>(null)
    val selectedChip: StateFlow<HomeChip?> = _selectedChip.asStateFlow()

    private val _chipFeed = MutableStateFlow<UiState<List<HomeShelf>>>(UiState.Loading)
    val chipFeed: StateFlow<UiState<List<HomeShelf>>> = _chipFeed.asStateFlow()

    private val _chipRefreshing = MutableStateFlow(false)
    val chipRefreshing: StateFlow<Boolean> = _chipRefreshing.asStateFlow()

    private val _chipLoadingMore = MutableStateFlow(false)
    val chipLoadingMore: StateFlow<Boolean> = _chipLoadingMore.asStateFlow()

    private var chipContinuation: String? = null
    private val chipSeenTitles = mutableSetOf<String>()
    private var chipJob: Job? = null

    /** Narrows Home to [chip], or back to the whole feed for null. */
    fun selectHomeChip(chip: HomeChip?) {
        if (chip == null) {
            clearHomeChip()
            return
        }
        _selectedChip.value = chip
        chipJob?.cancel()
        val identity = identity()
        chipJob = scope.launch { fetchHomeChip(chip, identity, keepShown = false) }
    }

    fun refreshHomeChip() {
        val chip = _selectedChip.value ?: return
        _chipRefreshing.value = true
        val identity = identity()
        chipJob?.cancel()
        chipJob = scope.launch {
            try {
                fetchHomeChip(chip, identity, keepShown = true)
            } finally {
                _chipRefreshing.value = false
            }
        }
    }

    private fun clearHomeChip() {
        chipJob?.cancel()
        chipJob = null
        _selectedChip.value = null
        _chipFeed.value = UiState.Loading
        chipContinuation = null
        chipSeenTitles.clear()
        _chipLoadingMore.value = false
    }

    private suspend fun fetchHomeChip(chip: HomeChip, identity: String?, keepShown: Boolean) {
        if (!keepShown) {
            _chipFeed.value = UiState.Loading
            chipContinuation = null
            _chipLoadingMore.value = false
        }
        val result = YtMusicRepository.home(chip.params)
        if (identity != identity() || _selectedChip.value != chip) return
        result
            .onSuccess { feed ->
                chipSeenTitles.clear()
                val shelves = feed.shelves.withoutRepeatsOf(emptyList())
                    .filter { chipSeenTitles.add(it.title.lowercase()) }
                chipContinuation = feed.continuation.takeIf { shelves.isNotEmpty() }
                _chipFeed.value = if (shelves.isNotEmpty() || !keepShown) {
                    UiState.Success(shelves)
                } else {
                    _chipFeed.value
                }
            }
            .onFailure { failure ->
                if (!keepShown || _chipFeed.value !is UiState.Success) {
                    _chipFeed.value = UiState.Error(failureMessage(failure))
                }
            }
    }

    fun loadMoreHomeChip() {
        val chip = _selectedChip.value ?: return
        val token = chipContinuation ?: return
        if (_chipLoadingMore.value) return
        val identity = identity()
        _chipLoadingMore.value = true
        chipJob = scope.launch {
            try {
                YtMusicRepository.moreHome(token).onSuccess { feed ->
                    if (identity != identity() || _selectedChip.value != chip) return@onSuccess
                    val existing = (_chipFeed.value as? UiState.Success)?.data.orEmpty()
                    val added = feed.shelves.withoutRepeatsOf(existing)
                        .filter { chipSeenTitles.add(it.title.lowercase()) }
                    chipContinuation = feed.continuation.takeIf { added.isNotEmpty() }
                    if (added.isNotEmpty()) _chipFeed.value = UiState.Success(existing + added)
                }
            } finally {
                if (_selectedChip.value == chip) _chipLoadingMore.value = false
            }
        }
    }

    // --------------------------------------------------------------- Explore

    private val _explore = MutableStateFlow<UiState<List<MoodGenreSection>>>(UiState.Loading)
    val explore: StateFlow<UiState<List<MoodGenreSection>>> = _explore.asStateFlow()

    private val _exploreRefreshing = MutableStateFlow(false)
    val exploreRefreshing: StateFlow<Boolean> = _exploreRefreshing.asStateFlow()

    private var exploreRequested = false

    fun loadExplore() {
        exploreRequested = true
        _explore.value = UiState.Loading
        scope.launch { fetchExplore(keepShown = false) }
    }

    fun refreshExplore() {
        if (_explore.value !is UiState.Success) {
            loadExplore()
            return
        }
        _exploreRefreshing.value = true
        scope.launch {
            try {
                fetchExplore(keepShown = true)
            } finally {
                _exploreRefreshing.value = false
            }
        }
    }

    /** Call when the Explore tab becomes visible; loads it the first time. */
    fun onExploreShown() {
        if (!exploreRequested) loadExplore()
    }

    private suspend fun fetchExplore(keepShown: Boolean) {
        val state: UiState<List<MoodGenreSection>> = YtMusicRepository.moodAndGenres().fold(
            onSuccess = { sections ->
                if (sections.isEmpty()) UiState.Error(nothingToExplore)
                else UiState.Success(sections)
            },
            onFailure = { failure ->
                if (keepShown && _explore.value is UiState.Success) _explore.value
                else UiState.Error(failureMessage(failure))
            },
        )
        _explore.value = state
        (state as? UiState.Success)?.data?.let(::loadMoodGenreArtwork)
    }

    /**
     * Category buttons carry no thumbnails of their own. Resolve a few at a
     * time from the shelves they open so the grid gains real art without
     * saturating the browse client or delaying the category list.
     */
    private fun loadMoodGenreArtwork(sections: List<MoodGenreSection>) {
        scope.launch {
            val limiter = Semaphore(4)
            coroutineScope {
                sections.flatMap(MoodGenreSection::items).forEach { item ->
                    launch {
                        val artwork = limiter.withPermit {
                            YtMusicRepository.moodGenreArtwork(item.browseId, item.params).getOrNull()
                        } ?: return@launch
                        val current = (_explore.value as? UiState.Success)?.data ?: return@launch
                        _explore.value = UiState.Success(current.map { section ->
                            section.copy(items = section.items.map { currentItem ->
                                if (currentItem.browseId == item.browseId && currentItem.params == item.params) {
                                    currentItem.copy(thumbnailUrl = artwork)
                                } else {
                                    currentItem
                                }
                            })
                        })
                    }
                }
            }
        }
    }

    // ----------------------------------------------------------------- Mixes

    private val _mixes = MutableStateFlow<UiState<List<KeyedMix>>>(UiState.Loading)
    val mixes: StateFlow<UiState<List<KeyedMix>>> = _mixes.asStateFlow()

    private val _mixesRefreshing = MutableStateFlow(false)
    val mixesRefreshing: StateFlow<Boolean> = _mixesRefreshing.asStateFlow()

    private var mixesRequestedFor: String? = null
    private var mixesRequested = false

    fun loadMixes() {
        mixesRequested = true
        val identity = identity()
        mixesRequestedFor = identity
        if (_mixes.value !is UiState.Success) _mixes.value = UiState.Loading
        scope.launch { fetchMixes(identity, keepShown = _mixes.value is UiState.Success) }
    }

    fun refreshMixes() {
        if (_mixes.value !is UiState.Success) {
            loadMixes()
            return
        }
        _mixesRefreshing.value = true
        val identity = identity()
        scope.launch {
            try {
                fetchMixes(identity, keepShown = true)
            } finally {
                _mixesRefreshing.value = false
            }
        }
    }

    /** Call when the Radio tab becomes visible, and again on account change. */
    fun onMixesShown() {
        if (!signedIn()) return
        if (!mixesRequested || mixesRequestedFor != identity()) loadMixes()
    }

    private suspend fun fetchMixes(identity: String?, keepShown: Boolean) {
        val state: UiState<List<KeyedMix>> = YtMusicRepository.mixedForYouKeyed().fold(
            onSuccess = { UiState.Success(it) },
            onFailure = { failure ->
                if (keepShown && _mixes.value is UiState.Success) _mixes.value
                else UiState.Error(failureMessage(failure))
            },
        )
        // A switch while this was in flight asked for the new listener's
        // mixes; this answer is for someone who is no longer here.
        if (identity == identity()) _mixes.value = state
    }

    // --------------------------------------------------------------- Library

    private val _library = MutableStateFlow<UiState<LibraryPage>>(UiState.Loading)
    val library: StateFlow<UiState<LibraryPage>> = _library.asStateFlow()

    private val _libraryRefreshing = MutableStateFlow(false)
    val libraryRefreshing: StateFlow<Boolean> = _libraryRefreshing.asStateFlow()

    private var libraryRequested = false
    private var likedSyncJob: Job? = null

    fun loadLibrary() {
        if (!signedIn()) return
        libraryRequested = true
        val identity = identity()
        if (_library.value !is UiState.Success) _library.value = UiState.Loading
        scope.launch { fetchLibrary(identity, keepShown = _library.value is UiState.Success) }
    }

    fun refreshLibrary() {
        if (!signedIn()) return
        if (_library.value !is UiState.Success) {
            loadLibrary()
            return
        }
        _libraryRefreshing.value = true
        val identity = identity()
        scope.launch {
            try {
                fetchLibrary(identity, keepShown = true)
            } finally {
                _libraryRefreshing.value = false
            }
        }
    }

    /** Call when the Library tab becomes visible; loads it the first time. */
    fun onLibraryShown() {
        if (!libraryRequested && signedIn()) loadLibrary()
    }

    private suspend fun fetchLibrary(identity: String?, keepShown: Boolean) {
        val next: UiState<LibraryPage> = YtMusicRepository.library().fold(
            onSuccess = { page ->
                // Liked Music is published with only its first page on the
                // tab; the rest syncs into LikeState in the background so a
                // liked track past the first page still reads as liked.
                LikeState.seedLiked(page.likedSongs.mapTo(HashSet()) { it.videoId })
                page.likedContinuation?.let { token -> syncLikedMusic(identity, token) }
                if (page.isEmpty) UiState.Error(libraryEmpty)
                else UiState.Success(page.copy(likedContinuation = null))
            },
            onFailure = { failure ->
                if (keepShown && _library.value is UiState.Success) _library.value
                else UiState.Error(failureMessage(failure))
            },
        )
        if (identity == identity()) _library.value = next
    }

    private fun syncLikedMusic(identity: String?, token: String) {
        likedSyncJob?.cancel()
        likedSyncJob = scope.launch {
            YtMusicRepository.syncLikedMusic(token) { next ->
                // Checked before every page: LikeState is one shared map, so
                // a sync still in flight for a previous listener must stop
                // rather than seed the new account's session.
                if (identity != identity()) null
                else YtMusicRepository.moreSongs(next).getOrNull()
            }
        }
    }

    // ---------------------------------------------------------------- Search

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(SearchFilter.ALL)
    val filter: StateFlow<SearchFilter> = _filter.asStateFlow()

    private val _results = MutableStateFlow<UiState<List<SearchResult>>?>(null)
    val results: StateFlow<UiState<List<SearchResult>>?> = _results.asStateFlow()

    private val _searchLoadingMore = MutableStateFlow(false)
    val searchLoadingMore: StateFlow<Boolean> = _searchLoadingMore.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _typeaheadResults = MutableStateFlow<List<SearchResult>>(emptyList())
    val typeaheadResults: StateFlow<List<SearchResult>> = _typeaheadResults.asStateFlow()

    private val _searchScrollReset = MutableStateFlow(0)
    val searchScrollReset: StateFlow<Int> = _searchScrollReset.asStateFlow()

    /** Recent searches, newest first — the store the phone keeps on device. */
    val history: StateFlow<List<SearchHistoryEntity>> = SearchHistory.recent

    private var searchSubmitted = false

    private val suggestRequests = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private data class SearchCacheEntry(
        val rows: List<SearchResult>,
        val continuation: String?,
    )

    private data class SearchSession(
        val key: String,
        val requestId: Int,
        val filter: SearchFilter,
        val continuation: String?,
    )

    private val searchCache = mutableMapOf<String, SearchCacheEntry>()
    private var searchSession: SearchSession? = null

    @Volatile
    private var newestSearchRequest = 0

    fun onQueryChange(newValue: String) {
        _query.value = newValue
        if (newValue.isBlank()) {
            searchSubmitted = false
            _suggestions.value = emptyList()
            _typeaheadResults.value = emptyList()
            _results.value = null
            searchSession = null
            // The list switches from results to recent searches; without
            // this it can keep whatever scroll offset the results were left
            // at, landing the new, much shorter list somewhere other than
            // the top.
            _searchScrollReset.value += 1
            return
        }
        // Reset the submission gate so the suggestion pipelines fire again.
        searchSubmitted = false
        suggestRequests.tryEmit(newValue)
    }

    /** Commits the current query text and runs the full search. */
    fun submitSearch() {
        val q = _query.value.trim()
        if (q.isEmpty()) return
        searchSubmitted = true
        _suggestions.value = emptyList()
        _typeaheadResults.value = emptyList()
        runSearch(refresh = true)
    }

    /** Runs a term picked from a list rather than typed. */
    fun searchFor(term: String) {
        _query.value = term
        searchSubmitted = true
        _suggestions.value = emptyList()
        _typeaheadResults.value = emptyList()
        runSearch()
    }

    fun onFilterChange(value: SearchFilter) {
        if (_filter.value == value) return
        _filter.value = value
        searchSubmitted = true
        runSearch()
    }

    fun removeSearch(id: String) = SearchHistory.remove(id)

    fun clearSearchHistory() = SearchHistory.clear()

    private fun runSearch(refresh: Boolean = false) {
        val query = _query.value
        if (query.isBlank()) {
            // Nothing in flight can still overwrite this: the request id it
            // is checked against has already moved past it.
            newestSearchRequest++
            searchSession = null
            _searchLoadingMore.value = false
            _results.value = null
            return
        }
        val id = ++newestSearchRequest
        _searchScrollReset.value += 1
        searchSession = null
        _searchLoadingMore.value = false
        val filter = _filter.value
        val key = cacheKey(query, filter)
        scope.launch {
            // Something to look at immediately: the exact answer if this
            // query has been run before. Only fall back to a spinner without
            // one. An explicit submit still reaches the server even when the
            // same query is cached: that call is what records it in the
            // account's history.
            val exact = searchCache[key]
            _results.value = exact?.rows?.let { UiState.Success(it) } ?: UiState.Loading
            if (exact != null && !refresh) {
                searchSession = SearchSession(key, id, filter, exact.continuation)
                return@launch
            }
            if (filter.requiresAuth && !signedIn()) {
                _results.value = UiState.Error(librarySignInDescription)
                return@launch
            }
            // Signed in whenever there is an account: YouTube ranks a search
            // by the listener's history, and an anonymous one is what filled
            // results with songs the user never plays.
            val result = YtMusicRepository.searchPage(query, filter, anonymous = false)
            if (id != newestSearchRequest) return@launch
            _results.value = result.fold(
                onSuccess = { page ->
                    searchCache[key] = SearchCacheEntry(page.rows, page.continuation)
                    searchSession = SearchSession(key, id, filter, page.continuation)
                    UiState.Success(page.rows)
                },
                onFailure = { failure -> UiState.Error(failureMessage(failure)) },
            )
        }
    }

    /** Continues the visible search only when the list reaches its end. */
    fun loadMoreSearchResults() {
        val session = searchSession ?: return
        val token = session.continuation ?: return
        if (_searchLoadingMore.value) return
        _searchLoadingMore.value = true
        scope.launch {
            val next = YtMusicRepository.searchContinuation(token, session.filter)
            val stillCurrent = searchSession == session && session.requestId == newestSearchRequest
            if (stillCurrent) {
                next.onSuccess { page ->
                    val current = (_results.value as? UiState.Success)?.data.orEmpty()
                    val merged = (current + page.rows).distinctBy { it.searchKey() }
                    searchCache[session.key] = SearchCacheEntry(merged, page.continuation)
                    searchSession = session.copy(continuation = page.continuation)
                    _results.value = UiState.Success(merged)
                }
                _searchLoadingMore.value = false
            }
        }
    }

    /**
     * Text completions while typing, debounced. A failure is left on the
     * floor: there is no worthwhile way to report "couldn't suggest
     * anything" in a list of suggestions, and the typed text is standing
     * there as a working first row regardless.
     */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun startSuggestPipeline() {
        scope.launch {
            fun stillWanted(input: String) = _query.value == input && !searchSubmitted
            suggestRequests
                .debounce(SUGGEST_DEBOUNCE_MS)
                .collectLatest { input ->
                    if (!stillWanted(input)) return@collectLatest
                    val fetched = YtMusicRepository.searchSuggestions(input).getOrNull()
                        ?: return@collectLatest
                    if (!stillWanted(input)) return@collectLatest
                    _suggestions.value = listOf(input) +
                        fetched.filterNot { it.equals(input, ignoreCase = true) }
                }
        }
    }

    /** Live media results (tracks, artists, albums) for the current query. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun startTypeaheadPipeline() {
        scope.launch {
            fun stillWanted(input: String) = _query.value == input && !searchSubmitted
            suggestRequests
                .debounce(SUGGEST_DEBOUNCE_MS)
                .collectLatest { input ->
                    if (!stillWanted(input)) return@collectLatest
                    val page = YtMusicRepository.searchTypeahead(input).getOrNull()
                        ?: return@collectLatest
                    if (!stillWanted(input)) return@collectLatest
                    _typeaheadResults.value = page.rows
                }
        }
    }

    private fun cacheKey(query: String, filter: SearchFilter): String =
        query.trim().lowercase() + "|" + filter.name

    private fun SearchResult.searchKey(): String = when (this) {
        is SearchResult.TopTrack -> "track:" + song.videoId
        is SearchResult.Track -> "track:" + song.videoId
        is SearchResult.Browse -> "browse:" + item.browseId
    }

    // Last: property initializers run in textual order, and this starts
    // work that reads them.
    init {
        listener = identity()
        // Home goes out at once, signed in or out, as the phone's does.
        loadHome()
        if (signedIn()) loadLibrary()
        startSuggestPipeline()
        startTypeaheadPipeline()
        scope.launch {
            AuthUi.host.account.collect { account ->
                val key = account?.let { it.email.ifBlank { it.name } }
                if (key == listener) return@collect
                listener = key
                searchCache.clear()
                searchSession = null
                loadHome()
                if (signedIn()) loadLibrary()
                if (mixesRequested) loadMixes()
            }
        }
    }

    private companion object {
        const val SUGGEST_DEBOUNCE_MS = 180L
    }
}
