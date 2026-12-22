package com.music.bitchord.data.stats

import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.PlatformLock
import com.music.bitchord.data.PlatformStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The listening of this account's *other* devices, as last downloaded.
 *
 * Kept apart from [ListeningStats]' own folder on purpose, and never written
 * into it: a phone's own months are the only thing it uploads, so anything
 * folded in from another phone would go back up as this one's and be counted
 * twice by everybody. Here each device has a folder of its own, its months are
 * *replaced* whenever a newer copy comes down, and the Replay adds them in only
 * when it is read. Downloading the same month twice therefore changes nothing,
 * and the order devices sync in doesn't matter.
 *
 * ```
 * files/listening-peers/<deviceId>/index.json   — name, and each month's Drive checksum
 * files/listening-peers/<deviceId>/2026-11.json — that device's month, as it uploaded it
 * ```
 */
object PeerListening {

    /** What is held for one other device. */
    @Serializable
    data class Peer(
        val deviceId: String,
        val name: String = "",
        /** When that device last synced, from its manifest. */
        val updatedAt: Long = 0L,
        /** Month → Drive's md5 of the copy held here, to skip unchanged ones. */
        val months: Map<String, String> = emptyMap(),
    )

    private const val DIRECTORY = "listening-peers"
    private const val INDEX = "index.json"
    private const val TAG = "BitChordPeers"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var root = ""
    private val lock = PlatformLock()

    /** [rootPath] is the app's files directory; [DIRECTORY] is cut from it. */
    fun init(rootPath: String) {
        root = PlatformStorage.join(rootPath, DIRECTORY)
    }

    private val ready: Boolean get() = root.isNotEmpty()

    /** Every other device with anything held, as last synced. */
    fun peers(): List<Peer> = lock.withLock {
        if (!ready) emptyList()
        else PlatformStorage.listDirectories(root).mapNotNull { readIndex(it) }
    }

    /** Every month any other device has listening in. */
    fun months(): Set<YearMonth> = peers()
        .flatMap { it.months.keys }
        .mapNotNull { runCatching { YearMonth.parse(it) }.getOrNull() }
        .toSet()

    /** Each other device's copy of [month], for adding into a Replay. */
    fun buckets(month: String): List<StoredBucket> = lock.withLock {
        if (!ready) emptyList()
        else PlatformStorage.listDirectories(root).mapNotNull { dir ->
            val file = PlatformStorage.join(dir, "$month.json")
            if (!PlatformStorage.exists(file)) null
            else runCatching { BucketMath.decode(PlatformStorage.readBytes(file) ?: ByteArray(0)) }
                .onFailure { DebugLog.w(TAG, "Discarding unreadable ${PlatformStorage.nameOf(dir)}/$month", it) }
                .getOrNull()
        }
    }

    /**
     * Replaces [deviceId]'s copy of [month] with [bytes] (a month as
     * [BucketMath.canonicalBytes] wrote it) and records [md5] against it.
     * Written aside and renamed, so a kill mid-write leaves the old copy.
     */
    fun putMonth(deviceId: String, name: String, updatedAt: Long, month: String, bytes: ByteArray, md5: String) {
        lock.withLock {
            val dir = dir(deviceId)
            val file = PlatformStorage.join(dir, "$month.json")
            val temporary = PlatformStorage.join(dir, "$month.json.tmp")
            PlatformStorage.writeBytes(temporary, bytes)
            if (!PlatformStorage.rename(temporary, file)) {
                PlatformStorage.delete(file)
                PlatformStorage.rename(temporary, file)
            }
            val index = readIndex(dir) ?: Peer(deviceId)
            writeIndex(dir, index.copy(name = name, updatedAt = updatedAt, months = index.months + (month to md5)))
        }
    }

    /** Records [deviceId]'s name and sync time without touching its months. */
    fun touch(deviceId: String, name: String, updatedAt: Long) {
        lock.withLock {
            val dir = dir(deviceId)
            val index = readIndex(dir) ?: Peer(deviceId)
            writeIndex(dir, index.copy(name = name, updatedAt = updatedAt))
        }
    }

    /** Drops [month] of [deviceId]: it no longer has it either. */
    fun removeMonth(deviceId: String, month: String) {
        lock.withLock {
            if (ready) {
                val dir = PlatformStorage.join(root, deviceId)
                PlatformStorage.delete(PlatformStorage.join(dir, "$month.json"))
                readIndex(dir)?.let { writeIndex(dir, it.copy(months = it.months - month)) }
            }
        }
    }

    /** Forgets [deviceId] entirely — removed from Drive, or now this phone. */
    fun removeDevice(deviceId: String) {
        lock.withLock {
            if (ready) PlatformStorage.deleteRecursively(PlatformStorage.join(root, deviceId))
        }
    }

    /** Forgets every other device, as disconnecting from Drive does. */
    fun clear() {
        lock.withLock {
            if (ready) PlatformStorage.deleteRecursively(root)
        }
    }

    private fun dir(deviceId: String): String {
        require(deviceId.isNotBlank() && deviceId.none { it == '/' || it == '\\' || it == '.' }) {
            "Not a device id: $deviceId"
        }
        val path = PlatformStorage.join(root, deviceId)
        PlatformStorage.mkdirs(path)
        return path
    }

    private fun readIndex(dir: String): Peer? {
        val file = PlatformStorage.join(dir, INDEX)
        val text = PlatformStorage.readText(file) ?: return null
        return runCatching { json.decodeFromString(Peer.serializer(), text) }.getOrNull()
    }

    private fun writeIndex(dir: String, peer: Peer) {
        PlatformStorage.writeText(PlatformStorage.join(dir, INDEX), json.encodeToString(Peer.serializer(), peer))
    }
}
