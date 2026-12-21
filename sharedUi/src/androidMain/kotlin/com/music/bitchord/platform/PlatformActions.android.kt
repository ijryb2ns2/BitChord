package com.music.bitchord.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import kotlin.concurrent.Volatile

/**
 * Set from `BitChordApplication.onCreate` — the actions need a Context and
 * sharedUi sits below the app module, so the application hands itself down
 * rather than the UI reaching up.
 */
@Volatile
private var androidActionContext: Context? = null

/** Called once from `BitChordApplication.onCreate`. */
fun installPlatformActions(context: Context) {
    androidActionContext = context.applicationContext
}

private val actionContext: Context
    get() = checkNotNull(androidActionContext) { "BitChordApplication has not started" }

actual fun showToast(text: String) {
    Toast.makeText(actionContext, text, Toast.LENGTH_SHORT).show()
}

actual fun openUrl(url: String) {
    actionContext.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

actual fun shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    actionContext.startActivity(
        Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

actual fun takePersistableTreePermission(uri: String) {
    actionContext.contentResolver.takePersistableUriPermission(
        Uri.parse(uri),
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
    )
}
