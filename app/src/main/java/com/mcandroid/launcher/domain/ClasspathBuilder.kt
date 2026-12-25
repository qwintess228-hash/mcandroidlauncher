package com.mcandroid.launcher.domain

import com.mcandroid.launcher.data.mojang.GamePaths
import com.mcandroid.launcher.data.mojang.LibraryRules
import com.mcandroid.launcher.data.mojang.VersionProfile
import java.io.File

/**
 * Собирает classpath запуска: разрешённые правилами библиотеки (в порядке
 * профиля) + client.jar последним. Нативные классификаторы в classpath
 * не входят — они распаковываются отдельно на шаге запуска.
 */
object ClasspathBuilder {

    fun build(profile: VersionProfile, paths: GamePaths): List<File> {
        val libraries = profile.libraries
            .filter { LibraryRules.isAllowed(it) }
            .mapNotNull { library ->
                val artifact = library.artifact ?: return@mapNotNull null
                if (artifact.path.isEmpty()) null else paths.libraryFile(artifact.path)
            }
            .filter { it.isFile }
        return libraries + paths.versionJar(profile.id)
    }

    fun asString(entries: List<File>): String =
        entries.joinToString(File.pathSeparator) { it.absolutePath }
}
