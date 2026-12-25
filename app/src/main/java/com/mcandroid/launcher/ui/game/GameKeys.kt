package com.mcandroid.launcher.ui.game

/**
 * Коды клавиш/кнопок в нумерации GLFW (контракт шины ввода,
 * см. cpp/mcandroid_input.h) + маппинг Android KeyEvent -> GLFW.
 */
object GameKeys {

    const val KEY_SPACE = 32
    const val KEY_APOSTROPHE = 39
    const val KEY_COMMA = 44
    const val KEY_MINUS = 45
    const val KEY_PERIOD = 46
    const val KEY_SLASH = 47
    const val KEY_0 = 48
    const val KEY_9 = 57
    const val KEY_SEMICOLON = 59
    const val KEY_EQUAL = 61
    const val KEY_A = 65
    const val KEY_D = 68
    const val KEY_E = 69
    const val KEY_S = 83
    const val KEY_W = 87
    const val KEY_Z = 90
    const val KEY_ESCAPE = 256
    const val KEY_ENTER = 257
    const val KEY_TAB = 258
    const val KEY_BACKSPACE = 259
    const val KEY_INSERT = 260
    const val KEY_DELETE = 261
    const val KEY_RIGHT = 262
    const val KEY_LEFT = 263
    const val KEY_DOWN = 264
    const val KEY_UP = 265
    const val KEY_PAGE_UP = 266
    const val KEY_PAGE_DOWN = 267
    const val KEY_HOME = 268
    const val KEY_END = 269
    const val KEY_LEFT_SHIFT = 340
    const val KEY_LEFT_CONTROL = 341
    const val KEY_LEFT_ALT = 342

    const val MOUSE_LEFT = 0
    const val MOUSE_RIGHT = 1
    const val MOUSE_MIDDLE = 2

    /** Маппинг Android KeyEvent.keyCode -> GLFW. null -> событие не пересылается. */
    fun fromAndroidKeyCode(androidKeyCode: Int): Int? = when (androidKeyCode) {
        // Буквы A..Z: KEYCODE_A=29 .. KEYCODE_Z=54
        in 29..54 -> 'A'.code + (androidKeyCode - 29)
        // Цифры0..9: KEYCODE_0=7 .. KEYCODE_9=16
        in 7..16 -> KEY_0 + (androidKeyCode - 7)
        android.view.KeyEvent.KEYCODE_SPACE -> KEY_SPACE
        android.view.KeyEvent.KEYCODE_ENTER,
        android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> KEY_ENTER
        android.view.KeyEvent.KEYCODE_TAB -> KEY_TAB
        android.view.KeyEvent.KEYCODE_DEL -> KEY_BACKSPACE
        android.view.KeyEvent.KEYCODE_FORWARD_DEL -> KEY_DELETE
        android.view.KeyEvent.KEYCODE_ESCAPE,
        android.view.KeyEvent.KEYCODE_BACK -> KEY_ESCAPE
        android.view.KeyEvent.KEYCODE_SHIFT_LEFT,
        android.view.KeyEvent.KEYCODE_SHIFT_RIGHT -> KEY_LEFT_SHIFT
        android.view.KeyEvent.KEYCODE_CTRL_LEFT,
        android.view.KeyEvent.KEYCODE_CTRL_RIGHT -> KEY_LEFT_CONTROL
        android.view.KeyEvent.KEYCODE_ALT_LEFT,
        android.view.KeyEvent.KEYCODE_ALT_RIGHT -> KEY_LEFT_ALT
        android.view.KeyEvent.KEYCODE_DPAD_UP -> KEY_UP
        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> KEY_DOWN
        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> KEY_LEFT
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> KEY_RIGHT
        android.view.KeyEvent.KEYCODE_PAGE_UP -> KEY_PAGE_UP
        android.view.KeyEvent.KEYCODE_PAGE_DOWN -> KEY_PAGE_DOWN
        android.view.KeyEvent.KEYCODE_MOVE_HOME -> KEY_HOME
        android.view.KeyEvent.KEYCODE_MOVE_END -> KEY_END
        android.view.KeyEvent.KEYCODE_INSERT -> KEY_INSERT
        android.view.KeyEvent.KEYCODE_COMMA -> KEY_COMMA
        android.view.KeyEvent.KEYCODE_PERIOD -> KEY_PERIOD
        android.view.KeyEvent.KEYCODE_SLASH -> KEY_SLASH
        android.view.KeyEvent.KEYCODE_SEMICOLON -> KEY_SEMICOLON
        android.view.KeyEvent.KEYCODE_APOSTROPHE -> KEY_APOSTROPHE
        android.view.KeyEvent.KEYCODE_MINUS -> KEY_MINUS
        android.view.KeyEvent.KEYCODE_EQUALS -> KEY_EQUAL
        else -> null
    }
}
