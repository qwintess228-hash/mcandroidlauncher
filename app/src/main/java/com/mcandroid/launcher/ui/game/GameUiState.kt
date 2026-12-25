package com.mcandroid.launcher.ui.game

/** Состояние игрового экрана и жизненного цикла запуска. */
sealed interface GameUiState {

    /** Экран открыт, запуск ещё не инициирован. */
    data object Idle : GameUiState

    /** Читаются профиль, ставится рантайм, собираются аргументы. */
    data object Preparing : GameUiState

    /** Всё готово, ждём создание SurfaceView (ANativeWindow). */
    data object WaitingSurface : GameUiState

    /** JVM запущена, игра работает (оверлей управления активен). */
    data object InGame : GameUiState

    /** Игра завершилась, main() вернулся с кодом. */
    data class Exited(val exitCode: Int) : GameUiState

    /** Ошибка подготовки/запуска (файлы не стоят, рантайм недоступен и т.п.). */
    data class Failed(val message: String) : GameUiState
}
