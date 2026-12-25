package com.mcandroid.launcher.runtime

import android.view.Surface

/**
 * Kotlin-обёртка нативного моста запуска JVM (libnative-bridge.so).
 *
 * [startJvm] блокирует вызывающий поток на всё время работы игры:
 * запускать следует из Dispatchers.IO. После возврата VM уничтожена,
 * ресурсы (dlopen-хэндл) освобождены.
 *
 * Коды возврата [startJvm] / [stopJvm]:
 *  0  — успех (игра запустилась и завершилась штатно / уже остановлена);
 * -1  — JVM уже запущена;
 * -2  — dlopen libjvm.so не удался;
 * -3  — символ JNI_CreateJavaVM не найден;
 * -4  — JNI_CreateJavaVM вернул ошибку;
 * -5  — главный класс или main() не найдены;
 * -6  — main() завершился исключением;
 * -7  — некорректные аргументы (пустой путь к JVM и т.п.).
 */
object GameRuntime {

    init {
        System.loadLibrary("native-bridge")
    }

    /**
     * Запускает JVM и вызывает main([String]) класса [mainClass].
     *
     * @param jvmLibPath абсолютный путь к файлу libjvm.so
     * @param classpath  classpath через File.pathSeparator
     * @param mainClass  точка входа, например "net.minecraft.client.main.Main"
     * @param jvmArgs    опции JVM (-Xmx, -Djava.library.path, ...)
     * @param gameArgs   аргументы main()
     * @param windowPtr  ANativeWindow* (0 — окна ещё нет)
     */
    external fun startJvm(
        jvmLibPath: String,
        classpath: String,
        mainClass: String,
        jvmArgs: Array<String>,
        gameArgs: Array<String>,
        windowPtr: Long
    ): Int

    /** Останавливает VM (блокируется до завершения не-демон-потоков игры). */
    external fun stopJvm(): Int

    /** Передать/заменить ANativeWindow* (владеет ссылкой до [clearWindow]). */
    external fun setWindow(windowPtr: Long)

    /** Освободить сохранённый ANativeWindow*. */
    external fun clearWindow()

    /** Текущий ANativeWindow* (0 — окна нет). */
    external fun getWindow(): Long

    /** Человекочитаемая причина последней ошибки нативного моста. */
    external fun getLastError(): String

    /**
     * Создаёт ANativeWindow из [surface], принимает его во владение
     * (кладёт в мост) и возвращает указатель.0 — ошибка ([getLastError]).
     */
    external fun attachSurface(surface: Surface): Long

    /* -------- шина ввода: события оверлея/клавиатуры -> mcandroid_input_poll -------- */

    /**
     * true, когда игровой экран активен и события физической клавиатуры
     * должны уходить в игру (управляется GameScreen).
     */
    @Volatile
    var inputEnabled: Boolean = false

    /** GLFW-совместимый код клавиши нажата. */
    external fun onKeyDown(keyCode: Int)

    /** GLFW-совместимый код клавиши отпущена. */
    external fun onKeyUp(keyCode: Int)

    /** Unicode-символ (ввод текста в чате). */
    external fun onChar(code: Int)

    /** Относительное движение мыши (пиксели drag-жеста). */
    external fun onMouseMove(dx: Float, dy: Float)

    /** Кнопка мыши:0=LMB,1=RMB,2=MMB; [pressed] — состояние. */
    external fun onMouseButton(button: Int, pressed: Boolean)

    /** Кручение колеса мыши. */
    external fun onScroll(dx: Float, dy: Float)
}
