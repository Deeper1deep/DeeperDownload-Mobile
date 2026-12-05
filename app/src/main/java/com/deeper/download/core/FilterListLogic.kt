package com.deeper.download.core

/**
 * Validates an address for a user-added filter list: https only, a real
 * dotted host, no whitespace. Returns the trimmed address, or null when it
 * is not usable. (The download itself is still size-capped and
 * content-checked by the protection manager, like the built-in lists.)
 */
fun validateFilterListUrl(raw: String): String? {
    val url = raw.trim()
    if (url.isEmpty() || url.any { it.isWhitespace() }) return null
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    val host = uri.host ?: return null
    if (!host.contains('.')) return null
    return url
}

/** Display group for the filter-list manager: bundled seed lists first, then the built-in lists, then the user's own. */
fun filterListGroup(isSeed: Boolean, isCustom: Boolean): Int = when {
    isSeed -> 0
    isCustom -> 2
    else -> 1
}

/** Sort key for one manager row: its group, then its name. */
data class FilterListRowKey(val group: Int, val name: String) : Comparable<FilterListRowKey> {
    override fun compareTo(other: FilterListRowKey): Int =
        if (group != other.group) group - other.group else name.compareTo(other.name, ignoreCase = true)
}

/** The sort key of one list row in the manager. */
fun filterListRowKey(isSeed: Boolean, isCustom: Boolean, name: String): FilterListRowKey =
    FilterListRowKey(filterListGroup(isSeed, isCustom), name)

/** How one list's update ended. */
data class ListUpdateOutcome(val name: String, val ok: Boolean)

/** The result of an "update all" run, ready to show: how many lists updated, and which failed. */
data class UpdateSummary(val updatedCount: Int, val failedNames: List<String>) {
    val allOk: Boolean get() = failedNames.isEmpty()
}

/** Folds per-list update outcomes into the summary the UI shows. */
fun summarizeUpdate(outcomes: List<ListUpdateOutcome>): UpdateSummary =
    UpdateSummary(
        updatedCount = outcomes.count { it.ok },
        failedNames = outcomes.filter { !it.ok }.map { it.name },
    )
