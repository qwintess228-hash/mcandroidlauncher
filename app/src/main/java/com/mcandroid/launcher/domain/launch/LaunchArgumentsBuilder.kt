package com.mcandroid.launcher.domain.launch

import com.mcandroid.launcher.data.mojang.ArgumentElement
import com.mcandroid.launcher.data.mojang.GamePaths
import com.mcandroid.launcher.data.mojang.LibraryRules
import com.mcandroid.launcher.data.mojang.VersionProfile
import com.mcandroid.launcher.domain.ClasspathBuilder
import java.io.File

/** Настройки запуска, которые задаёт пользователь. */
data class LaunchSettings(
    val nickname: String,
    val ramMiB: Int,
    val accessToken: String = "0"
)

/** Готовые списки аргументов JVM и главного класса. */
data class LaunchPlan(
    val jvmArgs: List<String>,
    val gameArgs: List<String>
)

/**
 * Собирает аргументы запуска по правилам ванильного лаунчера:
 *
 * 1. arguments.jvm / arguments.game из профиля (правила ОС/фич -> условия,
 *    затем подстановка ${placeholder});
 * 2. для старых версий — строка minecraftArguments;
 * 3. лаунчерские добавки: -Xmx из настроек ОЗУ, аргумент log4j,
 *    фолбэк -Djava.library.path;
 * 4. "-cp"/"-classpath" из JSON убираются — classpath передаётся в
 *    [GameRuntime][com.mcandroid.launcher.runtime.GameRuntime].startJvm отдельно.
 *
 * Неизвестный плейсхолдер — ошибка с его именем (не молчим).
 */
object LaunchArgumentsBuilder {

    private val PLACEHOLDER = Regex("""\$\{([A-Za-z0-9_]+)}""")

    fun build(
        profile: VersionProfile,
        paths: GamePaths,
        settings: LaunchSettings,
        classpath: List<File>,
        libraryPath: String,
        features: Map<String, Boolean> = emptyMap()
    ): LaunchPlan {
        require(classpath.isNotEmpty()) { "Пустой classpath для запуска" }

        val uuid = OfflineUuid.generate(settings.nickname)
        val classpathString = ClasspathBuilder.asString(classpath)

        val placeholders = mutableMapOf(
            "version_name" to profile.id,
            "version_type" to profile.type,
            "game_directory" to paths.base.absolutePath,
            "assets_root" to paths.assetsDir.absolutePath,
            "assets_index_name" to (profile.assetIndex?.id ?: profile.assets ?: profile.id),
            "auth_uuid" to uuid,
            "auth_access_token" to settings.accessToken,
            "auth_session" to settings.accessToken,
            "auth_username" to settings.nickname,
            "user_type" to "legacy",
            "clientid" to uuid.replace("-", ""),
            "auth_xuid" to "0",
            "launcher_name" to "McAndroidLauncher",
            "launcher_version" to "0.1.0",
            "classpath" to classpathString,
            "library_directory" to libraryPath,
            "natives_directory" to libraryPath,
            "resolution_width" to "854",
            "resolution_height" to "480"
        )
        profile.logging?.let { logging ->
            placeholders["path"] = paths.logConfig(logging.id).absolutePath
        }

        val jvmArgs = stripClasspathPairs(
            expandAll(profile.jvmArguments, placeholders, features)
        ).toMutableList()
        if (jvmArgs.none { it.startsWith("-Djava.library.path=") }) {
            jvmArgs += "-Djava.library.path=$libraryPath"
        }
        jvmArgs += "-Xmx${settings.ramMiB}m"
        profile.logging?.argument?.let { argument ->
            jvmArgs += expand(argument, placeholders)
        }

        val gameArgs = if (profile.gameArguments.isNotEmpty()) {
            expandAll(profile.gameArguments, placeholders, features)
        } else {
            profile.minecraftArguments?.let { legacy ->
                tokenize(legacy).map { expand(it, placeholders) }
            } ?: emptyList()
        }
        require(gameArgs.isNotEmpty()) {
            "В профиле ${profile.id} нет аргументов игры (arguments.game пусты)"
        }

        assertNoPlaceholders(jvmArgs)
        assertNoPlaceholders(gameArgs)
        return LaunchPlan(jvmArgs = jvmArgs, gameArgs = gameArgs)
    }

    private fun expandAll(
        elements: List<ArgumentElement>,
        placeholders: Map<String, String>,
        features: Map<String, Boolean>
    ): List<String> {
        val result = mutableListOf<String>()
        for (element in elements) {
            when (element) {
                is ArgumentElement.Plain ->
                    result += expand(element.value, placeholders)

                is ArgumentElement.Conditional ->
                    if (LibraryRules.isAllowed(element.rules, features)) {
                        for (value in element.values) {
                            result += expand(value, placeholders)
                        }
                    }
            }
        }
        return result
    }

    private fun expand(template: String, placeholders: Map<String, String>): String =
        PLACEHOLDER.replace(template) { match ->
            val name = match.groupValues[1]
            placeholders[name]
                ?: throw IllegalStateException(
                    "Неизвестный плейсхолдер ${match.value} в аргументе \"$template\""
                )
        }

    /** Убирает "-cp"/"-classpath" вместе со значением (classpath идёт отдельно). */
    private fun stripClasspathPairs(args: List<String>): List<String> {
        val result = mutableListOf<String>()
        var skipNext = false
        for (arg in args) {
            if (skipNext) {
                skipNext = false
                continue
            }
            if (arg == "-cp" || arg == "-classpath") {
                skipNext = true
                continue
            }
            result += arg
        }
        return result
    }

    /** Простой токенайзер legacy-строки: пробелы + поддержка двойных кавычек. */
    private fun tokenize(command: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in command) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch.isWhitespace() && !inQuotes -> {
                    if (current.isNotEmpty()) {
                        result += current.toString()
                        current.setLength(0)
                    }
                }

                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }

    private fun assertNoPlaceholders(args: List<String>) {
        for (arg in args) {
            val match = PLACEHOLDER.find(arg)
            if (match != null) {
                throw IllegalStateException(
                    "Не подставлен плейсхолдер ${match.value} в аргументе \"$arg\""
                )
            }
        }
    }
}
