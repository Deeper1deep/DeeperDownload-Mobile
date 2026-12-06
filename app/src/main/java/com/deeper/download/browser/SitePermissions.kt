package com.deeper.download.browser

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** What a website can ask for that this browser knows how to hand over. Nothing else is ever granted. */
enum class SiteResource(val key: String, val androidPermissions: List<String>) {
    CAMERA("camera", listOf("android.permission.CAMERA")),
    MICROPHONE("microphone", listOf("android.permission.RECORD_AUDIO")),

    /** Either location permission is enough for the WebView; the fine one is asked first, the coarse one comes with it. */
    LOCATION("location", listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"));

    companion object {
        fun fromKey(key: String): SiteResource? = values().firstOrNull { it.key == key }
    }
}

enum class SiteDecision { ALLOW, DENY }

/** Pure rules for turning WebView resource names into things this browser supports. */
object SitePermissionPolicy {
    private const val VIDEO_CAPTURE = "android.webkit.resource.VIDEO_CAPTURE"
    private const val AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"

    /** The WebView resource a [SiteResource] opens, or null for geolocation (it has its own callback). */
    fun webResourceOf(resource: SiteResource): String? = when (resource) {
        SiteResource.CAMERA -> VIDEO_CAPTURE
        SiteResource.MICROPHONE -> AUDIO_CAPTURE
        SiteResource.LOCATION -> null
    }

    /** The supported resources in a request, in a stable order. Protected media ids, MIDI and anything unknown are left out and never granted. */
    fun supportedIn(webResources: Array<String>): List<SiteResource> {
        val out = ArrayList<SiteResource>()
        if (webResources.contains(VIDEO_CAPTURE)) out += SiteResource.CAMERA
        if (webResources.contains(AUDIO_CAPTURE)) out += SiteResource.MICROPHONE
        return out
    }

    /** Android runtime permissions still missing for [resources], given what is [granted] already. The WebView never bypasses these. */
    fun missingAndroidPermissions(resources: List<SiteResource>, granted: (String) -> Boolean): List<String> {
        val missing = LinkedHashSet<String>()
        for (r in resources) {
            val ok = if (r == SiteResource.LOCATION) r.androidPermissions.any(granted) else r.androidPermissions.all(granted)
            if (!ok) missing += if (r == SiteResource.LOCATION) r.androidPermissions else r.androidPermissions
        }
        return missing.toList()
    }

    /** Resources the user may use after the Android prompt: only those whose Android permission is now really granted. */
    fun usableAfterPrompt(resources: List<SiteResource>, granted: (String) -> Boolean): List<SiteResource> =
        resources.filter { r -> if (r == SiteResource.LOCATION) r.androidPermissions.any(granted) else r.androidPermissions.all(granted) }

    /** Where a decision for [host] comes from: a remembered one, or null meaning "ask". Never grants on its own for a mix: one denied resource denies the request. */
    fun remembered(store: SitePermissionStore, host: String, resources: List<SiteResource>): SiteDecision? {
        if (resources.isEmpty()) return SiteDecision.DENY
        val decisions = resources.map { store.get(host, it) }
        return when {
            decisions.any { it == SiteDecision.DENY } -> SiteDecision.DENY
            decisions.all { it == SiteDecision.ALLOW } -> SiteDecision.ALLOW
            else -> null
        }
    }
}

/**
 * Remembered per-site decisions. Kept as one JSON string in preferences: `{"host":{"camera":"allow"}}`.
 * Private tabs never read or write here.
 */
class SitePermissionStore(private val prefs: SharedPreferences?) {
    private val lock = Any()
    private var data: MutableMap<String, MutableMap<SiteResource, SiteDecision>> = parse(prefs?.getString(KEY, null))

    fun get(host: String, resource: SiteResource): SiteDecision? = synchronized(lock) { data[norm(host)]?.get(resource) }

    fun set(host: String, resource: SiteResource, decision: SiteDecision) {
        synchronized(lock) { data.getOrPut(norm(host)) { LinkedHashMap() }[resource] = decision }
        save()
    }

    /** Forgets one decision (revoke). The site is asked again next time. */
    fun clear(host: String, resource: SiteResource) {
        synchronized(lock) {
            data[norm(host)]?.let { m ->
                m.remove(resource)
                if (m.isEmpty()) data.remove(norm(host))
            }
        }
        save()
    }

    /** Forgets everything for one site. */
    fun clearSite(host: String) {
        synchronized(lock) { data.remove(norm(host)) }
        save()
    }

    fun clearAll() {
        synchronized(lock) { data.clear() }
        save()
    }

    /** Sites with at least one remembered decision, sorted by host. */
    fun sites(): List<Pair<String, Map<SiteResource, SiteDecision>>> = synchronized(lock) {
        data.entries.sortedBy { it.key }.map { it.key to LinkedHashMap(it.value) }
    }

    fun toJson(): String = synchronized(lock) {
        val root = JSONObject()
        for ((host, m) in data) {
            val o = JSONObject()
            for ((r, d) in m) o.put(r.key, d.name.lowercase())
            root.put(host, o)
        }
        root.toString()
    }

    private fun save() {
        prefs?.edit()?.putString(KEY, toJson())?.apply()
    }

