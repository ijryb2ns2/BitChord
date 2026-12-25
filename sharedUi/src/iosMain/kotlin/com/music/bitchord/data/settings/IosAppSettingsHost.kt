@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.data.settings

import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.proxy.ProxyConfig
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSMutableDictionary
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * The [AppSettingsHost] on iOS: preferences persist through the common
 * store, credentials live in the Keychain (the same SecItem pattern as
 * IosSessionStore, in its own service so auth cookies and settings secrets
 * never share an item), and subsystems that do not exist on this platform
 * yet record that the preference value is kept and the capability is
 * pending — never a silent no-op, per the interface's contract.
 */
internal object IosAppSettingsHost : AppSettingsHost {

    override val secrets: SecretStore = KeychainSecrets

    override fun setProxyGlobal(config: ProxyConfig) =
        pending("ProxyRouter.setGlobal — new connections will not use the proxy yet")

    override fun evictHttpConnections() =
        pending("Http.evictConnections — pooled keep-alives are not evicted yet")

    override fun forgetResolvedStreams() =
        pending("StreamResolver.forgetResolved — resolved streams are not dropped yet")

    override fun clearLastFmRetry() = pending("ScrobbleRetry.clearLastFm")

    override fun clearListenBrainzRetry() = pending("ScrobbleRetry.clearListenBrainz")

    override fun clearResonanceRetry() = pending("ScrobbleRetry.clearResonance")

    override fun invalidateSpotifyToken() = pending("SpotifyToken.invalidate")

    /** The visual feed is Android's canvas pipeline; null means "not installed". */
    override fun autoMixVisualFeedGeneration(): Long? = null

    override fun updateSmbAuth(
        host: String,
        share: String,
        basePath: String,
        username: String,
        password: String,
    ) = pending("SmbAuth.update — the share credentials are kept in preferences only")

    override fun updateWebDavAuth(url: String, username: String, password: String) =
        pending("WebDavAuth.update — the WebDAV credentials are kept in preferences only")

    /** The Last.fm keys are injected into the Android build only; the scrobble
     *  wave brings them (and a real fallback) to iOS. */
    override val lastfmApiKeyFallback: String = ""

    override val lastfmSecretFallback: String = ""

    override fun onAppSettingsInit() =
        pending("LocalPlaylistStore/OfflinePlaylists warm-up — the offline library wave")

    override fun watchMeteredConnection(onChange: (Boolean?) -> Unit) {
        // Unknown until the connectivity watch lands: the rows treat null as
        // "no badge", which is the honest answer rather than a guessed one.
        onChange(null)
        pending("metered-connection watch — badge gating stays neutral")
    }

    private fun pending(what: String) {
        DebugLog.w("BitChord", "iOS: $what (preference value itself is saved)")
    }
}

/**
 * [SecretStore] over the Keychain: one generic-password item per secret,
 * service-scoped so the store is wiped with the app and never collides with
 * the auth cookies in IosSessionStore's own service.
 */
private object KeychainSecrets : SecretStore {

    private const val SERVICE = "com.music.bitchord.secrets"

    override fun settingSecret(key: String): String? = read(key)

    override fun setSettingSecret(key: String, value: String?) {
        if (value == null) delete(key) else save(key, value)
    }

    override fun hasSettingSecret(key: String): Boolean = read(key) != null

    override var discordToken: String?
        get() = read("discord_token")
        set(value) {
            if (value == null) delete("discord_token") else save("discord_token", value)
        }

    override var webdavPassword: String?
        get() = read("webdav_password")
        set(value) {
            if (value == null) delete("webdav_password") else save("webdav_password", value)
        }

    override var smbPassword: String?
        get() = read("smb_password")
        set(value) {
            if (value == null) delete("smb_password") else save("smb_password", value)
        }

    @OptIn(ExperimentalForeignApi::class)
    private fun save(account: String, value: String): Boolean {
        val changes = NSMutableDictionary().apply {
            setObject(value.toData(), kSecValueData.bridged())
            setObject(
                kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly.bridged(),
                kSecAttrAccessible.bridged(),
            )
        }
        val updated = identity(account).useCF { q -> changes.useCF { c -> SecItemUpdate(q, c) } }
        val status = if (updated == errSecItemNotFound) {
            identity(account).apply {
                setObject(value.toData(), kSecValueData.bridged())
                setObject(
                    kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly.bridged(),
                    kSecAttrAccessible.bridged(),
                )
            }.useCF { SecItemAdd(it, null) }
        } else {
            updated
        }
        if (status != errSecSuccess) {
            DebugLog.w("BitChord", "Keychain secret write of $account failed ($status)")
            return false
        }
        return true
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun delete(account: String) {
        val status = identity(account).useCF { SecItemDelete(it) }
        if (status != errSecSuccess && status != errSecItemNotFound) {
            DebugLog.w("BitChord", "Keychain secret delete of $account failed ($status)")
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun read(account: String): String? = memScoped {
        val out = alloc<CFTypeRefVar>()
        val query = identity(account).apply {
            setObject(kSecMatchLimitOne.bridged(), kSecMatchLimit.bridged())
        }
        val status = query.useCF { q ->
            // kSecReturnData must be the CF boolean itself (an NSNumber would
            // be boxed as a CFNumber -> errSecParam).
            CFDictionarySetValue(q?.reinterpret(), kSecReturnData, kCFBooleanTrue)
            SecItemCopyMatching(q, out.ptr)
        }
        if (status != errSecSuccess) return@memScoped null
        (CFBridgingRelease(out.value) as? NSData)?.utf8String()
    }

    private fun identity(account: String): NSMutableDictionary = NSMutableDictionary().apply {
        setObject(kSecClassGenericPassword.bridged(), kSecClass.bridged())
        setObject(SERVICE, kSecAttrService.bridged())
        setObject(account, kSecAttrAccount.bridged())
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun CFStringRef?.bridged(): NSString = CFBridgingRelease(CFRetain(this)) as NSString

@OptIn(ExperimentalForeignApi::class)
private inline fun <R> NSMutableDictionary.useCF(block: (CFDictionaryRef?) -> R): R {
    val retained = CFBridgingRetain(this)
    try {
        @Suppress("UNCHECKED_CAST")
        return block(retained as CFDictionaryRef?)
    } finally {
        CFBridgingRelease(retained)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun String.toData(): NSData =
    (this as NSString).dataUsingEncoding(NSUTF8StringEncoding)!!

@OptIn(ExperimentalForeignApi::class)
private fun NSData.utf8String(): String? =
    NSString.create(data = this, encoding = NSUTF8StringEncoding) as String?
