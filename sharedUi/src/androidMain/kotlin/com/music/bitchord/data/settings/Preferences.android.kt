package com.music.bitchord.data.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences

/**
 * [Preferences] over SharedPreferences — the same object the AppSettings
 * migration left behind on Android, so behaviour on that side is unchanged.
 *
 * The context arrives once through [PreferencesPlatform.install], called by
 * the application before any settings are read; [openPreferences] then opens
 * files by name, exactly as `context.getSharedPreferences` did. The holder is
 * named apart from the [Preferences] interface it serves so the two never
 * collide in the android source set.
 */
object PreferencesPlatform {
    @Volatile
    internal var appContext: Context? = null

    fun install(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }
}

@SuppressLint("ApplySharedPref")
internal class SharedPreferencesPreferences(
    private val delegate: SharedPreferences,
) : Preferences {
    override fun getString(key: String, defValue: String?): String? =
        delegate.getString(key, defValue)

    override fun getInt(key: String, defValue: Int): Int =
        delegate.getInt(key, defValue)

    override fun getLong(key: String, defValue: Long): Long =
        delegate.getLong(key, defValue)

    override fun getFloat(key: String, defValue: Float): Float =
        delegate.getFloat(key, defValue)

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        delegate.getBoolean(key, defValue)

    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        delegate.getStringSet(key, defValues)

    override fun contains(key: String): Boolean = delegate.contains(key)

    override val all: Map<String, Any?>
        get() = delegate.all

    override fun edit(): Editor = SharedPreferencesEditor(delegate.edit())

    private class SharedPreferencesEditor(
        private val delegate: SharedPreferences.Editor,
    ) : Editor {
        override fun putString(key: String, value: String?): Editor {
            delegate.putString(key, value)
            return this
        }

        override fun putInt(key: String, value: Int): Editor {
            delegate.putInt(key, value)
            return this
        }

        override fun putLong(key: String, value: Long): Editor {
            delegate.putLong(key, value)
            return this
        }

        override fun putFloat(key: String, value: Float): Editor {
            delegate.putFloat(key, value)
            return this
        }

        override fun putBoolean(key: String, value: Boolean): Editor {
            delegate.putBoolean(key, value)
            return this
        }

        override fun putStringSet(key: String, value: Set<String>?): Editor {
            delegate.putStringSet(key, value)
            return this
        }

        override fun remove(key: String): Editor {
            delegate.remove(key)
            return this
        }

        override fun clear(): Editor {
            delegate.clear()
            return this
        }

        override fun apply() = delegate.apply()

        override fun commit(): Boolean = delegate.commit()
    }
}

actual fun openPreferences(name: String): Preferences {
    val context = checkNotNull(PreferencesPlatform.appContext) {
        "PreferencesPlatform.install(context) must be called before openPreferences"
    }
    return SharedPreferencesPreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
}
