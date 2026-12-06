package com.deeper.download.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

const val BACKUP_FORMAT = "deeper-browser-backup"
const val BACKUP_FORMAT_ENCRYPTED = "deeper-browser-backup-encrypted"
const val BACKUP_VERSION = 1

/** Everything a backup holds. There is no history, no cookies, no passwords and nothing from private tabs. */
data class BrowserBackupData(
    val createdAt: Long,
    val library: BookmarkLibrary,
    /** Browser preferences as plain key/value text (only keys the app knows are applied on restore). */
    val preferences: Map<String, String>,
    val tabs: List<TabSnapshot>,
    val activeTab: Int,
    val reading: List<ReadingItem>,
)

/** Open tabs that may go into a backup: normal tabs only, with a web address. */
fun backupTabs(snapshots: List<TabSnapshot>): List<TabSnapshot> =
    snapshots.filter { it.url.startsWith("http://", true) || it.url.startsWith("https://", true) }

fun backupToJson(data: BrowserBackupData): String {
    val root = JSONObject().put("format", BACKUP_FORMAT).put("version", BACKUP_VERSION).put("createdAt", data.createdAt)
    val folders = JSONArray()
    data.library.folders.forEach {
        val o = JSONObject().put("id", it.id).put("name", it.name)
        if (it.parentId != null) o.put("parentId", it.parentId)
        folders.put(o)
    }
    val marks = JSONArray()
    data.library.bookmarks.forEach {
        val o = JSONObject().put("url", it.url).put("title", it.title).put("addedAt", it.addedAt).put("order", it.order)
        if (it.folderId != null) o.put("folderId", it.folderId)
        marks.put(o)
    }
    root.put("bookmarkFolders", folders).put("bookmarks", marks)
    val prefs = JSONObject()
    data.preferences.toSortedMap().forEach { (k, v) -> prefs.put(k, v) }
    root.put("preferences", prefs)
    val tabs = JSONArray()
    backupTabs(data.tabs).forEach {
        tabs.put(JSONObject().put("url", it.url).put("title", it.title).put("desktop", it.desktop).put("textZoom", it.textZoom))
    }
    root.put("tabs", tabs).put("activeTab", data.activeTab)
    val reading = JSONArray()
    data.reading.forEach {
        reading.put(JSONObject().put("url", it.url).put("title", it.title).put("addedAt", it.addedAt).put("read", it.read))
    }
    root.put("reading", reading)
    return root.toString()
}

sealed interface BackupParse {
    data class Ok(val data: BrowserBackupData) : BackupParse
    object Encrypted : BackupParse
    data class Bad(val reason: String) : BackupParse
}

fun parseBackup(text: String): BackupParse {
    val root = try { JSONObject(text) } catch (e: Exception) { return BackupParse.Bad("not a backup file") }
    return when (root.optString("format")) {
        BACKUP_FORMAT_ENCRYPTED -> BackupParse.Encrypted
        BACKUP_FORMAT -> {
            if (root.optInt("version", 0) !in 1..BACKUP_VERSION) return BackupParse.Bad("newer backup version")
            try { BackupParse.Ok(readBackup(root)) } catch (e: Exception) { BackupParse.Bad("damaged backup") }
        }
        else -> BackupParse.Bad("not a backup file")
    }
}

private fun readBackup(root: JSONObject): BrowserBackupData {
    val folders = root.optJSONArray("bookmarkFolders").objs {
        BookmarkFolder(it.getString("id"), it.optString("name"), it.optString("parentId").takeIf { p -> p.isNotEmpty() })
    }
    val ids = folders.map { it.id }.toSet()
    val marks = root.optJSONArray("bookmarks").objs {
        FolderBookmark(
            url = it.getString("url"),
            title = it.optString("title"),
            addedAt = it.optLong("addedAt", 0),
            folderId = it.optString("folderId").takeIf { f -> f.isNotEmpty() && f in ids },
            order = it.optInt("order", 0),
        )
    }
    val prefsObj = root.optJSONObject("preferences") ?: JSONObject()
    val prefs = prefsObj.keys().asSequence().associateWith { prefsObj.optString(it) }
    val tabs = backupTabs(
        root.optJSONArray("tabs").objs {
            TabSnapshot(it.getString("url"), it.optString("title"), it.optBoolean("desktop"), clampTextZoom(it.optInt("textZoom", 100)))
        },
    ).take(MAX_TABS)
    val reading = root.optJSONArray("reading").objs {
        ReadingItem(it.getString("url"), it.optString("title"), it.optLong("addedAt", 0), it.optBoolean("read"))
    }.filter { it.url.startsWith("http://", true) || it.url.startsWith("https://", true) }
    return BrowserBackupData(
        createdAt = root.optLong("createdAt", 0),
        library = BookmarkLibrary(folders, marks),
        preferences = prefs,
        tabs = tabs,
        activeTab = root.optInt("activeTab", 0).coerceIn(0, maxOf(0, tabs.size - 1)),
        reading = reading,
    )
}

