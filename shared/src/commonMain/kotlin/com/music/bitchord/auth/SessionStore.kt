package com.music.bitchord.auth

/**
 * Where captured logins are kept, behind the one interface the verifier and
 * the sign-in screens write through: the phone answers from its encrypted
 * store, iOS from the Keychain, and the verifier never sees the difference.
 */
interface SessionStore {
    /** Every Google login this device has captured, in selector order. */
    val sessions: List<GoogleAccountSession>

    /** The single-cookie legacy slot; written alongside a capture for compatibility. */
    var cookie: String?

    val activeAccountId: String?
    val activeProfileId: String?

    /** Inserts or replaces [session] and makes it the active one. */
    fun upsertSession(session: GoogleAccountSession)

    /** Whether a captured session with a signing secret exists right now. */
    val isSignedIn: Boolean
}
