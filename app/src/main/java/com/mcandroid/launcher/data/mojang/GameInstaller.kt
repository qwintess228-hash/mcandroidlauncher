package com.mcandroid.launcher.data.mojang

import com.mcandroid.launcher.LauncherApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** Прогресс установки — отдаётся в UI через колбэк. */
sealed class InstallProgress {
    data object Manifest : InstallProgress()
    data class Profile(val versionId: String) : InstallProgress()
    data class Client(val done: Long, val total: Long) : InstallProgress()
    data class Libraries(val index: Int, val total: Int, val name: String) : InstallProgress()
    data object AssetIndex : InstallProgress()
    data class Assets(
        val done: Int,
        val total: Int,
        val bytesDone: Long,
        val bytesTotal: Long
    ) : InstallProgress()

    data object Logging : InstallProgress()
    data class Finished(val result: InstallResult) : InstallProgress()
}

/** Итог установки. */
data class InstallResult(
    val versionId: String,
    val mainClass: String,
    val assetIndexId: String?,
    val javaVersionMajor: Int?,
    val librariesInstalled: Int,
    val assetsInstalled: Int,
    val warnings: List<String>,
    val durationMs: Long
)

/**
 * Установщик файлов игры по Mojang API:
 * манифест версий -> JSON профиля -> client.jar -> библиотеки (правила ОС)
 * -> индекс и объекты ассетов -> конфиг логирования. Везде — проверка SHA-1.
 */
