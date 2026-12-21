package com.music.bitchord.ui.components

/**
 * A [MutableMap] that evicts the way the JVM build's caches did —
 * `LinkedHashMap(initialCapacity, loadFactor, accessOrder = true)` with
 * `removeEldestEntry = size > max`: an access-ordered LRU capped at [max]
 * entries.
 *
 * Kotlin/Native's `LinkedHashMap` is final and has no access-order mode, so
 * the recency list is kept by hand: a hit ([get]) or an overwrite ([put])
 * moves the key to the young end, and the eldest key falls out once [max] is
 * passed — the same moment `removeEldestEntry` would have fired.
 *
 * Not internally synchronized, exactly like the originals, which only ever
 * run on the main thread.
 */
internal class AccessOrderLru<K, V>(private val max: Int) : MutableMap<K, V> {
    private val map = LinkedHashMap<K, V>()

    override val size: Int get() = map.size

    override fun isEmpty(): Boolean = map.isEmpty()

    override fun containsKey(key: K): Boolean = map.containsKey(key)

    override fun containsValue(value: V): Boolean = map.containsValue(value)

    override fun get(key: K): V? {
        // A hit is an access: move the entry to the young end. A miss leaves
        // the order alone, as java.util.LinkedHashMap's access mode does.
        val hit = map.remove(key) ?: return null
        map[key] = hit
        return hit
    }

    override fun put(key: K, value: V): V? {
        val previous = map.remove(key)
        map[key] = value
        while (map.size > max) {
            map.remove(map.keys.first())
        }
        return previous
    }

    override fun putAll(from: Map<out K, V>) {
        for ((key, value) in from) put(key, value)
    }

    override fun remove(key: K): V? = map.remove(key)

    override fun clear() = map.clear()

    override val keys: MutableSet<K> get() = map.keys

    override val values: MutableCollection<V> get() = map.values

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
}
