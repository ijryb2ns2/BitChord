@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sha256
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.StoredBucket
import com.music.bitchord.playback.audio.bitperfect.BitPerfectStatus
import com.music.bitchord.playback.smart.AutomixModelState
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.app_icon_default
import com.music.bitchord.sharedui.resources.ic_logo
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.painterResource
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSMutableData
import platform.Foundation.appendBytes
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithURL
import platform.Foundation.dataUsingEncoding
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.music.bitchord.sharedui.resources.ios_feature_unavailable
import com.music.bitchord.sharedui.resources.ios_source_builtin_active
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import org.jetbrains.compose.resources.stringResource

/**
 * The settings screen's services on iOS.
 *
 * Everything the common sheet drives that has a real answer here gets one:
 * the Automix model files are fetched from the same release assets Android
 * uses (same names, sizes and SHA-256), the backup round trip writes the
 * same schema Android reads and applies — preferences and listening months
 * both — the image cache is coil's, and the folder label comes off the
 * document the picker handed back. Subsystems that are Android's (USB
 * DAC / bit-perfect, Wear, LAN connect, Drive auth, karaoke hardware)
 * answer with the honest idle state their rows already know how to print,
 * and the actions those rows cannot reach are guarded by those same states
 * (a null DAC volume hides the slider; a false bit-perfect ready drops the
 * footer).
 */
internal object IosSettingsHost : SettingsHost {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // — Listen Together / Connect-to-PC: the sockets wave —
    override val party: StateFlow<PartySettingsView> = MutableStateFlow(PartySettingsView())
    override val connectLan: StateFlow<ConnectLanView> = MutableStateFlow(ConnectLanView())

    // — Output: no exclusive-mode driver on iOS; the row prints "System
    //   default" and the bit-perfect footer stays away (ready = false). —
    override val audioRoute: StateFlow<OutputRouteView> =
        MutableStateFlow(OutputRouteView(sink = "AVAudioEngine"))
    override val bitPerfectStatus: StateFlow<BitPerfectStatus> = MutableStateFlow(BitPerfectStatus())
    override val bitPerfectReady: StateFlow<Boolean> = MutableStateFlow(false)
    override val dacVolume: StateFlow<DacVolumeView?> = MutableStateFlow(null)

    override fun setBitPerfectHardwareVolume(db: Double) {
        // Unreachable: a null DAC volume hides the slider this would move.
    }

    override val dolbyAtmosSupported: Boolean = false

    // — Wear: Apple Watch is out of scope by decision; the row says so. —
    override val wearWatch: StateFlow<WearWatchView> =
        MutableStateFlow(WearWatchView(WearWatchState.NOT_INSTALLED))

    override fun watchInstallerAvailable(): Boolean = false

    override fun refreshWatches() {
        // No Wear OS on iOS (Apple Watch excluded by decision).
    }

    // — Karaoke's stem engine is Android's; the row's subtitle says
    //   "not supported" while [karaokeUnsupported] holds. —
    override val karaokeUnsupported: StateFlow<Boolean> = MutableStateFlow(true)

    override fun setKaraokeAlertAsking(asking: Boolean) {
        // The alert it would raise is Android's; the unsupported subtitle
        // already tells the whole truth on this platform.
    }

    // — Google Drive backup: the account/auth wave —
    override val driveBackup: StateFlow<DriveBackupView> = MutableStateFlow(DriveBackupView())

    // — Automix model files: fetched here exactly as Android fetches them. —
    // A getter: [automixStates] is declared below, and object properties
    // initialize top-down.
    override val automixState: StateFlow<AutomixModelState> get() = automixStates
    override val automixTotalBytes: Long get() = automixModels.sumOf { it.bytes }
    override val automixPresentBytes: Long get() = automixModels.filter(::isPresent).sumOf { it.bytes }
    override val automixMissingBytes: Long get() = automixModels.filterNot(::isPresent).sumOf { it.bytes }

    override fun deleteAutomixModels() {
        val manager = NSFileManager.defaultManager
        automixModels.forEach { manager.removeItemAtPath(pathFor(it), null) }
        automixStates.value = AutomixModelState.Missing
    }

