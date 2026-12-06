package com.deeper.download.core

import java.net.URLDecoder
import java.net.URLEncoder

data class TranslateLanguage(val code: String, val label: String)

/** Target languages offered for page translation (each label is written in that language). */
val TRANSLATE_LANGUAGES = listOf(
    TranslateLanguage("ar", "العربية"),
    TranslateLanguage("en", "English"),
    TranslateLanguage("fr", "Français"),
    TranslateLanguage("es", "Español"),
    TranslateLanguage("de", "Deutsch"),
    TranslateLanguage("pt", "Português"),
    TranslateLanguage("tr", "Türkçe"),
    TranslateLanguage("ru", "Русский"),
    TranslateLanguage("it", "Italiano"),
    TranslateLanguage("zh-CN", "中文"),
    TranslateLanguage("ja", "日本語"),
    TranslateLanguage("ko", "한국어"),
    TranslateLanguage("hi", "हिन्दी"),
    TranslateLanguage("fa", "فارسی"),
    TranslateLanguage("ur", "اردو"),
    TranslateLanguage("id", "Bahasa Indonesia"),
)

const val DEFAULT_TRANSLATE_LANGUAGE = "ar"

fun translateLanguageByCode(code: String?): TranslateLanguage =
    TRANSLATE_LANGUAGES.firstOrNull { it.code.equals(code, true) } ?: TRANSLATE_LANGUAGES.first { it.code == DEFAULT_TRANSLATE_LANGUAGE }

private const val TRANSLATE_BASE = "https://translate.google.com/translate"

private fun hostOfUrl(url: String): String =
    url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':').lowercase()

/** True for the pages the translation service itself serves. */
fun isTranslatedUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val h = hostOfUrl(url)
    return h.endsWith(".translate.goog") || (h == "translate.google.com" && url.contains("/translate"))
}

/** A page can be sent for translation when it is a public web address that is not already translated. */
fun canTranslate(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val lower = url.lowercase()
    if (!(lower.startsWith("http://") || lower.startsWith("https://"))) return false
    if (isTranslatedUrl(url)) return false
    val h = hostOfUrl(url)
    if (h.isEmpty() || h == "localhost" || h.endsWith(".local")) return false
    if (Regex("""^(10|127)\.\d+\.\d+\.\d+$|^192\.168\.\d+\.\d+$|^172\.(1[6-9]|2\d|3[01])\.\d+\.\d+$""").matches(h)) return false
    return true
}

/** The address that shows [pageUrl] translated into [targetCode]; the source language is detected by the service. */
fun translateUrl(pageUrl: String, targetCode: String): String =
    "$TRANSLATE_BASE?sl=auto&tl=${URLEncoder.encode(targetCode, "UTF-8")}&hl=${URLEncoder.encode(targetCode, "UTF-8")}&u=${URLEncoder.encode(pageUrl, "UTF-8")}"

/** The original page behind a translate address that carries it in `u=`; null for any other address. */
fun originalUrlOfTranslated(url: String?): String? {
    if (url.isNullOrBlank() || !isTranslatedUrl(url)) return null
    val query = url.substringAfter('?', "").substringBefore('#')
    val raw = query.split('&').firstOrNull { it.startsWith("u=") }?.substring(2) ?: return null
    return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()?.takeIf { canTranslate(it) }
}