    companion object {
        private const val KEY = "site_permissions"
        private var shared: SitePermissionStore? = null

        fun get(context: Context): SitePermissionStore = synchronized(this) {
            shared ?: SitePermissionStore(context.applicationContext.getSharedPreferences("site_permissions", Context.MODE_PRIVATE)).also { shared = it }
        }

        fun norm(host: String): String = host.trim().lowercase().removePrefix("www.")

        fun parse(json: String?): MutableMap<String, MutableMap<SiteResource, SiteDecision>> {
            val out = LinkedHashMap<String, MutableMap<SiteResource, SiteDecision>>()
            if (json.isNullOrBlank()) return out
            try {
                val root = JSONObject(json)
                for (host in root.keys()) {
                    val o = root.optJSONObject(host) ?: continue
                    val m = LinkedHashMap<SiteResource, SiteDecision>()
                    for (k in o.keys()) {
                        val r = SiteResource.fromKey(k) ?: continue
                        val d = when (o.optString(k)) {
                            "allow" -> SiteDecision.ALLOW
                            "deny" -> SiteDecision.DENY
                            else -> continue
                        }
                        m[r] = d
                    }
                    if (m.isNotEmpty()) out[norm(host)] = m
                }
            } catch (_: Exception) {
                // A damaged value means "nothing remembered": sites are asked again.
            }
            return out
        }
    }
}

/** A question waiting for the user: [host] wants [resources]. [respond] must be called exactly once. */
class SitePermissionPrompt(
    val host: String,
    val resources: List<SiteResource>,
    /** False in a private tab: the answer is for this visit only and the remember options are hidden. */
    val canRemember: Boolean,
    val respond: (allow: Boolean, remember: Boolean) -> Unit,
)

/**
 * The screen's side of things that need an Activity: Android permission prompts and the document picker.
 * Lives for the whole process so a result that arrives after the screen was rebuilt still finds its page.
 */
object BrowserHostBridge {
    @Volatile var requestAndroidPermissions: ((Array<String>, (Map<String, Boolean>) -> Unit) -> Unit)? = null
    @Volatile var launchPicker: ((android.content.Intent) -> Boolean)? = null

    private var pendingPermissions: ((Map<String, Boolean>) -> Unit)? = null
    private var pendingPicker: ((Int, android.content.Intent?) -> Unit)? = null

    /** Called by the screen when its permission launcher answers. */
    fun deliverPermissionResult(result: Map<String, Boolean>) {
        val cb = pendingPermissions
        pendingPermissions = null
        cb?.invoke(result)
    }

    fun askAndroidPermissions(perms: Array<String>, cb: (Map<String, Boolean>) -> Unit): Boolean {
        val launcher = requestAndroidPermissions ?: return false
        pendingPermissions?.invoke(emptyMap())
        pendingPermissions = cb
        launcher(perms) { }
        return true
    }

    fun pickFile(intent: android.content.Intent, cb: (Int, android.content.Intent?) -> Unit): Boolean {
        val launcher = launchPicker ?: return false
        pendingPicker?.invoke(android.app.Activity.RESULT_CANCELED, null)
        pendingPicker = cb
        if (!launcher(intent)) {
            pendingPicker = null
            return false
        }
        return true
    }

    fun deliverPickerResult(code: Int, data: android.content.Intent?) {
        val cb = pendingPicker
        pendingPicker = null
        cb?.invoke(code, data)
    }

    /** The page went away or the screen is gone: whoever waits gets a "cancelled" so nothing hangs. */
    fun cancelPending() {
        pendingPermissions?.invoke(emptyMap())
        pendingPermissions = null
        val p = pendingPicker
        pendingPicker = null
        p?.invoke(android.app.Activity.RESULT_CANCELED, null)
    }
}

/** What an `<input type=file>` asked for, turned into a document-picker request. Pure so it is tested. */
object FileChooserSpec {
    private val EXT_MIME = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp",
        "heic" to "image/heic", "mp4" to "video/mp4", "mov" to "video/quicktime", "webm" to "video/webm", "mkv" to "video/x-matroska",
        "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "wav" to "audio/wav", "ogg" to "audio/ogg", "pdf" to "application/pdf",
        "txt" to "text/plain", "csv" to "text/csv", "json" to "application/json", "zip" to "application/zip",
        "doc" to "application/msword", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel", "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint", "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )

    /**
     * Accept entries (for example image slash star, `.pdf`, `video/mp4`, blanks, commas inside one entry) to MIME types.
     * An empty result means "anything". An extension we do not know is skipped; if that leaves nothing, anything is allowed
     * (a picker that shows nothing is worse than one that shows everything).
     */
    fun mimeTypes(accept: Array<String>?): List<String> {
        val out = LinkedHashSet<String>()
        var sawAny = false
        for (raw in accept.orEmpty()) {
            for (part in raw.split(',')) {
                val t = part.trim().lowercase()
                if (t.isEmpty()) continue
                sawAny = true
                when {
                    t.startsWith(".") -> EXT_MIME[t.removePrefix(".")]?.let { out += it }
                    t.contains('/') && t.length >= 3 -> out += t
                }
            }
        }
        return if (!sawAny) emptyList() else out.toList()
    }
}