    override fun downloadAutomixModels() {
        if (automixModels.all(::isPresent)) {
            automixStates.value = AutomixModelState.Ready
            return
        }
        if (automixStates.value is AutomixModelState.Downloading) return
        automixStates.value = AutomixModelState.Downloading(0f)
        scope.launch { fetchMissing() }
    }

    // — Local music folder: the picker hands back a file URL; the label is
    //   the folder's name, the same thing Android shows. —
    override fun localMusicFolderLabel(uri: String): String? =
        NSURL(string = uri)?.lastPathComponent ?: uri.substringAfterLast('/').ifEmpty { null }

    // — Song cache: the iOS player streams through the system and keeps no
    //   on-disk audio cache, so there is nothing to drop and the row's
    //   confirmation is honest. —
    override fun clearSongCache(onDone: () -> Unit) {
        onDone()
    }

    override fun clearImageCache() {
        // Coil 3.1's get() takes the platform context explicitly; on iOS it
        // is the singleton INSTANCE. Mirrors AndroidSettingsHost exactly.
        val loader = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }

    // — Backup: the same schema Android writes, round-tripped here. —
    override fun backupSuggestedName(): String {
        val formatter = NSDateFormatter()
        formatter.dateFormat = "yyyy-MM-dd"
        return "bitchord-backup-${formatter.stringFromDate(NSDate())}.json"
    }

    override suspend fun exportBackup(uriString: String): Result<Int> = runCatching {
        val path = NSURL(string = uriString)?.path ?: error("Couldn't open that file for writing")
        val buckets = ListeningStats.exportAll()
        val file = IosBackupFile(
            versionName = packageVersionName(),
            exportedAt = isoNow(),
            settings = AppSettings.exportPrefs().mapNotNull { (key, value) ->
                IosPrefValue.of(value)?.let { key to it }
            }.toMap(),
            listening = buckets,
        )
        val text = json.encodeToString(IosBackupFile.serializer(), file)
        val data = (text as NSString).dataUsingEncoding(NSUTF8StringEncoding)
            ?: error("Couldn't encode the backup")
        val written = data.writeToFile(path, true)
        if (!written) error("Couldn't write the backup file")
        presentShareSheet(path)
        buckets.size
    }

    override suspend fun importBackup(uriString: String): Result<BackupImportSummary> = runCatching {
        val path = NSURL(string = uriString)?.path ?: error("Couldn't open that file")
        val data = NSFileManager.defaultManager.contentsAtPath(path) ?: error("Couldn't open that file")
        val text = NSString.create(data = data, encoding = NSUTF8StringEncoding) as String?
            ?: error("Couldn't read that file")
        val file = runCatching { json.decodeFromString(IosBackupFile.serializer(), text) }
            .getOrElse { error("That doesn't look like a BitChord backup") }
        require(file.app == "bitchord") { "That backup is from another app" }
        require(file.version <= 1) { "That backup was written by a newer version of BitChord" }
        ListeningStats.importAll(file.listening)
        AppSettings.importPrefs(file.settings.mapValues { it.value.decoded() })
        BackupImportSummary(months = file.listening.size, from = file.versionName)
    }

    // — Launcher icons: iOS ships one icon (the asset catalog has no
    //   alternates), so the row shows that one and applying it is the
    //   no-op it is on Android when the choice is already current. —
    override val appIconOptions: List<AppIconOption> =
        listOf(AppIconOption("Default", Res.string.app_icon_default))

    override val currentAppIconId: String = "Default"

    override fun applyAppIcon(id: String) {
        // Only "Default" exists; there is no other alias to enable.
    }

