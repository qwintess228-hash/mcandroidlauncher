package com.mcandroid.launcher.data.runtime

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.GZIPInputStream

/**
 * Распаковка tar.gz. Поддерживает обычные файлы, каталоги, symlink и hardlink
 * (best-effort: неподдерживаемые/недоступные записи фиксируются в warnings).
 * Защита от zip-slip: выход за пределы каталога назначения запрещён.
 */
object TarExtractor {

    data class Result(
        val files: Int,
        val warnings: List<String>
    )

    /**
     * @param onEntry вызывается с нарастающим счётчиком записей (для прогресса)
     */
    fun extract(
        archive: File,
        destDir: File,
        onEntry: ((extractedFiles: Int) -> Unit)? = null
    ): Result {
        destDir.mkdirs()
        val warnings = mutableListOf<String>()
        var files = 0

        archive.inputStream().buffered().use { fileInput ->
            GZIPInputStream(fileInput).use { gzipInput ->
                TarArchiveInputStream(gzipInput).use { tarInput ->
                    while (true) {
                        val entry = tarInput.nextTarEntry ?: break
                        if (entry.name.isBlank()) continue
                        val target = resolveSafely(destDir, entry.name)
                            ?: throw IllegalStateException(
                                "Zip-slip в архиве ${archive.name}: ${entry.name}"
                            )

                        when {
                            entry.isDirectory -> target.mkdirs()

                            entry.isFile -> {
                                target.parentFile?.mkdirs()
                                target.outputStream().use { out ->
                                    tarInput.copyTo(out)
                                }
                                applyExecutableBit(target, entry)
                                files++
                                onEntry?.invoke(files)
                            }

                            entry.isSymbolicLink -> {
                                createSymlink(target, entry.linkName, archive, warnings)
                            }

                            entry.isLink -> {
                                createHardlink(destDir, target, entry.linkName, archive, warnings)
                            }

                            else -> {
                                warnings += "Пропущен тип записи ${entry.name}"
                            }
                        }
                    }
                }
            }
        }
        return Result(files = files, warnings = warnings)
    }

    private fun resolveSafely(destDir: File, entryName: String): File? {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        val candidate = File(destDir, normalized)
        val destPath = destDir.canonicalPath
        val candidatePath = candidate.canonicalPath
        if (candidatePath != destPath && !candidatePath.startsWith(destPath + File.separator)) {
            return null
        }
        return candidate
    }

    private fun applyExecutableBit(target: File, entry: TarArchiveEntry) {
        // Режим: бит исполнения владельца (0100) в POSIX-моде записи.
        if (entry.mode and 0b001001001000 != 0) {
            target.setExecutable(true, false)
        }
    }

    private fun createSymlink(
        target: File,
        linkName: String,
        archive: File,
        warnings: MutableList<String>
    ) {
        try {
            target.parentFile?.mkdirs()
            if (target.exists()) target.delete()
            Files.createSymbolicLink(target.toPath(), Paths.get(linkName))
        } catch (error: Exception) {
            warnings += "Symlink ${target.name} -> $linkName не создан: " +
                (error.message ?: error.javaClass.simpleName)
        }
    }

    private fun createHardlink(
        destDir: File,
        target: File,
        linkName: String,
        archive: File,
        warnings: MutableList<String>
    ) {
        try {
            val source = resolveSafely(destDir, linkName)
            if (source == null || !source.exists()) {
                warnings += "Hardlink ${target.name} -> $linkName: источник не найден"
                return
            }
            target.parentFile?.mkdirs()
            if (target.exists()) target.delete()
            Files.createLink(target.toPath(), source.toPath())
        } catch (error: Exception) {
            warnings += "Hardlink ${target.name} -> $linkName не создан: " +
                (error.message ?: error.javaClass.simpleName)
        }
    }
}
