package com.music.bitchord.data.settings

/**
 * The settings file, shaped exactly like the SharedPreferences it replaces.
 *
 * [AppSettings] keeps its whole `prefs.getString(...)`/`edit().putX(...).apply()`
 * surface, so this mirror lets that code move into commonMain unchanged apart
 * from the type name: the same key order, the same `defValue` defaults, the
 * same fluent `Editor`, the same `apply()`-is-async contract. Android wraps
 * SharedPreferences itself; iOS backs it with NSUserDefaults, which shares the
 * file-and-key model (string, int/integer, long, float, double, boolean,
 * string-array) one for one.
 */
interface Preferences {
    fun getString(key: String, defValue: String?): String?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun getStringSet(key: String, defValues: Set<String>?): Set<String>?
    fun contains(key: String): Boolean
    fun edit(): Editor

    /** Every key in the file with its stored value — export and import read
     *  the file wholesale rather than key by key, the way
     *  `SharedPreferences.getAll()` did. */
    val all: Map<String, Any?>
}

interface Editor {
    fun putString(key: String, value: String?): Editor
    fun putInt(key: String, value: Int): Editor
    fun putLong(key: String, value: Long): Editor
    fun putFloat(key: String, value: Float): Editor
    fun putBoolean(key: String, value: Boolean): Editor
    fun putStringSet(key: String, value: Set<String>?): Editor
    fun remove(key: String): Editor
    fun clear(): Editor
    fun apply()
    fun commit(): Boolean
}

/**
 * Opens (creating if needed) the named settings file.
 *
 * Android needs an installed [android.content.Context] — the application
 * calls `Preferences.install(context)` once at startup before any settings
 * are touched. iOS needs nothing: NSUserDefaults opens by suite name.
 */
expect fun openPreferences(name: String): Preferences