    @Composable
    override fun AppIconPreview(option: AppIconOption, modifier: Modifier) {
        // The one iOS icon, drawn the way the asset catalog draws it: the
        // white glyph on the brand gradient. (The CMP 1.10 resource
        // generator does not emit an accessor for the bitmap added for
        // this preview, so the vector the common UI already ships stands
        // in — crisper at preview size than the raster was.)
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFFB5C74), Color(0xFFFA233B)))),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(Res.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(0.72f),
            )
        }
    }

    /**
     * The Sources page on iOS. The addon registry is Android's app-side
     * subsystem and has not been ported; until it is, this page names the
     * sources that exist here — YouTube Music's own catalogue, always on —
     * and which do not, rather than drawing switches that write nowhere.
     */
    @Composable
    override fun SourcesPage(contentPadding: PaddingValues) {
        LazyColumn(
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                ListItem(
                    headlineContent = { Text("YouTube Music") },
                    supportingContent = { Text(stringResource(Res.string.ios_source_builtin_active)) },
                    leadingContent = { Icon(Icons.Filled.MusicNote, contentDescription = null) },
                    trailingContent = {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Add-ons") },
                    supportingContent = { Text(stringResource(Res.string.ios_feature_unavailable)) },
                    leadingContent = { Icon(Icons.Filled.Extension, contentDescription = null) },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("WebDAV") },
                    supportingContent = { Text(stringResource(Res.string.ios_feature_unavailable)) },
                    leadingContent = { Icon(Icons.Filled.Cloud, contentDescription = null) },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("SMB") },
                    supportingContent = { Text(stringResource(Res.string.ios_feature_unavailable)) },
                    leadingContent = { Icon(Icons.Filled.Storage, contentDescription = null) },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Local files") },
                    supportingContent = { Text(stringResource(Res.string.ios_feature_unavailable)) },
                    leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                )
            }
        }
    }

    // ---------------------------------------------------------------------
    // Automix model files — the same three release assets Android fetches.
    // ---------------------------------------------------------------------

    private data class ModelAsset(val fileName: String, val bytes: Long, val sha256: String)

    /** Mirrors AutomixModels in the app module; source of truth for values. */
    private val automixModels = listOf(
        ModelAsset("beat_this_final0_q8.onnx", 23_138_816, "7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd"),
        ModelAsset("vocals_umxhq_int8.onnx", 9_054_206, "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb"),
    )

    private const val RELEASE_URL =
        "https://github.com/kushagrasinghx/BitChord/releases/latest/download/model_"

    private val automixStates = MutableStateFlow<AutomixModelState>(initialAutomixState())

    /** Missing until something asks: the same "has not asked yet" reading. */
    private fun initialAutomixState(): AutomixModelState =
        if (automixModels.all(::isPresent)) AutomixModelState.Ready else AutomixModelState.Missing

    private fun modelsDir(): String = NSHomeDirectory() + "/files"

    private fun pathFor(model: ModelAsset): String = modelsDir() + "/" + model.fileName

    private fun isPresent(model: ModelAsset): Boolean =
        NSFileManager.defaultManager.fileExistsAtPath(pathFor(model))

    private suspend fun fetchMissing() {
        val missing = automixModels.filterNot(::isPresent)
        if (missing.isEmpty()) {
            automixStates.value = AutomixModelState.Ready
            return
        }
        var done = 0L
        val total = automixModels.sumOf { it.bytes }
        for (model in missing) {
            try {
                fetchOne(model)
            } catch (e: Throwable) {
                TrackLog.w("BitChord", "Automix model download failed (${model.fileName}): ${e.message}")
                automixStates.value = AutomixModelState.Failed(e.message ?: e.toString())
                return
            }
            done += model.bytes
            automixStates.value = AutomixModelState.Downloading(done.toFloat() / total.toFloat())
        }
        automixStates.value =
            if (automixModels.all(::isPresent)) AutomixModelState.Ready
            else AutomixModelState.Failed("download incomplete")
    }

    // The release host answers with a redirect to its CDN; the Darwin
    // transport follows it the way the feeds' artwork does. (The NSURLSession
    // ask this replaced never landed bytes on device.)
    private val modelClient = HttpClient(Darwin) {
        // Named outright rather than trusted to defaults: the release URL
        // 302s to a signed CDN link, and a client that stops there hands
        // back the redirect instead of the file.
        followRedirects = true
        expectSuccess = false
        install(HttpTimeout) {
            requestTimeoutMillis = 300_000
            connectTimeoutMillis = 30_000
        }
    }

    private suspend fun fetchOne(model: ModelAsset) {
        val response = modelClient.get(RELEASE_URL + model.fileName)
        if (response.status.value !in 200..299) {
            error("HTTP ${response.status.value} for ${model.fileName}")
        }
        val bytes = response.bodyAsBytes()
        if (bytes.size.toLong() != model.bytes) {
            error("size mismatch: ${bytes.size} != ${model.bytes}")
        }
        val digest = sha256(bytes).joinToString("") { b ->
            (b.toInt() and 0xff).toString(16).padStart(2, '0')
        }
        if (digest != model.sha256) error("sha256 mismatch: $digest")
        val dir = modelsDir()
        val manager = NSFileManager.defaultManager
        val created = manager.createDirectoryAtPath(dir, true, null, null)
        val dirThere = manager.fileExistsAtPath(dir)
        TrackLog.d("BitChord", "Automix model dir $dir created=$created exists=$dirThere")
        if (!dirThere) error("couldn't create model directory at $dir")
        // Not apply{}: inside it, `bytes` would resolve to
        // NSData.bytes (the receiver's member), shadowing the downloaded bytes.
        val nsData = NSMutableData()
        bytes.usePinned { pinned ->
            nsData.appendBytes(pinned.addressOf(0), bytes.size.toULong())
        }
        val path = pathFor(model)
        var ok = nsData.writeToFile(path, true)
        if (!ok) ok = nsData.writeToFile(path, false)
        if (!ok) error("couldn't write model to $path (dir exists=${manager.fileExistsAtPath(dir)})")
        TrackLog.d("BitChord", "Automix model stored: ${model.fileName} (${bytes.size} bytes)")
    }

    // ---------------------------------------------------------------------
    // Backup schema — byte-for-byte the app module's Backup.kt (schema 1).
    // ---------------------------------------------------------------------

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    private data class IosBackupFile(
        val app: String = "bitchord",
        val version: Int = 1,
        val versionName: String = "",
        val exportedAt: String = "",
        val settings: Map<String, IosPrefValue> = emptyMap(),
        val listening: List<StoredBucket> = emptyList(),
    )

    @Serializable
    private data class IosPrefValue(
        val type: String,
        val value: String? = null,
        val values: List<String> = emptyList(),
    ) {
        fun decoded(): Any? = when (type) {
            "bool" -> value?.toBooleanStrictOrNull()
            "int" -> value?.toIntOrNull()
            "long" -> value?.toLongOrNull()
            "float" -> value?.toFloatOrNull()
            "string" -> value
            "stringSet" -> values.toSet()
            else -> null
        }

        companion object {
            fun of(value: Any?): IosPrefValue? = when (value) {
                is Boolean -> IosPrefValue("bool", value.toString())
                is Int -> IosPrefValue("int", value.toString())
                is Long -> IosPrefValue("long", value.toString())
                is Float -> IosPrefValue("float", value.toString())
                is String -> IosPrefValue("string", value)
                is Set<*> -> IosPrefValue("stringSet", values = value.filterIsInstance<String>())
                else -> null
            }
        }
    }

    private fun isoNow(): String {
        val formatter = NSDateFormatter()
        formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ssZZZZZ"
        formatter.locale = platform.Foundation.NSLocale(localeIdentifier = "en_US_POSIX")
        return formatter.stringFromDate(NSDate())
    }

    /** iOS has no "save as" for a file that does not exist yet: the backup
     *  lands in this app's Documents and the share sheet is the destination
     *  picker (Files, Drive, AirDrop — the same places Android's document
     *  picker reaches). Anchored to the presenting controller's centre so
     *  the popover has a source on iPad. */
    private fun presentShareSheet(path: String) {
        val controller = topViewController() ?: return
        val sheet = UIActivityViewController(
            activityItems = listOf(NSURL.fileURLWithPath(path)),
            applicationActivities = null,
        )
        sheet.popoverPresentationController?.let { popover ->
            popover.sourceView = controller.view
        }
        controller.presentViewController(sheet, animated = true, completion = null)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray =
    ByteArray(length.toInt()).also { target ->
        target.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    }

