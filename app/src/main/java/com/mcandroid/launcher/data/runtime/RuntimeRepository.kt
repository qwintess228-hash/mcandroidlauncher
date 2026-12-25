package com.mcandroid.launcher.data.runtime

/**
 * Удалённый репозиторий рантаймов. Ожидаемая раскладка:
 *
 * ```
 * <baseUrl>/runtimes.json                       — манифест компонентов
 * <baseUrl>/jre/jre-8-aarch64.tar.gz            — AArch64 JRE (Bionic/Android)
 * <baseUrl>/jre/jre-17-aarch64.tar.gz
 * <baseUrl>/jre/jre-21-aarch64.tar.gz
 * <baseUrl>/native/lwjgl3-android.tar.gz        — liblwjgl*.so
 * <baseUrl>/native/gl4es.tar.gz                 — libGL.so (gl4es)
 * <baseUrl>/native/angle.tar.gz                 — libEGL.so, libGLESv2.so
 * ```
 *
 * Каждый файл в `runtimes.json` обязан иметь SHA-1 — он проверяется
 * перед распаковкой. [DEFAULT_BASE_URL] замените на адрес своего
 * репозитория (GitHub Releases / Raw / свой S3).
 */
class RuntimeRepository(baseUrl: String = DEFAULT_BASE_URL) {

    val baseUrl: String = baseUrl.trimEnd('/')

    val manifestUrl: String get() = "$baseUrl/runtimes.json"

    fun fileUrl(relativePath: String): String =
        "$baseUrl/" + relativePath.trimStart('/')

    companion object {
        const val DEFAULT_BASE_URL =
            "https://raw.githubusercontent.com/mcandroid-launcher/runtime-artifacts/main"
    }
}
