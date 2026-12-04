package com.deeper.download.update

import org.json.JSONObject

data class UpdateAsset(
    /** Android ABI name such as arm64-v8a, or null for a universal package. */
    val abi: String?,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
)

data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val notes: String?,
    val assets: List<UpdateAsset>,
    val signingCertSha256: String?,
)

/** Reads the update manifest (`latest.json`) and decides whether and which package applies. Pure logic, no network. */
object UpdateCore {
    fun normalizeSha256(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }

    fun parse(json: String): UpdateInfo? = try {
        val o = JSONObject(json)
        val name = o.getString("versionName").takeIf { it.isNotBlank() } ?: return null
        val code = o.getLong("versionCode")
        val assets = ArrayList<UpdateAsset>()
        fun add(abi: String?, obj: JSONObject) {
            val url = obj.optString("apkUrl")
            val sha = normalizeSha256(obj.optString("sha256"))
            if (url.startsWith("https://") && sha != null) assets += UpdateAsset(abi, url, sha, obj.optLong("sizeBytes", -1))
        }
        o.optJSONArray("assets")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                a.optString("abi").takeIf { it.isNotBlank() }?.let { add(it, a) }
            }
        }
        if (o.has("apkUrl")) add(null, o)
        UpdateInfo(name, code, o.optString("releaseNotes").takeIf { it.isNotBlank() }, assets, normalizeSha256(o.optString("signingCertSha256")))
    } catch (e: Exception) {
        null
    }

    fun isNewer(info: UpdateInfo, installedCode: Long) = info.versionCode > installedCode

    /** Picks the package for this device: an exact ABI match in the device's preference order, else a universal one. */
    fun pickAsset(info: UpdateInfo, deviceAbis: List<String>): UpdateAsset? {
        for (abi in deviceAbis) info.assets.firstOrNull { it.abi == abi }?.let { return it }
        return info.assets.firstOrNull { it.abi == null }
    }

    /** The label shown to people for the device's main architecture, or null when it is neither ARM64 nor ARM32. */
    fun archLabel(deviceAbis: List<String>): String? = when (deviceAbis.firstOrNull()) {
        "arm64-v8a" -> "ARM64"
        "armeabi-v7a", "armeabi" -> "ARM32"
        else -> null
    }

    fun assetArchLabel(asset: UpdateAsset): String? = when (asset.abi) {
        "arm64-v8a" -> "ARM64"
        "armeabi-v7a", "armeabi" -> "ARM32"
        else -> null
    }
}
