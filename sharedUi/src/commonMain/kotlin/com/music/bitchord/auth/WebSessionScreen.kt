package com.music.bitchord.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.choose_profile
import com.music.bitchord.sharedui.resources.checking
import com.music.bitchord.sharedui.resources.close
import com.music.bitchord.sharedui.resources.profile_unavailable
import com.music.bitchord.sharedui.resources.sign_in_youtube_music
import com.music.bitchord.sharedui.resources.switch_profile_hint
import com.music.bitchord.sharedui.resources.use_this_profile
import org.jetbrains.compose.resources.stringResource as composeStringResource

/**
 * The in-app browser as a full page: Google's login (or the channel picker),
 * and the confirmation row once a signed-in Music page is showing.
 *
 * The credential itself never passes through app code — the platform WebView
 * holds it, and only the captured `ytcfg` identity comes back out. Android's
 * MainActivity draws this same layout over its own root; this is the shared
 * copy the iOS root mounts.
 */
@Composable
fun WebSessionScreen(
    mode: WebSessionMode,
    onClosed: () -> Unit,
    /** The capture was accepted: leave the screen and land where Android does. */
    onSignedIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Raised by "Use this profile", read by the browser as "take the session
    // from the page as it now stands". A counter rather than a flag so a
    // second tap, after a failed first one, is still a new request rather
    // than a value that was already true.
    var captureRequest by remember(mode) { mutableIntStateOf(0) }
    var captureFailed by remember(mode) { mutableStateOf(false) }
    var pageReady by remember(mode) { mutableStateOf(false) }
    var confirmingProfile by remember(mode) { mutableStateOf(false) }
    val auth = AuthUi.host

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClosed) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = composeStringResource(Res.string.close),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when (mode) {
                            WebSessionMode.SIGN_IN -> composeStringResource(Res.string.sign_in_youtube_music)
                            WebSessionMode.SWITCH_CHANNEL -> composeStringResource(Res.string.choose_profile)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (pageReady) {
                        Text(
                            text = if (captureFailed) {
                                composeStringResource(Res.string.profile_unavailable)
                            } else {
                                composeStringResource(Res.string.switch_profile_hint)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                }
                if (pageReady) {
                    TextButton(
                        onClick = {
                            captureFailed = false
                            confirmingProfile = true
                            captureRequest++
                        },
                        enabled = !confirmingProfile,
                    ) {
                        Text(
                            if (confirmingProfile) {
                                composeStringResource(Res.string.checking)
                            } else {
                                composeStringResource(Res.string.use_this_profile)
                            },
                        )
                    }
                }
            }
            MusicWebView(
                mode = mode,
                initialCookie = if (mode == WebSessionMode.SWITCH_CHANNEL) {
                    auth.switchChannelCookie()
                } else {
                    null
                },
                captureRequest = captureRequest,
                onPageReady = { pageReady = it },
                onCaptureUnavailable = {
                    confirmingProfile = false
                    captureFailed = true
                },
                onCaptured = { session ->
                    auth.signIn(session, mode) { accepted ->
                        confirmingProfile = false
                        if (accepted) {
                            onClosed()
                            if (mode == WebSessionMode.SIGN_IN) onSignedIn()
                        } else {
                            captureFailed = true
                        }
                    }
                },
            )
        }
    }
}
