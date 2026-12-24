package com.music.bitchord.data.settings

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.music.bitchord.R
import com.music.bitchord.auth.AuthStore
import com.music.bitchord.data.Http
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.canvas.SpotifyToken
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.data.proxy.ProxyConfig
import com.music.bitchord.data.proxy.ProxyRouter
import com.music.bitchord.data.scrobbling.ScrobbleRetry
import com.music.bitchord.data.smb.SmbAuth
import com.music.bitchord.data.spotify.LocalPlaylistStore
import com.music.bitchord.data.webdav.WebDavAuth
import com.music.bitchord.data.webdav.update
import com.music.bitchord.playback.AutoMixVisualFeed

/**
 * [SecretStore] over the application's AuthStore: same methods, same
 * encrypted file, so credentials keep the exact storage they had before
 * AppSettings moved into common code.
 */
class AuthStoreSecrets(private val store: AuthStore) : SecretStore {
    override fun settingSecret(key: String): String? = store.settingSecret(key)

    override fun setSettingSecret(key: String, value: String?) =
        store.setSettingSecret(key, value)

    override fun hasSettingSecret(key: String): Boolean = store.hasSettingSecret(key)

    override var discordToken: String?
        get() = store.discordToken
        set(value) {
            store.discordToken = value
        }

    override var webdavPassword: String?
        get() = store.webdavPassword
        set(value) {
            store.webdavPassword = value
        }

    override var smbPassword: String?
        get() = store.smbPassword
        set(value) {
            store.smbPassword = value
        }
}

/**
 * The Android [AppSettingsHost]: every member forwards to the object the
 * migration left behind, so the behaviour is the same code path as before —
 * only the call site moved. Constructed once by the application and passed
 * into [AppSettings.init].
 */
class AndroidAppSettingsHost(
    private val context: Context,
    override val secrets: SecretStore,
    override val lastfmApiKeyFallback: String,
    override val lastfmSecretFallback: String,
) : AppSettingsHost {

    override fun setProxyGlobal(config: ProxyConfig) {
        ProxyRouter.setGlobal(config)
    }

    override fun evictHttpConnections() {
        Http.evictConnections()
    }

    override fun forgetResolvedStreams() {
        StreamResolver.forgetResolved()
    }

    override fun clearLastFmRetry() {
        ScrobbleRetry.clearLastFm()
    }

    override fun clearListenBrainzRetry() {
        ScrobbleRetry.clearListenBrainz()
    }

    override fun clearResonanceRetry() {
        ScrobbleRetry.clearResonance()
    }

    override fun invalidateSpotifyToken() {
        SpotifyToken.invalidate()
    }

    override fun autoMixVisualFeedGeneration(): Long? =
        AutoMixVisualFeed.state.value?.generation

    override fun updateSmbAuth(
        host: String,
        share: String,
        basePath: String,
        username: String,
        password: String,
    ) {
        SmbAuth.update(host, share, basePath, username, password)
    }

    override fun updateWebDavAuth(url: String, username: String, password: String) {
        WebDavAuth.update(url, username, password)
    }

    override fun onAppSettingsInit() {
        LocalPlaylistStore.init(context)
        OfflinePlaylists.init(
            context,
            likedTitle = context.getString(R.string.auto_liked),
        )
    }

    override fun watchMeteredConnection(onChange: (Boolean?) -> Unit) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val refresh = {
            onChange(
                runCatching {
                    if (manager.activeNetwork == null) null else manager.isActiveNetworkMetered
                }.getOrNull(),
            )
        }
        refresh()
        runCatching {
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = refresh()

                    override fun onLost(network: Network) = refresh()

                    override fun onCapabilitiesChanged(
                        network: Network,
                        capabilities: NetworkCapabilities,
                    ) = refresh()
                },
            )
        }
    }
}
