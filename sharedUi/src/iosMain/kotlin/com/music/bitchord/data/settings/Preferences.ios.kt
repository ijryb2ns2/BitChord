package com.music.bitchord.data.settings

import platform.Foundation.NSNumber
import platform.Foundation.NSUserDefaults

/**
 * [Preferences] over NSUserDefaults, suite-named to match the Android file
 * (`bitchord_settings`). The types line up one for one: string, int/long
 * (NSNumber), float, bool, and string arrays for the sets — the same values
 * AppSettings already writes, read back through the same keys.
 */
internal class UserDefaultsPreferences(
    private val defaults: NSUserDefaults,
    private val suiteName: String,
) : Preferences {

    override fun getString(key: String, defValue: String?): String? =
        defaults.stringForKey(key) ?: defValue

    override fun getInt(key: String, defValue: Int): Int =
        (defaults.objectForKey(key) as? NSNumber)?.intValue ?: defValue

    override fun getLong(key: String, defValue: Long): Long =
        (defaults.objectForKey(key) as? NSNumber)?.longLongValue ?: defValue

    override fun getFloat(key: String, defValue: Float): Float =
        (defaults.objectForKey(key) as? NSNumber)?.floatValue ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        (defaults.objectForKey(key) as? NSNumber)?.boolValue ?: defValue

    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? {
        val array = defaults.arrayForKey(key) ?: return defValues
        val set = (array as List<*>)
            .mapNotNull { it as? String }
            .toSet()
        return set.ifEmpty { defValues }
    }

    override fun contains(key: String): Boolean = defaults.objectForKey(key) != null

    @Suppress("UNCHECKED_CAST")
    override val all: Map<String, Any?>
        get() = defaults.persistentDomainForName(suiteName) as? Map<String, Any?> ?: emptyMap()

    override fun edit(): Editor = UserDefaultsEditor(defaults, suiteName)

    private class UserDefaultsEditor(
        private val defaults: NSUserDefaults,
        private val suiteName: String,
    ) : Editor {
        private val staged = linkedMapOf<String, Any?>()
        private var clears = false

        override fun putString(key: String, value: String?): Editor {
            staged[key] = value
            return this
        }

        override fun putInt(key: String, value: Int): Editor {
            staged[key] = NSNumber(int = value)
            return this
        }

        override fun putLong(key: String, value: Long): Editor {
            staged[key] = NSNumber(longLong = value)
            return this
        }

        override fun putFloat(key: String, value: Float): Editor {
            staged[key] = NSNumber(float = value)
            return this
        }

        override fun putBoolean(key: String, value: Boolean): Editor {
            staged[key] = NSNumber(bool = value)
            return this
        }

        override fun putStringSet(key: String, value: Set<String>?): Editor {
            staged[key] = value?.toList() ?: emptyList<String>()
            return this
        }

        override fun remove(key: String): Editor {
            staged[key] = null
            return this
        }

        override fun clear(): Editor {
            clears = true
            return this
        }

        override fun apply() = flush()

        override fun commit(): Boolean {
            flush()
            return true
        }

        private fun flush() {
            if (clears) {
                // NSUserDefaults has no per-suite clear(); dropping the whole
                // persistent domain for this suite is the equivalent of
                // SharedPreferences.Editor.clear() on this file only.
                defaults.removePersistentDomainForName(suiteName)
                clears = false
            }
            staged.forEach { (key, value) ->
                if (value == null) {
                    defaults.removeObjectForKey(key)
                } else {
                    defaults.setObject(value, forKey = key)
                }
            }
            staged.clear()
        }
    }
}

actual fun openPreferences(name: String): Preferences =
    UserDefaultsPreferences(
        defaults = NSUserDefaults(suiteName = name) ?: NSUserDefaults.standardUserDefaults,
        suiteName = name,
    )
