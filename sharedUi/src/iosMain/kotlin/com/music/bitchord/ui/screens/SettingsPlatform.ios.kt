package com.music.bitchord.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import platform.Foundation.NSBundle
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSLog
import platform.Foundation.NSString
import platform.Foundation.NSStringEncodingUTF8
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.appendString
import platform.Foundation.fileURLWithPath
import platform.Foundation.stringByAppendingPathComponent
import platform.Foundation.stringWithFormat
import platform.Foundation.writeToFile
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIScreen
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UniformTypeIdentifiers.UTType
import platform.darwin.NSObject

private fun rootViewController(): UIViewController? {
    val application = UIApplication.sharedApplication
    val scene = application.connectedScenes.allObjects
        .filterIsInstance<UIWindowScene>()
        .firstOrNull { it.activationState == platform.UIKit.UIWindowSceneActivationStateForegroundActive }
        ?: application.connectedScenes.allObjects.filterIsInstance<UIWindowScene>().firstOrNull()
    val window = scene?.windows?.firstOrNull { it.isKeyWindow }
        ?: application.windows.firstOrNull { it.isKeyWindow }
    return window?.rootViewController
}

private fun topViewController(): UIViewController? {
    var top = rootViewController()
    while (true) {
        val presented = top?.presentedViewController ?: break
        top = presented
    }
    return top
}

actual fun settingsToast(message: String) {
    // No toast host before the shell wires one in; the message still reaches
    // the system log, and rows that only confirm an action keep their inline
    // status text (the backup rows never relied on the toast alone).
    NSLog("settings: %@", message)
    val controller = topViewController() ?: return
    val alert = platform.UIKit.UIAlertController(
        title = null,
        message = message,
        preferredStyle = platform.UIKit.UIAlertControllerStyleAlert,
    )
    alert.addAction(
        platform.UIKit.UIAlertAction.actionWithTitle(
            title = "OK",
            style = platform.UIKit.UIAlertActionStyleDefault,
            handler = null,
        ),
    )
    controller.presentViewController(alert, animated = true, completion = null)
}

actual fun openApplicationDetailsOrSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    UIApplication.sharedApplication.openURL(url)
}

actual fun openSystemAudioEffectPanel(audioSessionId: Int): Boolean {
    // iOS has no system audio-effect panel to hand off to; the row's existing
    // "not available" copy is the honest answer.
    return false
}

actual val settingsSdkInt: Int
    get() = 0

actual fun currentAppLanguageTag(): String {
    val first = NSUserDefaults.standardUserDefaults.stringArrayForKey("AppleLanguages")
        ?.firstOrNull() as? String
    if (first != null) return first
    @OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
    return platform.Foundation.NSLocale.currentLocale
        .objectForKey(platform.Foundation.NSLocaleLanguageCode) as? String ?: "en"
}

actual fun setAppLanguageTag(tag: String?) {
    val defaults = NSUserDefaults.standardUserDefaults
    if (tag == null) {
        defaults.removeObjectForKey("AppleLanguages")
    } else {
        defaults.setObject(listOf(tag), forKey = "AppleLanguages")
    }
    defaults.synchronize()
}

actual fun formatStorageGb(gb: Float): String =
    NSString(format = "%.1f GB", gb).toString()

actual fun lowercaseForLabel(text: String): String =
    (text as NSString).lowercaseStringWithLocale(platform.Foundation.NSLocale.currentLocale)

actual fun packageVersionName(): String =
    NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "1.0"

actual fun isPcmFloatEncoding(encoding: Int?): Boolean = false

private class DocumentPickerHolder(
    var onPicked: (String?) -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>,
    ) {
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
        onPicked(url?.absoluteString)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onPicked(null)
    }
}

@Composable
actual fun rememberLocalMusicFolderPicker(onPicked: (String?) -> Unit): () -> Unit {
    val holder = remember { DocumentPickerHolder(onPicked) }
    holder.onPicked = onPicked
    return {
        val types = listOf(UTType.folder)
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = types,
            asCopy = false,
        )
        picker.delegate = holder
        topViewController()?.presentViewController(picker, animated = true, completion = null)
    }
}

@Composable
actual fun rememberBackupCreatePicker(onPicked: (String?) -> Unit): (String) -> Unit {
    val holder = remember { DocumentPickerHolder(onPicked) }
    holder.onPicked = onPicked
    return { suggestedName ->
        val dir = NSFileManager.defaultManager.URLsForDirectory(
            NSDocumentDirectory,
            inDomains = platform.Foundation.NSUserDomainMask,
        ).firstOrNull() as? NSURL
        val target = dir?.URLByAppendingPathComponent(suggestedName)
            ?: NSURL.fileURLWithPath(NSHomeDirectory() + "/" + suggestedName)
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(target), asCopy = true)
        picker.delegate = holder
        topViewController()?.presentViewController(picker, animated = true, completion = null)
    }
}

@Composable
actual fun rememberBackupOpenPicker(onPicked: (String?) -> Unit): (List<String>) -> Unit {
    val holder = remember { DocumentPickerHolder(onPicked) }
    holder.onPicked = onPicked
    return { mimes ->
        val types = mimes.mapNotNull { mime ->
            when {
                mime.startsWith("application/json") -> UTType.json
                mime == "*/*" -> UTType.item
                else -> null
            }
        }.distinct().ifEmpty { listOf(UTType.item) }
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = types,
            asCopy = false,
        )
        picker.delegate = holder
        topViewController()?.presentViewController(picker, animated = true, completion = null)
    }
}

@Composable
actual fun rememberSettingsReturnLauncher(onReturned: () -> Unit): () -> Unit {
    // iOS has no result callback from the Settings app; the confirmation the
    // row arms appears as soon as the jump is made, which is the same moment
    // the user sees the screen they were sent to.
    return {
        openApplicationDetailsOrSettings()
        onReturned()
    }
}

@Composable
actual fun rememberPerformanceRefreshRates(performanceRefreshRate: Int): PerformanceRefreshRates {
    val maximum = UIScreen.mainScreen.maximumFramesPerSecond
    val supported = listOfNotNull(60, maximum).distinct().sorted()
    val selected = if (performanceRefreshRate in supported) performanceRefreshRate else maximum
    return PerformanceRefreshRates(supported = supported, selected = selected)
}
