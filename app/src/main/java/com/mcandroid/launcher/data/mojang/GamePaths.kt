package com.mcandroid.launcher.data.mojang

import android.content.Context
import java.io.File

/**
 * Раскладка файлов игры внутри filesDir приложения:
 *
 * ```
 * filesDir/mc/
 *   versions/version_manifest_v2.json
 *   versions/<id>/<id>.json
 *   versions/<id>/<id>.jar
 *   libraries/<maven-path>
 *   assets/indexes/<assetIndexId>.json
 *   assets/objects/<hash[0:2]>/<hash>
 *   assets/log_configs/<file-id>
 *   resources/          (legacy map_to_resources)
 * ```
 */
class GamePaths(val base: File) {

    val versionsDir: File = File(base, "versions")
    val librariesDir: File = File(base, "libraries")
    val assetsDir: File = File(base, "assets")
    val objectsDir: File = File(assetsDir, "objects")
    val indexesDir: File = File(assetsDir, "indexes")
    val logConfigsDir: File = File(assetsDir, "log_configs")
    val resourcesDir: File = File(base, "resources")
    val manifestFile: File = File(versionsDir, "version_manifest_v2.json")

    init {
        versionsDir.mkdirs()
        librariesDir.mkdirs()
        objectsDir.mkdirs()
        indexesDir.mkdirs()
        logConfigsDir.mkdirs()
    }

    fun versionJson(versionId: String): File =
        File(File(versionsDir, versionId), "$versionId.json")

    fun versionJar(versionId: String): File =
        File(File(versionsDir, versionId), "$versionId.jar")

    fun libraryFile(mavenPath: String): File = File(librariesDir, mavenPath)

    fun assetIndexFile(assetIndexId: String): File = File(indexesDir, "$assetIndexId.json")

    fun assetObject(hash: String): File =
        File(File(objectsDir, hash.substring(0, 2)), hash)

    fun logConfig(fileId: String): File = File(logConfigsDir, fileId)

    companion object {
        fun fromAppContext(context: Context): GamePaths =
            GamePaths(File(context.filesDir, "mc"))
    }
}
