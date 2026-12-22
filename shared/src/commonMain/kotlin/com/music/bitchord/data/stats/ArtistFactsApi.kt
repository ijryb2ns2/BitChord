package com.music.bitchord.data.stats

/**
 * What [ListeningStats] asks the app's artist-fact service.
 *
 * The service itself runs on okhttp and Android's settings, so it stays in
 * the app; the Application wires it into [ListeningStats.artistFacts] at
 * startup. A null seam behaves the way a service that has not started does:
 * lookups fall back to what the bucket already holds and notices are dropped.
 */
interface ArtistFactsApi {
    /** Bumped whenever anything new is learned — part of the summary's cache key. */
    val revision: Int

    /** Ask for whatever is not known yet about this artist. */
    fun noticed(artist: String)

    fun imageFor(artist: String): String?

    fun browseIdFor(artist: String): String?

    fun genresFor(artist: String): List<String>
}
