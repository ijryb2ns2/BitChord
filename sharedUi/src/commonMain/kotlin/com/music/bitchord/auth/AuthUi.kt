package com.music.bitchord.auth

import com.music.bitchord.data.model.Account
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the sign-in screen needs from the app around it: the two values the
 * settings and the account button read, and the two verbs the browser screen
 * raises. Installed once at start beside the platform hosts; until then the
 * standing host answers signed out, which is the honest answer with no store.
 */
interface AuthUiHost {
    /** Whether a captured session with a signing secret exists right now. */
    val signedIn: StateFlow<Boolean>

    /** Who the active profile says the listener is; null while signed out. */
    val account: StateFlow<Account?>

    /**
     * Validate and persist a capture from the browser. [onResult] reports
     * whether the API accepted the pair — false leaves the screen open with
     * the failure hint rather than saving something that cannot sign.
     */
    fun signIn(session: CapturedSession, mode: WebSessionMode, onResult: (Boolean) -> Unit)

    /** Forget the captured session and everything derived from it. */
    fun signOut()

    /** The saved account's cookie snapshot for the channel picker, if any. */
    fun switchChannelCookie(): String?
}

object AuthUi {
    @Volatile
    private var installed: AuthUiHost? = null

    fun install(host: AuthUiHost) {
        installed = host
    }

    val host: AuthUiHost get() = installed ?: StandingAuthHost
}

/** Signed out, and unable to persist a capture — the honest standing answer. */
private object StandingAuthHost : AuthUiHost {
    override val signedIn: StateFlow<Boolean> = MutableStateFlow(false)
    override val account: StateFlow<Account?> = MutableStateFlow(null)

    override fun signIn(session: CapturedSession, mode: WebSessionMode, onResult: (Boolean) -> Unit) {
        onResult(false)
    }

    override fun signOut() = Unit

    override fun switchChannelCookie(): String? = null
}
