package com.music.bitchord.auth

import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.model.Account
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** What verifying a [CapturedSession] settled on. */
sealed interface VerifyOutcome {
    /**
     * The cookie/profile pair checked out against the API and is persisted:
     * [stored] is the registry entry as saved, under [accountId], showing
     * [profile] as the active identity.
     */
    data class Accepted(
        val account: Account,
        val stored: GoogleAccountSession,
        val accountId: String,
        val profile: YouTubeProfile,
    ) : VerifyOutcome

    /** The API refused the pair; the previous identity has been restored. */
    data object Rejected : VerifyOutcome
}

/**
 * Validates the exact cookie/profile pair before writing any of it.
 *
 * The old implementation persisted first and unconditionally set signed in;
 * a half-finished channel chooser therefore became a durable broken
 * "Personal" account. Here the API sees the candidate first: only a profile
 * that answers as itself is written to [store], and a refusal puts request
 * signing back exactly as it was after a rejected candidate.
 */
suspend fun verifyCapturedSession(
    session: CapturedSession,
    mode: WebSessionMode,
    store: SessionStore,
): VerifyOutcome {
    if (!session.loggedIn) return VerifyOutcome.Rejected

    val oldAccountId = store.activeAccountId
    val oldProfileId = store.activeProfileId

    Innertube.cookie = session.cookie
    Innertube.adoptSessionScope(
        pageId = session.pageId,
        dataSyncId = session.dataSyncId,
        authUser = session.authUser,
        visitorData = session.visitorData,
        clientVersion = session.clientVersion,
        loggedIn = true,
    )
    Innertube.selectChannel(session.pageId, session.dataSyncId, session.authUser)

    val account = withTimeoutOrNull(20_000L) {
        var result = YtMusicRepository.account()
        if (result.isFailure) {
            delay(750L)
            result = YtMusicRepository.account()
        }
        result.getOrNull()
    }
    if (account == null) {
        restoreActiveSession(oldAccountId, oldProfileId, store)
        return VerifyOutcome.Rejected
    }

    // A channel switch is another identity under the same Google login, never
    // a new Google account. For a fresh sign-in, matching a non-empty email
    // upgrades the existing entry instead of adding a duplicate after cookies
    // rotate.
    val accountId = when (mode) {
        WebSessionMode.SWITCH_CHANNEL -> oldAccountId
        WebSessionMode.SIGN_IN -> store.sessions.firstOrNull {
            account.email.isNotBlank() && it.email.equals(account.email, ignoreCase = true)
        }?.accountId ?: sessionId(session.cookie, null)
    } ?: run {
        restoreActiveSession(oldAccountId, oldProfileId, store)
        return VerifyOutcome.Rejected
    }

    val previous = store.sessions.firstOrNull { it.accountId == accountId }
    val selectedProfileId = profileId(session.pageId, session.dataSyncId, account.name)
    val profile = YouTubeProfile(
        profileId = selectedProfileId,
        name = account.name,
        handle = account.email,
        avatar = account.thumbnailUrl,
        pageId = session.pageId,
        dataSyncId = session.dataSyncId,
        authUser = session.authUser,
        isBrandAccount = session.pageId != null,
    )
    val hasRealIdentity = profile.pageId != null || profile.dataSyncId != null
    val profiles = previous?.profiles.orEmpty().filterNot { known ->
        known.profileId == profile.profileId ||
            (hasRealIdentity && known.profileId.startsWith("profile:"))
    } + profile
    val stored = GoogleAccountSession(
        accountId = accountId,
        cookie = session.cookie,
        name = account.name,
        email = account.email,
        profiles = profiles,
        activeProfileId = profile.profileId,
    )

    store.upsertSession(stored)
    store.cookie = session.cookie // legacy compatibility only
    return VerifyOutcome.Accepted(account, stored, accountId, profile)
}

/** Put request signing back exactly as it was after a rejected candidate. */
private fun restoreActiveSession(accountId: String?, selectedProfileId: String?, store: SessionStore) {
    val account = store.sessions.firstOrNull { it.accountId == accountId }
    val profile = account?.profiles?.firstOrNull { it.profileId == selectedProfileId }
    Innertube.cookie = account?.cookie
    Innertube.selectChannel(profile?.pageId, profile?.dataSyncId, profile?.authUser)
}
