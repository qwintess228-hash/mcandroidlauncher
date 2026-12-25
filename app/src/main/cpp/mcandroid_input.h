#ifndef MCANDROID_INPUT_H
#define MCANDROID_INPUT_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/*
 * Контракт шины ввода McAndroid.
 *
 * Источник событий: оверлей управления / физическая клавиатура (Kotlin ->
 * JNI -> очередь в libnative-bridge.so). Потребитель: нативный бэкенд LWJGL
 * (из репозитория рантаймов), который линкуется с этим заголовком и вызывает
 * mcandroid_input_poll() из своего цикла обработки ввода.
 *
 * Коды клавиш и кнопок мыши совместимы с GLFW (GLFW_KEY_W=87,
 * GLFW_KEY_ESCAPE=256, GLFW_MOUSE_BUTTON_LEFT=0 и т.д.).
 */

enum mcandroid_input_type {
    MCANDROID_INPUT_KEY_DOWN = 1,
    MCANDROID_INPUT_KEY_UP = 2,
    MCANDROID_INPUT_CHAR = 3,
    MCANDROID_INPUT_MOUSE_MOVE = 4,
    MCANDROID_INPUT_MOUSE_BUTTON = 5,
    MCANDROID_INPUT_SCROLL = 6
};

typedef struct mcandroid_input_event {
    int32_t type; /* mcandroid_input_type */
    int32_t a;    /* key/char/button code; для MOUSE_BUTTON: кнопка */
    int32_t b;    /* для MOUSE_BUTTON:1=нажата,0=отпущена; иначе0 */
    float c;      /* MOUSE_MOVE/SCROLL: dx */
    float d;      /* MOUSE_MOVE/SCROLL: dy */
} mcandroid_input_event;

/*
 * Извлекает до [cap] событий из очереди (FIFO, от старых к новым).
 * Возвращает число извлечённых событий (0, если очередь пуста).
 * Потокобезопасно. Кольцевой буфер на1024 события: при переполнении
 * старые события вытесняются.
 */
int32_t mcandroid_input_poll(mcandroid_input_event* out, int32_t cap);

#ifdef __cplusplus
}
#endif

#endif /* MCANDROID_INPUT_H */
