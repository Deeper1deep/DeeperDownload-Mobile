package com.deeper.download.core

enum class FileCategory(val folderName: String) {
    VIDEO("Videos"),
    AUDIO("Audio"),
    DOCUMENT("Documents"),
    IMAGE("Images"),
    ARCHIVE("Archives"),
    APK("APKs"),
    TORRENT("Torrents"),
    OTHER("Other"),
}

object FileCategories {
    private val BY_EXTENSION: Map<String, FileCategory> = buildMap {
        listOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "flv", "avi", "wmv", "ts", "mpg", "mpeg")
            .forEach { put(it, FileCategory.VIDEO) }
        listOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "weba", "wma")
            .forEach { put(it, FileCategory.AUDIO) }
        listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "epub", "csv")
            .forEach { put(it, FileCategory.DOCUMENT) }
        listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg")
            .forEach { put(it, FileCategory.IMAGE) }
        listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "iso")
            .forEach { put(it, FileCategory.ARCHIVE) }
        listOf("apk", "apks", "xapk").forEach { put(it, FileCategory.APK) }
        put("torrent", FileCategory.TORRENT)
    }

    private val ARCHIVE_MIME = setOf(
        "application/zip", "application/x-rar-compressed", "application/vnd.rar", "application/x-7z-compressed",
        "application/x-tar", "application/gzip", "application/x-gzip", "application/x-bzip2",
    )

    fun of(fileName: String, mime: String?): FileCategory {
        val m = mime?.substringBefore(';')?.trim()?.lowercase()
        if (m != null) {
            when {
                m.startsWith("video/") -> return FileCategory.VIDEO
                m.startsWith("audio/") -> return FileCategory.AUDIO
                m.startsWith("image/") -> return FileCategory.IMAGE
                m == "application/vnd.android.package-archive" -> return FileCategory.APK
                m == "application/x-bittorrent" -> return FileCategory.TORRENT
                m in ARCHIVE_MIME -> return FileCategory.ARCHIVE
                m == "application/pdf" || m.startsWith("text/") || m.contains("msword") ||
                    m.contains("officedocument") || m.contains("opendocument") -> return FileCategory.DOCUMENT
            }
        }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return BY_EXTENSION[ext] ?: FileCategory.OTHER
    }
}
