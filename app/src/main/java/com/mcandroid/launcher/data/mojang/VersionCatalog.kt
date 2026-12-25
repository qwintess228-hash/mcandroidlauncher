package com.mcandroid.launcher.data.mojang

import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Установленная версия в filesDir. */
data class InstalledVersion(
    val id: String,
    /** Тип из JSON профиля: release / snapshot / old_alpha / old_beta. */
    val type: String?,
    /** Есть ли client.jar (без неё запуск невозможен). */
    val hasJar: Boolean
)

/**
 * Каталог версий для UI выбора:
 * - [installed] — сканирование versions/<id>/<id>.json на диске;
 * - [manifest] — все версии Mojang: обновление кэша с фолбэком
 *   на локальный файл (та же схема, что у установщика).
 */
class VersionCatalog(
    private val paths: GamePaths,
    private val downloader: Downloader = Downloader()
) {

    /** Установленные версии: сначала с jar, затем по идентификатору. */
    fun installed(): List<InstalledVersion> {
        val dirs = paths.versionsDir.listFiles { file -> file.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val id = dir.name
            val jsonFile = paths.versionJson(id)
            if (!jsonFile.isFile) return@mapNotNull null
            val type = try {
                JSONObject(jsonFile.readText(Charsets.UTF_8))
                    .optString("type", "")
                    .takeIf { it.isNotEmpty() }
            } catch (error: Exception) {
                null
            }
            InstalledVersion(id = id, type = type, hasJar = paths.versionJar(id).isFile)
        }.sortedWith(
            compareByDescending<InstalledVersion> { it.hasJar }
                .thenBy { it.id }
        )
    }

    /**
     * Манифест всех версий: пытается обновить кэш в фоне, при сетевой
     * ошибке читает локальный кэш; без кэша и без сети — ошибка.
     */
    suspend fun manifest(): VersionManifest {
        val file = paths.manifestFile
        try {
            downloader.download(
                MojangEndpoints.VERSION_MANIFEST,
                file,
                expectedSha1 = null,
                force = true
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (networkError: Exception) {
            if (!file.isFile) {
                throw IllegalStateException(
                    "Нет доступа к манифесту версий и отсутствует локальный кэш: " +
                        (networkError.message ?: networkError.javaClass.simpleName)
                )
            }
        }
        return VersionManifestParser.parse(file.readText(Charsets.UTF_8))
    }

    companion object {
        fun createDefault(): VersionCatalog =
            VersionCatalog(GamePaths.fromAppContext(com.mcandroid.launcher.LauncherApp.appContext))
    }
}
