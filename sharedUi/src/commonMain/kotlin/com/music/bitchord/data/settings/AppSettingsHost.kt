package com.music.bitchord.data.settings

import com.music.bitchord.data.proxy.ProxyConfig

/**
 * The platform services AppSettings touches beyond the preference file
 * itself: networking, retry bookkeeping, auth publication, and the
 * context-bound stores that live behind it on Android.
 *
 * AppSettings reads and writes state; the side effects that have to reach a
 * live subsystem — invalidating OkHttp keep-alives when the proxy changes,
 * bumping the scrobble retry clocks, telling SmbAuth the share moved — land
 * here, so commonMain never sees OkHttp, ConnectivityManager, or BuildConfig.
 * Android's implementation forwards to the original objects; iOS installs a
 * host whose members reach the iOS equivalents (or, for subsystems that do
 * not exist there yet, record the value the preference already holds and
 * log which capability is pending — never a silent no-op).
 *
 * [secrets] rides along because init receives the host as a whole: the
 * Android host wraps AuthStore, the iOS host wraps Keychain.
 */
interface AppSettingsHost {
    val secrets: SecretStore

    /** ProxyRouter.setGlobal — new connections use the given proxy. */
    fun setProxyGlobal(config: ProxyConfig)

    /** Http.evictConnections — a proxy change drops pooled keep-alives. */
    fun evictHttpConnections()

    /** StreamResolver.forgetResolved — a proxy change invalidates streams. */
    fun forgetResolvedStreams()

    fun clearLastFmRetry()
    fun clearListenBrainzRetry()
    fun clearResonanceRetry()

    fun invalidateSpotifyToken()

    /** AutoMixVisualFeed.state.value?.generation, or null when the art
     *  transition has not been installed yet. */
    fun autoMixVisualFeedGeneration(): Long?

    fun updateSmbAuth(
        host: String,
        share: String,
        basePath: String,
        username: String,
        password: String,
    )

    fun updateWebDavAuth(url: String, username: String, password: String)

    /** BuildConfig.LASTFM_API_KEY/SECRET fallbacks for a fresh install. */
    val lastfmApiKeyFallback: String
    val lastfmSecretFallback: String

    /** Init side effects that need a platform context: on Android the
     *  LocalPlaylistStore + OfflinePlaylists warm-up and the metered-connection
     *  watch; on iOS the stores that have a real backing store. */
    fun onAppSettingsInit()

    /** Start watching the connection's metered state; the platform calls
     *  [onChange] on every change (null = unknown). */
    fun watchMeteredConnection(onChange: (Boolean?) -> Unit)
}
