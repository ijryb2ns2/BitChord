package com.music.bitchord.ui.screens

import android.content.Intent
import android.media.AudioFormat
import android.net.Uri
import android.provider.Settings
import android.view.Display
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.appcompat.app.AppCompatDelegate
import com.music.bitchord.data.settings.PreferencesPlatform
import com.music.bitchord.ui.performance.resolvePerformanceRefreshRate
import com.music.bitchord.ui.performance.supportedPerformanceRefreshRates
import java.util.Locale

private val appContext: android.content.Context
    get() = checkNotNull(PreferencesPlatform.appContext) {
        "PreferencesPlatform.install(context) must run before settings open"
    }

actual fun settingsToast(message: String) {
    Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
}

actual fun openApplicationDetailsOrSettings() {
    val context = appContext
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
}

actual fun openSystemAudioEffectPanel(audioSessionId: Int): Boolean {
    val context = appContext
    val intent = Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
        putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC)
    }
    return runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

actual val settingsSdkInt: Int
    get() = android.os.Build.VERSION.SDK_INT

actual fun currentAppLanguageTag(): String =
    AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
        ?: java.util.Locale.getDefault().toLanguageTag()

actual fun setAppLanguageTag(tag: String?) {
    AppCompatDelegate.setApplicationLocales(
        if (tag == null) {
            androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        } else {
            androidx.core.os.LocaleListCompat.forLanguageTags(tag)
        },
    )
}

actual fun formatStorageGb(gb: Float): String = "%.1f GB".format(Locale.ROOT, gb)

actual fun lowercaseForLabel(text: String): String = text.lowercase(Locale.getDefault())

actual fun packageVersionName(): String = runCatching {
    appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
}.getOrNull() ?: "1.0"

actual fun isPcmFloatEncoding(encoding: Int?): Boolean =
    encoding != null && encoding == AudioFormat.ENCODING_PCM_FLOAT

@Composable
actual fun rememberLocalMusicFolderPicker(onPicked: (String?) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder == null) {
            onPicked(null)
        } else {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    folder,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            onPicked(folder.toString())
        }
    }
    return { launcher.launch(null) }
}

@Composable
actual fun rememberBackupCreatePicker(onPicked: (String?) -> Unit): (String) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { target ->
        onPicked(target?.toString())
    }
    return { suggestedName -> launcher.launch(suggestedName) }
}

@Composable
actual fun rememberBackupOpenPicker(onPicked: (String?) -> Unit): (List<String>) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        onPicked(source?.toString())
    }
    return { mimes -> launcher.launch(mimes.toTypedArray()) }
}

@Composable
actual fun rememberSettingsReturnLauncher(onReturned: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onReturned()
    }
    return {
        val context = appContext
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        runCatching { launcher.launch(intent) }
            .onFailure { launcher.launch(Intent(Settings.ACTION_SETTINGS)) }
    }
}

@Composable
actual fun rememberPerformanceRefreshRates(performanceRefreshRate: Int): PerformanceRefreshRates {
    val display: Display? = LocalView.current.display
    val supported = remember(display) { display.supportedPerformanceRefreshRates() }
    val selected = remember(display, performanceRefreshRate) {
        display.resolvePerformanceRefreshRate(performanceRefreshRate)
    }
    return PerformanceRefreshRates(supported = supported, selected = selected)
}
