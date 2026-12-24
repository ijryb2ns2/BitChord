package com.music.bitchord.ui.screens

import androidx.compose.runtime.Composable
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.listening_month_count
import com.music.bitchord.sharedui.resources.no_listening_history
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.getPluralString

/** The installed [SettingsHost], reached by the screen's service reads. */
object SettingsPlatform {
    val host: SettingsHost
        get() = checkNotNull(SettingsHost.installed) {
            "SettingsHost.install must run before the settings screen opens"
        }
}

/**
 * The platform surface the settings screen needs beyond AppSettings: toasts,
 * system-settings deep links, the document pickers, locale, and version.
 *
 * Android implements each one against the API the original row called
 * (Toast, ActivityResultContracts, AppCompatDelegate, PackageManager); iOS
 * implements the same contract with the UIKit equivalent, and where a concept
 * has no iOS counterpart the honest answer is the behaviour iOS users would
 * expect from the row (the system-equalizer panel, for example, reports that
 * it is unavailable and the screen shows its existing "not available" copy).
 */
expect fun settingsToast(message: String)

/** The app's page in system settings; falls back to the settings root. */
expect fun openApplicationDetailsOrSettings()

/** The system audio-effect panel for [audioSessionId]; false when there is none. */
expect fun openSystemAudioEffectPanel(audioSessionId: Int): Boolean

/** `Build.VERSION.SDK_INT` on Android; the comparison floor on iOS. */
expect val settingsSdkInt: Int

/** The active app language in BCP-47, or null when following the system. */
expect fun currentAppLanguageTag(): String?

/** Apply [tag] as the app language; null returns to following the system. */
expect fun setAppLanguageTag(tag: String?)

/** `"%.1f GB"` formatted with the root locale, as the cache rows show it. */
expect fun formatStorageGb(gb: Double): String

/** Locale-aware lowercase for the bandwidth caption. */
expect fun lowercaseForLabel(text: String): String

/** versionName on Android, CFBundleShortVersionString on iOS. */
expect fun packageVersionName(): String

/** Whether [encoding] is PCM float, asked against the platform's constant. */
expect fun isPcmFloatEncoding(encoding: Int?): Boolean

/**
 * Folder picker for the local-music root. The platform takes its own persistable
 * read grant where the API has one, so the caller only stores the returned URI.
 */
@Composable
expect fun rememberLocalMusicFolderPicker(onPicked: (String?) -> Unit): () -> Unit

/** "Create document" picker for a backup export, launched with [suggestedName]. */
@Composable
expect fun rememberBackupCreatePicker(onPicked: (String?) -> Unit): (String) -> Unit

/** "Open document" picker for a backup import, launched with mime types. */
@Composable
expect fun rememberBackupOpenPicker(onPicked: (String?) -> Unit): (List<String>) -> Unit

/**
 * Opens the battery/performance exemption screen and invokes [onReturned] when
 * the user comes back — the original StartActivityForResult round trip that
 * arms the confirmation the row shows on return.
 */
@Composable
expect fun rememberSettingsReturnLauncher(onReturned: () -> Unit): () -> Unit

/** The performance rows' refresh-rate answers for the current display. */
data class PerformanceRefreshRates(val supported: List<Int>, val selected: Int)

@Composable
expect fun rememberPerformanceRefreshRates(performanceRefreshRate: Int): PerformanceRefreshRates

/**
 * How many months of listening the backup rows credit: none at all, or the
 * shared plural — the original Context extension, without the Context.
 */
suspend fun countOfMonths(months: Int): String =
    if (months == 0) {
        getString(Res.string.no_listening_history)
    } else {
        getPluralString(Res.plurals.listening_month_count, months, months)
    }
