package com.music.bitchord.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.add_to_playlist
import com.music.bitchord.sharedui.resources.add_to_queue
import com.music.bitchord.sharedui.resources.close
import com.music.bitchord.sharedui.resources.dislike
import com.music.bitchord.sharedui.resources.download
import com.music.bitchord.sharedui.resources.ios_feature_unavailable
import com.music.bitchord.sharedui.resources.like
import com.music.bitchord.sharedui.resources.open_album
import com.music.bitchord.sharedui.resources.open_artist
import com.music.bitchord.sharedui.resources.play_next
import com.music.bitchord.sharedui.resources.share
import com.music.bitchord.sharedui.resources.song_info
import com.music.bitchord.sharedui.resources.start_radio
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private enum class SongSheetPage { Main, Playlists }

/**
 * The song menu a long-press (or the row's ⋮) opens — the shared root's answer
 * to the phone's song sheet. Like/Dislike write through [LikeState] and the
 * account rating, rolled back when the account refuses; radio, play-next and
 * queue go through the root's transport callbacks; sharing copies the watch
 * link. Rows this root cannot serve yet — downloads, and the artist/album
 * pages of the detail wave — stay visible but say so in place, the way the
 * settings rows do, rather than vanishing or pretending to work.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SongActionsSheet(
    song: Song?,
    signedIn: Boolean,
    likeStatus: LikeStatus,
    onDismiss: () -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onStartRadio: (Song) -> Unit,
    onUnavailable: () -> Unit,
) {
    val current = song ?: return
    val videoId = current.videoId
    var page by remember(videoId) { mutableStateOf(SongSheetPage.Main) }
    var showInfo by remember(videoId) { mutableStateOf(false) }
    var playlists by remember(videoId) { mutableStateOf<List<UserPlaylist>?>(null) }
    var playlistError by remember(videoId) { mutableStateOf<String?>(null) }
    var adding by remember(videoId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    fun rate(status: LikeStatus) {
        if (!signedIn) {
            onUnavailable()
            return
        }
        val previous = LikeState.overrides.value[videoId] ?: LikeStatus.INDIFFERENT
        LikeState.set(videoId, status)
        scope.launch {
            YtMusicRepository.rate(videoId, status).onFailure {
                LikeState.set(videoId, previous)
            }
        }
    }

    LaunchedEffect(page) {
        if (page == SongSheetPage.Playlists && playlists == null && playlistError == null) {
            YtMusicRepository.userPlaylists()
                .onSuccess { playlists = it }
                .onFailure { playlistError = it.message ?: it.toString() }
        }
    }

    // The account's own rating for this song, where the row states one —
    // seeded liked songs cover LIKE, but a dislike from another session
    // only shows up here.
    LaunchedEffect(videoId) {
        YtMusicRepository.songMenu(videoId).onSuccess { menu ->
            LikeState.rememberStated(videoId, menu.likeStatus)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
        ) {
            SongSheetHeader(current)
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            when (page) {
                SongSheetPage.Main -> {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                        ) {
                            SongSheetTopAction(
                                icon = if (likeStatus == LikeStatus.LIKE) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                label = stringResource(Res.string.like),
                                active = likeStatus == LikeStatus.LIKE,
                                enabled = signedIn,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    rate(if (likeStatus == LikeStatus.LIKE) LikeStatus.INDIFFERENT else LikeStatus.LIKE)
                                },
                            )
                            SongSheetTopAction(
                                icon = Icons.Rounded.ThumbDown,
                                label = stringResource(Res.string.dislike),
                                active = likeStatus == LikeStatus.DISLIKE,
                                enabled = signedIn,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    rate(if (likeStatus == LikeStatus.DISLIKE) LikeStatus.INDIFFERENT else LikeStatus.DISLIKE)
                                },
                            )
                            SongSheetTopAction(
                                icon = Icons.Rounded.IosShare,
                                label = stringResource(Res.string.share),
                                active = false,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    clipboard.setText(AnnotatedString("https://music.youtube.com/watch?v=$videoId"))
                                    onDismiss()
                                },
                            )
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                        SongSheetRow(
                            icon = Icons.Rounded.PlaylistAdd,
                            title = stringResource(Res.string.add_to_playlist),
                            trailingChevron = true,
                            onClick = { page = SongSheetPage.Playlists },
                        )
                        SongSheetRow(
                            icon = Icons.Rounded.Radio,
                            title = stringResource(Res.string.start_radio),
                            onClick = {
                                onStartRadio(current)
                                onDismiss()
                            },
                        )
                        SongSheetRow(
                            icon = Icons.Rounded.SkipNext,
                            title = stringResource(Res.string.play_next),
                            onClick = {
                                onPlayNext(current)
                                onDismiss()
                            },
                        )
                        SongSheetRow(
                            icon = Icons.Rounded.QueueMusic,
                            title = stringResource(Res.string.add_to_queue),
                            onClick = {
                                onAddToQueue(current)
                                onDismiss()
                            },
                        )
                        SongSheetUnavailableRow(
                            icon = Icons.Rounded.Download,
                            title = stringResource(Res.string.download),
                        )
                        SongSheetUnavailableRow(
                            icon = Icons.Rounded.Album,
                            title = stringResource(Res.string.open_album),
                            subtitle = current.albumName,
                        )
                        SongSheetUnavailableRow(
                            icon = Icons.Rounded.Mic,
                            title = stringResource(Res.string.open_artist),
                            subtitle = current.artist.takeIf { it.isNotBlank() },
                        )
                        SongSheetRow(
                            icon = Icons.Rounded.Info,
                            title = stringResource(Res.string.song_info),
                            onClick = { showInfo = true },
                        )
                    }
                }
                SongSheetPage.Playlists -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { page = SongSheetPage.Main }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(Res.string.add_to_playlist),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    val error = playlistError
                    val loaded = playlists
                    when {
                        error != null -> Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                        loaded == null -> Text(
                            text = "…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                        else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(loaded) { playlist ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !adding, role = Role.Button) {
                                            adding = true
                                            playlistError = null
                                            scope.launch {
                                                YtMusicRepository.addToPlaylist(
                                                    playlist.playlistId,
                                                    listOf(videoId),
                                                ).onSuccess { onDismiss() }
                                                    .onFailure {
                                                        adding = false
                                                        playlistError = it.message ?: it.toString()
                                                    }
                                            }
                                        }
                                        .padding(horizontal = 20.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        playlist.thumbnailUrl?.let { url ->
                                            AsyncImage(
                                                model = url,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(44.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = playlist.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (playlist.subtitle.isNotBlank()) {
                                            Text(
                                                text = playlist.subtitle,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(stringResource(Res.string.song_info)) },
            text = {
                Column {
                    Text(current.title, style = MaterialTheme.typography.titleSmall)
                    if (current.artist.isNotBlank()) {
                        Text(
                            current.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val duration = current.durationText ?: formatSongDuration(current.durationMillis())
                    if (duration != null) {
                        Text(
                            duration,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        videoId,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) {
                    Text(stringResource(Res.string.close))
                }
            },
        )
    }
}

private fun formatSongDuration(ms: Long): String? {
    if (ms <= 0L) return null
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return "$minutes:$seconds"
}

@Composable
private fun SongSheetHeader(song: Song) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val url = song.thumbnailUrl
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp),
                )
            } else {
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (song.artist.isNotBlank()) {
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SongSheetTopAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = when {
        active -> MaterialTheme.colorScheme.primary
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(28.dp), tint = tint)
        Spacer(Modifier.size(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun SongSheetRow(
    icon: ImageVector,
    title: String,
    trailingChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingChevron) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, Modifier.size(20.dp))
        }
    }
}

/** A row this root cannot serve yet: drawn, quiet, and saying so in place. */
@Composable
private fun SongSheetUnavailableRow(icon: ImageVector, title: String, subtitle: String? = null) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(24.dp), tint = tint)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint, maxLines = 1)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            stringResource(Res.string.ios_feature_unavailable),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}
