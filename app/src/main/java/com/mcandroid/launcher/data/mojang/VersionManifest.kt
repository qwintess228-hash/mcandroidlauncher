package com.mcandroid.launcher.data.mojang

import org.json.JSONObject

/** Одна версия в version_manifest_v2.json. */
data class ManifestVersion(
    val id: String,
    val type: String,
    val url: String,
    val sha1: String?,
    val releaseTime: String
)

/** Манифест всех версий игры. */
data class VersionManifest(
    val latestRelease: String?,
    val latestSnapshot: String?,
    val versions: List<ManifestVersion>
) {
    fun find(id: String): ManifestVersion? = versions.firstOrNull { it.id == id }
}

object VersionManifestParser {

    fun parse(raw: String): VersionManifest {
        val root = JSONObject(raw)
        val latest = root.optJSONObject("latest")
        val versionsArray = root.getJSONArray("versions")
        val versions = ArrayList<ManifestVersion>(versionsArray.length())
        for (i in 0 until versionsArray.length()) {
            val v = versionsArray.getJSONObject(i)
            versions += ManifestVersion(
                id = v.getString("id"),
                type = v.optString("type", "release"),
                url = v.getString("url"),
                sha1 = if (v.has("sha1")) v.getString("sha1") else null,
                releaseTime = v.optString("releaseTime", "")
            )
        }
        return VersionManifest(
            latestRelease = latest?.optString("release")?.takeIf { it.isNotEmpty() },
            latestSnapshot = latest?.optString("snapshot")?.takeIf { it.isNotEmpty() },
            versions = versions
        )
    }
}
