package com.mcandroid.launcher.data.mojang

/**
 * Публичные эндпоинты Mojang для установки файлов игры.
 * Источники: документация Mojang Launcher Meta API.
 */
object MojangEndpoints {

    /** Манифест версий (version_manifest_v2.json): latest + список версий с URL и SHA-1. */
    const val VERSION_MANIFEST =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    /** База объектов ресурсов (assets): <BASE><hash[0:2]>/<hash>. */
    const val RESOURCES_BASE = "https://resources.download.minecraft.net/"

    /** Зеркало Mojang для maven-библиотек (libraries.minecraft.net). */
    const val LIBRARIES_BASE = "https://libraries.minecraft.net/"

    /** Fallback для библиотек, отсутствующих у Mojang (например, часть org.lwjgl). */
    const val MAVEN_CENTRAL_BASE = "https://repo1.maven.org/maven2/"

    const val USER_AGENT = "McAndroidLauncher/0.1"
}
