package com.mcandroid.launcher.data.runtime

import android.content.Context
import com.mcandroid.launcher.LauncherApp
import com.mcandroid.launcher.data.mojang.Downloader
import com.mcandroid.launcher.data.mojang.DownloadException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Прогресс установки рантайма. */
sealed class RuntimeProgress {
    data object Manifest : RuntimeProgress()
    data class Downloading(
        val componentId: String,
        val done: Long,
        val total: Long
    ) : RuntimeProgress()

    data class Extracting(
        val componentId: String,
        val files: Int
    ) : RuntimeProgress()

    data class Ready(val result: RuntimeInstallResult) : RuntimeProgress()
}

/** Итог установки рантайма — всё, что нужно для запуска JVM (Шаг 4). */
data class RuntimeInstallResult(
    val selectedJreId: String,
    val jreHome: File,
    val libjvm: File,
    val nativeLibDirs: List<File>,
    val javaLibraryPath: String,
    val installedComponents: List<String>,
    val warnings: List<String>
)

/**
 * Runtime Manager: скачивает из [RuntimeRepository] манифест, tar.gz-компоненты
 * (JRE AArch64 под требуемую версию Java + нативные библиотеки LWJGL3/GL4ES/ANGLE),
 * проверяет SHA-1 и распаковывает в filesDir/runtimes/components/<id>/.
 *
 * Повторный запуск пропуска компоненты с совпадающим SHA-1 в маркере .component.json.
 */
