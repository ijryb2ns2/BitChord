package com.music.bitchord.auth

import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.model.Account
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The iOS answer behind [AuthUi]: validates a capture through the same
 * verifier the phone runs, keeps the registry in the Keychain, and seeds the
 * two UI flows from what a previous launch saved.
 */
internal object IosAuthUiHost : AuthUiHost {

    private val store = IosSessionStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _signedIn = MutableStateFlow(false)
    private val _account = MutableStateFlow<Account?>(null)

    override val signedIn: StateFlow<Boolean> = _signedIn
    override val account: StateFlow<Account?> = _account

    init {
        _signedIn.value = store.isSignedIn
        _account.value = activeProfileOrNull()?.let { profile ->
            Account(name = profile.name, email = profile.handle, thumbnailUrl = profile.avatar)
        }
        // Whether the channel the listener last picked is still the one the
        // store records — a plain-prefs fallback read on a device whose
        // Keychain this build cannot unwrap still answers honestly.
        if (_signedIn.value) Log.d("BitChord", "restored session for ${_account.value?.name}")
        // Cold start, as BitChordApplication restores the phone's session:
        // the cookie first, then which channel it acts as, then the scope
        // refresh in the background. Without this the feeds would ask
        // anonymously while the UI believes a listener is signed in.
        val activeSession = store.sessions.firstOrNull { it.accountId == store.activeAccountId }
        if (activeSession != null) {
            Innertube.cookie = activeSession.cookie
            activeProfileOrNull()?.let { profile ->
                Innertube.selectChannel(profile.pageId, profile.dataSyncId, profile.authUser)
            }
            scope.launch { runCatching { Innertube.ensureSessionScope() } }
        }
    }

    override fun signIn(session: CapturedSession, mode: WebSessionMode, onResult: (Boolean) -> Unit) {
        scope.launch {
            val outcome = verifyCapturedSession(session, mode, store)
            if (outcome is VerifyOutcome.Rejected) {
                onResult(false)
                return@launch
            }
            outcome as VerifyOutcome.Accepted
            _signedIn.value = true
            _account.value = outcome.account
            onResult(true)
        }
    }

    override fun signOut() {
        store.clear()
        _signedIn.value = false
        _account.value = null
        Innertube.cookie = null
        Innertube.adoptSessionScope(
            pageId = null,
            dataSyncId = null,
            authUser = null,
            visitorData = null,
            clientVersion = null,
            loggedIn = false,
        )
        // The browser's own jar holds the Google login the next sign-in would
        // be recognised by — the same clearing the phone does on sign-out.
        clearGoogleCookiesOnSignOut()
    }

    override fun switchChannelCookie(): String? =
        store.sessions.firstOrNull { it.accountId == store.activeAccountId }?.cookie

    private fun activeProfileOrNull(): YouTubeProfile? {
        val active = store.sessions.firstOrNull { it.accountId == store.activeAccountId } ?: return null
        return active.profiles.firstOrNull { it.profileId == active.activeProfileId } ?: active.profiles.firstOrNull()
    }
}

/** Clears the shared WK jar's Google cookies; defined beside the WebView. */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun clearGoogleCookiesOnSignOut() {
    val store = platform.WebKit.WKWebsiteDataStore.defaultDataStore().httpCookieStore
    clearGoogleCookies(store) { }
}