class GameInstaller(
    private val paths: GamePaths,
    private val downloader: Downloader = Downloader(),
    private val concurrency: Int = 12
) {

    /**
     * Полная установка.
     * @param versionId версия из манифеста; null = latest release.
     */
    suspend fun install(
        versionId: String? = null,
        onProgress: (InstallProgress) -> Unit = {}
    ): InstallResult {
        val startedAt = System.currentTimeMillis()
        val warnings = mutableListOf<String>()
        var librariesInstalled = 0
        var assetsInstalled = 0

        onProgress(InstallProgress.Manifest)
        val manifest = fetchManifest()

        val requestedId = versionId ?: manifest.latestRelease
            ?: throw IllegalStateException("В манифесте нет latest release")
        val manifestVersion = manifest.find(requestedId)
            ?: throw IllegalStateException("Версия \"$requestedId\" отсутствует в манифесте")

        onProgress(InstallProgress.Profile(requestedId))
        val jsonFile = paths.versionJson(requestedId)
        downloader.download(manifestVersion.url, jsonFile, manifestVersion.sha1)
        val profile = VersionProfileParser.parse(jsonFile.readText(Charsets.UTF_8))

        val client = profile.client
            ?: throw IllegalStateException("В профиле ${profile.id} нет downloads.client")

        onProgress(InstallProgress.Client(0L, client.size))
        downloader.download(client.url, paths.versionJar(profile.id), client.sha1) { done, total ->
            onProgress(InstallProgress.Client(done, total))
        }

        val allowedLibraries = profile.libraries.filter { LibraryRules.isAllowed(it) }
        for ((index, library) in allowedLibraries.withIndex()) {
            coroutineContext.ensureActive()
            onProgress(
                InstallProgress.Libraries(index + 1, allowedLibraries.size, library.name)
            )
            librariesInstalled += installLibrary(library, warnings)
        }

        if (profile.assetIndex != null) {
            onProgress(InstallProgress.AssetIndex)
            val indexFile = paths.assetIndexFile(profile.assetIndex.id)
            downloader.download(profile.assetIndex.url, indexFile, profile.assetIndex.sha1)
            val parsedIndex = AssetIndexParser.parse(indexFile.readText(Charsets.UTF_8))
            assetsInstalled = installAssets(parsedIndex, onProgress)
            if (parsedIndex.mapToResources) {
                copyToResources(parsedIndex.assets)
            }
        } else {
            warnings += "В профиле нет assetIndex — ресурсы не скачивались"
        }

        profile.logging?.let { logging ->
            onProgress(InstallProgress.Logging)
            downloader.download(logging.url, paths.logConfig(logging.id), logging.sha1)
        }

        val result = InstallResult(
            versionId = profile.id,
            mainClass = profile.mainClass,
            assetIndexId = profile.assetIndex?.id,
            javaVersionMajor = profile.javaVersionMajor,
            librariesInstalled = librariesInstalled,
            assetsInstalled = assetsInstalled,
            warnings = warnings,
            durationMs = System.currentTimeMillis() - startedAt
        )
        onProgress(InstallProgress.Finished(result))
        return result
    }

    /** Манифест: сеть -> кэш на диске при офлайне. */
    private suspend fun fetchManifest(): VersionManifest {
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
            if (!file.exists()) {
                throw IllegalStateException(
                    "Не удалось получить манифест версий и отсутствует локальный кэш: " +
                        (networkError.message ?: networkError.javaClass.simpleName)
                )
            }
        }
        return VersionManifestParser.parse(file.readText(Charsets.UTF_8))
    }

    /** Скачивает артефакт библиотеки + выбранный linux-классификатор нативов. @return число скачанных файлов. */
    private suspend fun installLibrary(library: Library, warnings: MutableList<String>): Int {
        var downloaded = 0

        val artifact = library.artifact
        if (artifact != null && artifact.path.isNotEmpty()) {
            if (fetchArtifact(artifact, library, required = true, warnings = warnings)) {
                downloaded++
            }
        }

        val nativeClassifier = LibraryRules.selectNativeClassifier(library)
        if (nativeClassifier != null) {
            val nativeArtifact = library.classifiers[nativeClassifier]
            if (nativeArtifact != null) {
                if (fetchArtifact(nativeArtifact, library, required = false, warnings = warnings)) {
                    downloaded++
                }
            } else {
                warnings += "Нет классификатора $nativeClassifier для ${library.name}"
            }
        }
        return downloaded
    }

    /**
     * @return true, если файл был скачан (не был валиден на диске).
     */
    private suspend fun fetchArtifact(
        artifact: RemoteArtifact,
        library: Library,
        required: Boolean,
        warnings: MutableList<String>
    ): Boolean {
        val target = paths.libraryFile(artifact.path)
        val url = resolveUrl(library, artifact)
        return try {
            downloader.download(url, target, artifact.sha1)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: DownloadException) {
            val mirrorTried = tryMavenCentralMirror(url, artifact, target, required, warnings)
            if (mirrorTried) {
                true
            } else if (!required && error.httpCode == 404) {
                warnings += "Пропущен опциональный артефакт ${artifact.path} (HTTP404)"
                false
            } else {
                throw error
            }
        }
    }

    /** Fallback: libraries.minecraft.net -> Maven Central (одинаковый maven-путь). */
    private suspend fun tryMavenCentralMirror(
        primaryUrl: String,
        artifact: RemoteArtifact,
        target: File,
        required: Boolean,
        warnings: MutableList<String>
    ): Boolean {
        if (!primaryUrl.startsWith(MojangEndpoints.LIBRARIES_BASE) || artifact.path.isEmpty()) {
            return false
        }
        val mirrorUrl = MojangEndpoints.MAVEN_CENTRAL_BASE.trimEnd('/') + "/" + artifact.path
        return try {
            val downloaded = downloader.download(mirrorUrl, target, artifact.sha1)
            if (downloaded) {
                warnings += "Скачано зеркалом Maven Central: ${artifact.path}"
            }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (mirrorError: Exception) {
            if (required) {
                throw IllegalStateException(
                    "Не удалось скачать ${artifact.path}: основное зеркало и Maven Central недоступны",
                    mirrorError
                )
            }
            false
        }
    }

    private fun resolveUrl(library: Library, artifact: RemoteArtifact): String {
        if (artifact.url.isNotEmpty()) return artifact.url
        val base = library.mavenUrlBase ?: MojangEndpoints.LIBRARIES_BASE
        return base.trimEnd('/') + "/" + artifact.path
    }

    /** Параллельная загрузка объектов ассетов с SHA-1. @return число реально скачанных файлов. */
    private suspend fun installAssets(
        index: ParsedAssetIndex,
        onProgress: (InstallProgress) -> Unit
    ): Int {
        val assets = index.assets
        if (assets.isEmpty()) return 0

        val bytesTotal = assets.fold(0L) { sum, asset -> sum + asset.size }
        val doneCounter = AtomicInteger(0)
        val downloadedCounter = AtomicInteger(0)
        val bytesDone = AtomicLong(0L)
        val lastEmitMs = AtomicLong(0L)

        val semaphore = Semaphore(concurrency)

        coroutineScope {
            val jobs = assets.map { asset ->
                launch(Dispatchers.IO) {
                    semaphore.withPermit {
                        coroutineContext.ensureActive()
                        val url = MojangEndpoints.RESOURCES_BASE +
                            asset.hash.substring(0, 2) + "/" + asset.hash
                        val target = paths.assetObject(asset.hash)
                        val wasDownloaded = downloader.download(url, target, asset.hash)
                        if (wasDownloaded) {
                            downloadedCounter.incrementAndGet()
                        }
                        bytesDone.addAndGet(asset.size)
                        val done = doneCounter.incrementAndGet()
                        val now = System.currentTimeMillis()
                        val previous = lastEmitMs.get()
                        if (now - previous >= PROGRESS_INTERVAL_MS || done == assets.size) {
                            if (lastEmitMs.compareAndSet(previous, now)) {
                                onProgress(
                                    InstallProgress.Assets(
                                        done = done,
                                        total = assets.size,
                                        bytesDone = bytesDone.get(),
                                        bytesTotal = bytesTotal
                                    )
                                )
                            }
                        }
                    }
                }
            }
            jobs.forEach { it.join() }
        }

        onProgress(
            InstallProgress.Assets(
                done = assets.size,
                total = assets.size,
                bytesDone = bytesTotal,
                bytesTotal = bytesTotal
            )
        )
        return downloadedCounter.get()
    }

    /** Legacy-индексы с map_to_resources: дублируют объекты в <gameDir>/resources/. */
    private fun copyToResources(assets: List<Asset>) {
        for (asset in assets) {
            val source = paths.assetObject(asset.hash)
            if (!source.exists()) continue
            val target = File(paths.resourcesDir, asset.path)
            target.parentFile?.mkdirs()
            if (!target.exists() || target.length() != source.length()) {
                source.copyTo(target, overwrite = true)
            }
        }
    }

    companion object {
        private const val PROGRESS_INTERVAL_MS = 300L

        fun createDefault(): GameInstaller =
            GameInstaller(GamePaths.fromAppContext(LauncherApp.appContext))
    }
}
