package com.music.bitchord.auth

import com.music.bitchord.data.DebugLog as Log
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Foundation.NSUTF8StringEncoding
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
 * The durable account registry on iOS, kept in the Keychain — the store
 * iOS gives credentials, matching the phone's encrypted-at-rest answer for
 * the same two secrets. A Keychain that cannot be used degrades to plain
 * preferences rather than crashing on launch, the same bargain
 * [com.music.bitchord.auth.AuthStore] makes with its Keystore.
 */
class IosSessionStore : SessionStore {

    private val defaults = NSUserDefaults.standardUserDefaults

    override val sessions: List<GoogleAccountSession>
        get() = file().sessions

    override var cookie: String?
        get() = file().cookie
        set(value) = update { it.copy(cookie = value) }

    override val activeAccountId: String?
        get() = file().activeAccountId

    override val activeProfileId: String?
        get() = file().activeProfileId

    override fun upsertSession(session: GoogleAccountSession) = update { file ->
        val existing = file.sessions.indexOfFirst { it.accountId == session.accountId }
        val next = if (existing >= 0) {
            file.sessions.toMutableList().apply { set(existing, session) }
        } else {
            file.sessions + session
        }
        file.copy(
            sessions = next,
            activeAccountId = session.accountId,
            activeProfileId = session.activeProfileId,
        )
    }

    override val isSignedIn: Boolean
        get() = sessions.firstOrNull { it.accountId == activeAccountId }
            ?.cookie
            ?.let { cookieHasApiSid(it) } == true

    /** Forget every captured login; the browser's jar is cleared separately. */
    fun clear() {
        keychain.delete(ACCOUNT)
        defaults.removeObjectForKey(KEY)
    }

    private fun file(): AuthFile = runCatching {
        val raw = keychain.read(ACCOUNT) ?: defaults.stringForKey(KEY) ?: return AuthFile()
        Json { ignoreUnknownKeys = true }.decodeFromString(AuthFile.serializer(), raw)
    }.getOrElse {
        Log.w("BitChord", "auth store unreadable: ${it.message}")
        AuthFile()
    }

    private fun update(block: (AuthFile) -> AuthFile) {
        val next = block(file())
        val raw = Json.encodeToString(AuthFile.serializer(), next)
        // Keychain first: the encrypted answer is the one that must land, and
        // the plain copy is only the fallback a later launch reads if it did.
        val stored = keychain.write(ACCOUNT, raw)
        if (!stored) defaults.setObject(raw, forKey = KEY)
    }

    companion object {
        private const val ACCOUNT = "bitchord_auth"
        private const val KEY = "bitchord_auth_ios"
    }
}

@Serializable
private data class AuthFile(
    val sessions: List<GoogleAccountSession> = emptyList(),
    val cookie: String? = null,
    val activeAccountId: String? = null,
    val activeProfileId: String? = null,
)

/**
 * The `kSec*` constants are `CFStringRef`s; each is bridged to `NSString`
 * explicitly (a raw CPointer handed to `setObject` would be boxed). CFRetain
 * before CFBridgingRelease keeps the immortal constants balanced. Adapted
 * from schaurian/schautrack's Keychain (MIT).
 */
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

/** One generic-password item, readable after the first unlock, never migrated. */
@OptIn(ExperimentalForeignApi::class)
private object keychain {
    const val SERVICE = "com.music.bitchord.auth"

    fun read(account: String): String? = memScoped {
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

    /** @return whether the value landed in the Keychain (false = caller falls back). */
    fun write(account: String, value: String): Boolean {
        val changes = NSMutableDictionary().apply {
            setObject(value.toData(), kSecValueData.bridged())
            setObject(kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly.bridged(), kSecAttrAccessible.bridged())
        }
        val updated = identity(account).useCF { q -> changes.useCF { c -> SecItemUpdate(q, c) } }
        val status = if (updated == errSecItemNotFound) {
            identity(account).apply {
                setObject(value.toData(), kSecValueData.bridged())
                setObject(kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly.bridged(), kSecAttrAccessible.bridged())
            }.useCF { SecItemAdd(it, null) }
        } else {
            updated
        }
        if (status != errSecSuccess) {
            Log.w("BitChord", "Keychain write of $account failed ($status)")
            return false
        }
        return true
    }

    fun delete(account: String) {
        val status = identity(account).useCF { SecItemDelete(it) }
        if (status != errSecSuccess && status != errSecItemNotFound) {
            Log.w("BitChord", "Keychain delete of $account failed ($status)")
        }
    }

    private fun identity(account: String): NSMutableDictionary = NSMutableDictionary().apply {
        setObject(kSecClassGenericPassword.bridged(), kSecClass.bridged())
        setObject(SERVICE, kSecAttrService.bridged())
        setObject(account, kSecAttrAccount.bridged())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun String.toData(): NSData =
    (this as NSString).dataUsingEncoding(NSUTF8StringEncoding)!!

@OptIn(ExperimentalForeignApi::class)
private fun NSData.utf8String(): String? =
    NSString.create(data = this, encoding = NSUTF8StringEncoding) as String?