private fun <T> JSONArray?.objs(read: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { runCatching { read(getJSONObject(it)) }.getOrNull() }
}

/**
 * Adds the bookmarks of [incoming] to [existing] without touching what is there: a folder with the same
 * name under the same parent is reused (so restoring twice does not double the folders), and a bookmark that
 * already exists in its folder is skipped. Returns the merged library and how many bookmarks were added.
 */
fun mergeLibraries(existing: BookmarkLibrary, incoming: BookmarkLibrary): Pair<BookmarkLibrary, Int> {
    var lib = existing
    val idMap = HashMap<String, String?>()
    var counter = 0
    fun freshId(): String {
        var id: String
        do { id = "imp-" + System.currentTimeMillis().toString(36) + "-" + (counter++) } while (lib.folders.any { it.id == id })
        return id
    }
    // Parents before children: keep going until every folder is mapped (cycles are broken by sending the rest to the root).
    val pending = incoming.folders.toMutableList()
    var progress = true
    while (pending.isNotEmpty() && progress) {
        progress = false
        val it = pending.iterator()
        while (it.hasNext()) {
            val f = it.next()
            val parentKnown = f.parentId == null || idMap.containsKey(f.parentId) || incoming.folders.none { x -> x.id == f.parentId }
            if (!parentKnown) continue
            val newParent = f.parentId?.let { p -> idMap[p] }
            val same = lib.folders.firstOrNull { x -> x.name == f.name && x.parentId == newParent }
            val target = same?.id ?: freshId().also { id -> lib = lib.copy(folders = lib.folders + BookmarkFolder(id, f.name, newParent)) }
            idMap[f.id] = target
            it.remove()
            progress = true
        }
    }
    var added = 0
    incoming.bookmarks.sortedBy { it.order }.forEach { b ->
        val folder = b.folderId?.let { idMap[it] }
        val next = lib.addBookmark(b.copy(folderId = folder))
        if (next != null) { lib = next; added++ }
    }
    return lib to added
}

fun mergeReading(existing: List<ReadingItem>, incoming: List<ReadingItem>): List<ReadingItem> {
    var out = existing
    incoming.sortedBy { it.addedAt }.forEach { item ->
        if (out.none { it.url == item.url }) out = (listOf(item) + out).take(MAX_READING_ITEMS)
    }
    return out
}

private fun toHex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

private fun fromHex(s: String): ByteArray {
    require(s.length % 2 == 0)
    return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

// ---- Encryption (optional): AES-256-GCM with a key made from the passphrase ----

private const val PBKDF_ITERATIONS = 120_000

private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int, algorithm: String): SecretKeySpec {
    val spec = PBEKeySpec(passphrase, salt, iterations, 256)
    val bytes = SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
    spec.clearPassword()
    return SecretKeySpec(bytes, "AES")
}

/** PBKDF2 with SHA-256 where the device has it (Android 8+), SHA-1 below that; the file records which. */
private fun pickKdf(): String = try {
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256"); "PBKDF2WithHmacSHA256"
} catch (e: Exception) { "PBKDF2WithHmacSHA1" }

fun encryptBackup(plain: String, passphrase: CharArray): String {
    require(passphrase.isNotEmpty()) { "empty passphrase" }
    val rnd = SecureRandom()
    val salt = ByteArray(16).also(rnd::nextBytes)
    val iv = ByteArray(12).also(rnd::nextBytes)
    val kdf = pickKdf()
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt, PBKDF_ITERATIONS, kdf), GCMParameterSpec(128, iv))
    val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return JSONObject().put("format", BACKUP_FORMAT_ENCRYPTED).put("version", BACKUP_VERSION)
        .put("kdf", kdf).put("iterations", PBKDF_ITERATIONS)
        .put("salt", toHex(salt)).put("iv", toHex(iv)).put("data", toHex(ct))
        .toString()
}

/** The plain backup text, or null when the passphrase is wrong or the file was changed (GCM checks both). */
fun decryptBackup(encrypted: String, passphrase: CharArray): String? = try {
    val o = JSONObject(encrypted)
    if (o.optString("format") != BACKUP_FORMAT_ENCRYPTED) null else {
        val kdf = o.getString("kdf").takeIf { it == "PBKDF2WithHmacSHA256" || it == "PBKDF2WithHmacSHA1" } ?: return null
        val iterations = o.getInt("iterations").coerceIn(10_000, 1_000_000)
        val key = deriveKey(passphrase, fromHex(o.getString("salt")), iterations, kdf)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, fromHex(o.getString("iv"))))
        String(cipher.doFinal(fromHex(o.getString("data"))), Charsets.UTF_8)
    }
} catch (e: Exception) {
    null
}
