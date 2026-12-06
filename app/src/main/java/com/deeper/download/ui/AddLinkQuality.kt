package com.deeper.download.ui

import com.deeper.download.engine.Candidate

/**
 * True when [candidates] are several qualities of ONE video (the YouTube quality list):
 * they all carry a stable quality key and come from the same page. Those are alternatives,
 * so the add-link sheet lets the user pick exactly one. A page with several different files
 * is not a quality choice and stays a multi-select list.
 */
fun isQualityChoice(candidates: List<Candidate>): Boolean {
    if (candidates.size < 2) return false
    val page = candidates.first().sourcePage ?: return false
    return candidates.all { it.sourceKey != null && it.sourcePage == page }
}
