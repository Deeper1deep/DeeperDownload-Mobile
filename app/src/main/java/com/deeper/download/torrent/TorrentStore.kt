package com.deeper.download.torrent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps the torrent list on disk so active torrents survive a restart, together with the two
 * per-torrent files the engine needs to continue where it stopped:
 * - `<infoHash>.torrent`: a copy of the `.torrent` file the user added
 * - `<infoHash>.resume`: the torrent library's resume data (which pieces are done, peers, trackers)
 *
 * Everything lives in [dir]. File names come only from validated info-hashes, so no value read from
 * a torrent can make this class touch a file outside that folder. No native code here, so it is
 * covered by plain unit tests.
 */
class TorrentStore(private val dir: File) {

    private val listFile get() = File(dir, LIST_NAME)

    /**
     * False when the saved list is missing or was ever damaged. Files that look like they belong to
     * no torrent must then be kept: their entry may be one that could not be read.
     */
    @Synchronized
    fun isCleanupSafe(): Boolean = listFile.isFile && !File(listFile.path + ".bad").exists()

    @Synchronized
    fun load(): List<TorrentRecord> {
        val file = listFile
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val seen = HashSet<String>()
            val parsed = (0 until arr.length())
                .mapNotNull { i -> runCatching { fromJson(arr.getJSONObject(i)) }.getOrNull() }
            // Some entries are unreadable: keep a copy before the next save drops them for good.
            if (parsed.size != arr.length()) runCatching { file.copyTo(File(file.path + ".bad"), overwrite = true) }
            parsed.filter { seen.add(it.infoHash) }
        } catch (e: Exception) {
            // Keep the unreadable file for inspection instead of silently overwriting it.

            runCatching { file.renameTo(File(file.path + ".bad")) }
            emptyList()
        }
    }

    @Synchronized
    fun save(records: List<TorrentRecord>) {
        val arr = JSONArray()
        records.forEach { arr.put(toJson(it)) }
        writeAtomic(listFile, arr.toString().toByteArray(Charsets.UTF_8))
    }

    // ---- .torrent copies ----

    @Synchronized
    fun saveTorrentFile(infoHash: String, data: ByteArray) = writeAtomic(torrentFile(infoHash), data)

    /** The saved `.torrent` bytes, or null when there is none. */
    @Synchronized
    fun readTorrentFile(infoHash: String): ByteArray? = readOrNull(torrentFile(infoHash))

    // ---- resume data ----

    @Synchronized
    fun saveResumeData(infoHash: String, data: ByteArray) = writeAtomic(resumeFile(infoHash), data)

    /** The saved resume data, or null when there is none. */
    @Synchronized
    fun readResumeData(infoHash: String): ByteArray? = readOrNull(resumeFile(infoHash))

    // ---- cleanup ----


    /** Removes the `.torrent` copy and the resume data of one torrent. */
    @Synchronized
    fun deleteFiles(infoHash: String) {
        torrentFile(infoHash).delete()
        resumeFile(infoHash).delete()
    }

    /** Removes `.torrent` and resume files that belong to no record in [known]. Returns how many were removed. */
    @Synchronized
    fun removeOrphans(known: Collection<String>): Int {
        val keep = known.toSet()
        var removed = 0
        dir.listFiles()?.forEach { f ->
            val hash = when {
                f.name.endsWith(TORRENT_SUFFIX) -> f.name.removeSuffix(TORRENT_SUFFIX)
                f.name.endsWith(RESUME_SUFFIX) -> f.name.removeSuffix(RESUME_SUFFIX)
                else -> return@forEach
            }
            if (hash !in keep && f.delete()) removed++
        }
        return removed
    }

    // ---- JSON ----

    private fun toJson(r: TorrentRecord): JSONObject {
        val o = JSONObject()
            .put("infoHash", r.infoHash)
            .put("name", r.name)
            .put("hasTorrentFile", r.hasTorrentFile)
            .put("phase", r.phase.name)
            .put("isMultiFile", r.isMultiFile)

            .put("totalBytes", r.totalBytes)
            .put("doneBytes", r.doneBytes)
            .put("createdAt", r.createdAt)
        r.magnet?.let { o.put("magnet", it) }
        r.completedAt?.let { o.put("completedAt", it) }
        r.errorMessage?.let { o.put("errorMessage", it) }
        r.exportedPath?.let { o.put("exportedPath", it) }
        val files = JSONArray()
        r.files.forEach { files.put(JSONObject().put("p", it.path).put("s", it.size)) }
        o.put("files", files)
        return o
    }

    private fun fromJson(o: JSONObject): TorrentRecord {
        val hash = o.getString("infoHash")
        require(isValidInfoHash(hash)) { "Bad info-hash" }
        val files = o.optJSONArray("files")?.let { arr ->
            (0 until arr.length()).map { n ->
                val fo = arr.getJSONObject(n)
                TorrentFile(fo.getString("p"), fo.getLong("s"))
            }
        } ?: emptyList()
        return TorrentRecord(
            infoHash = hash,
            name = TorrentRecord.safeTorrentName(o.optString("name"), hash),
            magnet = o.optString("magnet").takeIf { it.isNotEmpty() },
            hasTorrentFile = o.optBoolean("hasTorrentFile", false),
            // An unknown phase (for example from a newer version) must not start a download by itself.
            phase = runCatching { TorrentPhase.valueOf(o.getString("phase")) }.getOrDefault(TorrentPhase.PAUSED),
            files = files,
            isMultiFile = o.optBoolean("isMultiFile", false),
            totalBytes = o.optLong("totalBytes", 0),

            doneBytes = o.optLong("doneBytes", 0),
            createdAt = o.optLong("createdAt", 0),
            completedAt = if (o.has("completedAt")) o.getLong("completedAt") else null,
            errorMessage = o.optString("errorMessage").takeIf { it.isNotEmpty() },
            exportedPath = o.optString("exportedPath").takeIf { it.isNotEmpty() },
        )
    }

    // ---- files ----

    private fun torrentFile(infoHash: String) = File(dir, checked(infoHash) + TORRENT_SUFFIX)

    private fun resumeFile(infoHash: String) = File(dir, checked(infoHash) + RESUME_SUFFIX)

    private fun checked(infoHash: String): String {
        require(isValidInfoHash(infoHash)) { "Bad info-hash" }
        return infoHash
    }

    private fun readOrNull(file: File): ByteArray? =
        try {
            if (file.isFile) file.readBytes() else null
        } catch (e: Exception) {
            null
        }

    private fun writeAtomic(file: File, data: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(file)) {
            file.delete()

            tmp.renameTo(file)
        }
    }

    companion object {
        private const val LIST_NAME = "torrents.json"
        private const val TORRENT_SUFFIX = ".torrent"
        private const val RESUME_SUFFIX = ".resume"

        /** 40 lowercase hex characters, the form used everywhere in the app. */
        fun isValidInfoHash(value: String): Boolean =
            value.length == 40 && value.all { it in '0'..'9' || it in 'a'..'f' }
    }
}
