package com.deeper.download.core

/**
 * The bundled changelog (assets/changelog.json): one entry per release,
 * newest first after parsing. Pure logic — the UI loads the asset and
 * asks here what to show. Bullets ship in English and Arabic; other
 * locales read the English bullets (the dialog's own UI text is fully
 * localized through string resources).
 */
data class ChangelogEntry(
    val versionName: String,
    val versionCode: Int,
    val date: String,
    val bulletsEn: List<String>,
    val bulletsAr: List<String>,
) {
    /** The bullets to display: Arabic when asked for and available, else English. */
    fun bullets(arabic: Boolean): List<String> =
        if (arabic && bulletsAr.isNotEmpty()) bulletsAr else bulletsEn
}

/**
 * Parses changelog.json. Malformed entries are skipped, a malformed
 * document yields an empty list — a broken changelog must never break
 * the app. The result is sorted newest first (highest versionCode).
 */
fun parseChangelog(json: String): List<ChangelogEntry> {
    val root = runCatching { MiniJson.parse(json) }.getOrNull() as? List<*> ?: return emptyList()
    val entries = ArrayList<ChangelogEntry>()
    for (item in root) {
        val obj = item as? Map<*, *> ?: continue
        val name = obj["versionName"] as? String ?: continue
        val code = (obj["versionCode"] as? Number)?.toInt() ?: continue
        val date = obj["versionDate"] as? String ?: obj["date"] as? String ?: ""
        val en = (obj["bullets"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val ar = (obj["bulletsAr"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        if (en.isEmpty() && ar.isEmpty()) continue
        entries += ChangelogEntry(name, code, date, en, ar)
    }
    return entries.sortedByDescending { it.versionCode }
}

/**
 * The What's New dialog is shown once after an update: only when a
 * previous version was actually recorded ([lastSeenVersionCode] ≥ 1)
 * and it is older than the running one. A first install records 0, so
 * it never shows (the first-run experience covers it), and the same
 * version never shows twice because the caller stores the current
 * code after showing.
 */
fun shouldShowWhatsNew(lastSeenVersionCode: Int, currentVersionCode: Int): Boolean =
    lastSeenVersionCode >= 1 && lastSeenVersionCode < currentVersionCode

/** The entry for [versionCode], or the newest entry when the exact code is not listed. */
fun entryForVersion(entries: List<ChangelogEntry>, versionCode: Int): ChangelogEntry? =
    entries.firstOrNull { it.versionCode == versionCode } ?: entries.firstOrNull()
