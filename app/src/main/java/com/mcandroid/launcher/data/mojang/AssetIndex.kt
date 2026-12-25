package com.mcandroid.launcher.data.mojang

import org.json.JSONObject

/** Один объект ресурсов (asset): путь внутри assets + хеш + размер. */
data class Asset(
    val path: String,
    val hash: String,
    val size: Long
)

/** Разобранный индекс ассетов. */
data class ParsedAssetIndex(
    val mapToResources: Boolean,
    val assets: List<Asset>
)

object AssetIndexParser {

    fun parse(raw: String): ParsedAssetIndex {
        val root = JSONObject(raw)
        val mapToResources = root.optBoolean("map_to_resources", false)
        val objects = root.getJSONObject("objects")
        val assets = ArrayList<Asset>(objects.length())
        val keys = objects.keys()
        while (keys.hasNext()) {
            val path = keys.next()
            val entry = objects.getJSONObject(path)
            assets += Asset(
                path = path,
                hash = entry.getString("hash"),
                size = entry.optLong("size", 0L)
            )
        }
        return ParsedAssetIndex(mapToResources = mapToResources, assets = assets)
    }
}