class RuntimeInstaller(
    private val filesDir: File,
    private val repository: RuntimeRepository = RuntimeRepository(),
    private val downloader: Downloader = Downloader()
) {

    private val rootDir = File(filesDir, "runtimes")
    private val archivesDir = File(rootDir, "archives")
    private val componentsDir = File(rootDir, "components")
    private val manifestCache = File(rootDir, "runtimes.json")

    init {
        archivesDir.mkdirs()
        componentsDir.mkdirs()
    }

    /**
     * Обеспечивает наличие всех native-компонентов и JRE под
     * [requiredJavaVersion] (8/17/21 с округлением вверх).
     */
    suspend fun ensure(
        requiredJavaVersion: Int,
        onProgress: (RuntimeProgress) -> Unit = {}
    ): RuntimeInstallResult = withContext(Dispatchers.IO) {
        onProgress(RuntimeProgress.Manifest)
        val manifest = fetchManifest()

        val jre = manifest.selectJre(requiredJavaVersion)
            ?: throw IllegalStateException(
                "В манифесте рантаймов нет JRE (требуется Java $requiredJavaVersion)"
            )

        val components = manifest.nativeComponents + jre
        val installed = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        for (component in components) {
            val componentDir = File(componentsDir, component.id)
            if (isUpToDate(component, componentDir)) {
                installed += component.id
                continue
            }

            val archive = File(archivesDir, component.file)
            try {
                downloader.download(
                    repository.fileUrl(component.file),
                    archive,
                    component.sha1
                ) { done, total ->
                    onProgress(
                        RuntimeProgress.Downloading(
                            componentId = component.id,
                            done = done,
                            total = if (total > 0) total else component.size
                        )
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: DownloadException) {
                throw IllegalStateException(
                    "Не удалось скачать компонент \"${component.id}\" из " +
                        "${repository.baseUrl}: ${error.message}",
                    error
                )
            }

            onProgress(RuntimeProgress.Extracting(component.id, 0))
            if (componentDir.exists()) {
                componentDir.deleteRecursively()
            }
            componentDir.mkdirs()

            var lastEmit = 0L
            val extraction = TarExtractor.extract(archive, componentDir) { files ->
                val now = System.currentTimeMillis()
                if (now - lastEmit >= EXTRACT_PROGRESS_MS) {
                    lastEmit = now
                    onProgress(RuntimeProgress.Extracting(component.id, files))
                }
            }
            warnings += extraction.warnings
            writeMarker(component, componentDir, extraction.files)
            onProgress(RuntimeProgress.Extracting(component.id, extraction.files))
            installed += component.id
        }

        val jreDir = File(componentsDir, jre.id)
        val libjvm = findLibjvm(jreDir)
            ?: throw IllegalStateException(
                "libjvm.so не найден после распаковки ${jre.id} — " +
                    "проверьте, что архив содержит AArch64 JRE"
            )
        val jreHome = resolveJreHome(jreDir, libjvm)

        val nativeDirs = manifest.nativeComponents.map { File(componentsDir, it.id) }
            .filter { it.isDirectory }
        val libraryPath = (nativeDirs + jreHome.resolve("lib").takeIf { it.isDirectory })
            .filterNotNull()
            .joinToString(File.pathSeparator) { it.absolutePath }

        val result = RuntimeInstallResult(
            selectedJreId = jre.id,
            jreHome = jreHome,
            libjvm = libjvm,
            nativeLibDirs = nativeDirs,
            javaLibraryPath = libraryPath,
            installedComponents = installed,
            warnings = warnings
        )
        onProgress(RuntimeProgress.Ready(result))
        result
    }

    /** Манифест: сеть -> локальный кэш при офлайне. */
    private suspend fun fetchManifest(): RuntimeManifest {
        try {
            downloader.download(
                repository.manifestUrl,
                manifestCache,
                expectedSha1 = null,
                force = true
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (networkError: Exception) {
            if (!manifestCache.exists()) {
                throw IllegalStateException(
                    "Манифест рантаймов недоступен (${repository.manifestUrl}) " +
                        "и локального кэша нет: " +
                        (networkError.message ?: networkError.javaClass.simpleName),
                    networkError
                )
            }
        }
        return RuntimeManifestParser.parse(manifestCache.readText(Charsets.UTF_8))
    }

    private fun isUpToDate(component: RuntimeComponent, componentDir: File): Boolean {
        val marker = File(componentDir, MARKER_FILE)
        if (!marker.isFile || !componentDir.isDirectory) return false
        return runCatching {
            val json = JSONObject(marker.readText(Charsets.UTF_8))
            val sha1Matches = json.getString("sha1").equals(component.sha1, ignoreCase = true)
            val extractedFiles = json.optInt("files", -1)
            sha1Matches && extractedFiles > 0
        }.getOrDefault(false)
    }

    private fun writeMarker(component: RuntimeComponent, componentDir: File, files: Int) {
        val json = JSONObject()
            .put("id", component.id)
            .put("sha1", component.sha1)
            .put("files", files)
            .put("installedAt", System.currentTimeMillis())
        File(componentDir, MARKER_FILE).writeText(json.toString(), Charsets.UTF_8)
    }

    /** Рекурсивный поиск libjvm.so внутри распакованного компонента. */
    fun findLibjvm(root: File, maxDepth: Int = 6): File? {
        if (!root.isDirectory) return null
        fun search(dir: File, depth: Int): File? {
            if (depth > maxDepth) return null
            val children = dir.listFiles() ?: return null
            for (child in children) {
                if (child.isFile && child.name == "libjvm.so") return child
            }
            for (child in children) {
                if (child.isDirectory) {
                    val found = search(child, depth + 1)
                    if (found != null) return found
                }
            }
            return null
        }
        return search(root, 0)
    }

    /**
     * Определяет java.home по пути libjvm:
     * `<home>/lib/server/libjvm.so` (JDK17+), `<home>/lib/aarch64/server/libjvm.so`,
     * `<home>/jre/lib/aarch64/server/libjvm.so` (JRE8) и client-варианты.
     */
    fun resolveJreHome(componentDir: File, libjvm: File): File {
        val path = libjvm.absolutePath
        val suffixes = listOf(
            "/lib/server/libjvm.so",
            "/lib/client/libjvm.so",
            "/lib/aarch64/server/libjvm.so",
            "/lib/aarch64/client/libjvm.so",
            "/lib/arm/server/libjvm.so"
        )
        for (suffix in suffixes) {
            if (path.endsWith(suffix)) {
                return File(path.substring(0, path.length - suffix.length))
            }
        }
        // Нестандартная раскладка: считаем домом каталог, выше которого лежит lib/.
        var current: File? = libjvm.parentFile
        while (current != null && current != componentDir) {
            if (File(current, "lib").isDirectory || File(current, "bin").isDirectory) {
                return current
            }
            current = current.parentFile
        }
        return componentDir
    }

    companion object {
        private const val MARKER_FILE = ".component.json"
        private const val EXTRACT_PROGRESS_MS = 150L

        fun createDefault(context: Context = LauncherApp.appContext): RuntimeInstaller =
            RuntimeInstaller(filesDir = context.filesDir)
    }
}
