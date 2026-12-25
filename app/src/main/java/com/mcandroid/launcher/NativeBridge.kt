package com.mcandroid.launcher

/**
 * Тонкая Kotlin-обёртка над разделяемой библиотекой libnative-bridge.so.
 *
 * Библиотека загружается один раз при первом обращении к объекту.
 * Если загрузка не удалась (например, на нестандартной прошивке), приложение
 * не падает: версия моста вернётся как "unavailable", а дальнейшие вызовы
 * нативных функций будут защищены флагом [isLoaded].
 */
object NativeBridge {

    val isLoaded: Boolean

    private val loadError: String?

    init {
        val error: String? = try {
            System.loadLibrary("native-bridge")
            null
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
        loadError = error
        isLoaded = error == null
    }

    /** Человекочитаемая причина отказа загрузки .so (null — если всё в порядке). */
    fun describeLoadError(): String = loadError ?: "ok"

    /** Версия нативного моста, например "0.1.0-step1". */
    fun getBridgeVersion(): String =
        if (isLoaded) nativeGetBridgeVersion() else "unavailable"

    private external fun nativeGetBridgeVersion(): String
}
