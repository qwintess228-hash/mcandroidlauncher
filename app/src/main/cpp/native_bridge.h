#ifndef MCANDROID_NATIVE_BRIDGE_H
#define MCANDROID_NATIVE_BRIDGE_H

#include <jni.h>

namespace mcandroid {

/** Версия нативного моста. */
constexpr const char* kBridgeVersion = "0.2.0-step2";

}  // namespace mcandroid

extern "C" JNIEXPORT jstring JNICALL
Java_com_mcandroid_launcher_NativeBridge_nativeGetBridgeVersion(JNIEnv* env, jobject thiz);

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved);

/*
 * Коды возврата startJvm / stopJvm:
 *  0 — успех (игра завершилась штатно / VM уже остановлена);
 * -1 — JVM уже запущена;
 * -2 — dlopen(libjvm.so) не удался;
 * -3 — символ JNI_CreateJavaVM не найден;
 * -4 — JNI_CreateJavaVM завершился ошибкой;
 * -5 — главный класс или main() не найдены;
 * -6 — main() завершился исключением;
 * -7 — некорректные аргументы.
 */
extern "C" JNIEXPORT jint JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_startJvm(
    JNIEnv* env,
    jobject thiz,
    jstring jvmLibPath,
    jstring classpath,
    jstring mainClass,
    jobjectArray jvmArgs,
    jobjectArray gameArgs,
    jlong windowPtr);

extern "C" JNIEXPORT jint JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_stopJvm(JNIEnv* env, jobject thiz);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_setWindow(JNIEnv* env, jobject thiz, jlong windowPtr);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_clearWindow(JNIEnv* env, jobject thiz);

extern "C" JNIEXPORT jlong JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_getWindow(JNIEnv* env, jobject thiz);

extern "C" JNIEXPORT jstring JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_getLastError(JNIEnv* env, jobject thiz);

/* Создаёт ANativeWindow из android.view.Surface и принимает его во владение. */
extern "C" JNIEXPORT jlong JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_attachSurface(
    JNIEnv* env, jobject thiz, jobject surface);

/* Очередь ввода: события оверлея/клавиатуры уходят в mcandroid_input_poll. */
extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onKeyDown(JNIEnv* env, jobject thiz, jint keyCode);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onKeyUp(JNIEnv* env, jobject thiz, jint keyCode);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onChar(JNIEnv* env, jobject thiz, jint code);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onMouseMove(
    JNIEnv* env, jobject thiz, jfloat dx, jfloat dy);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onMouseButton(
    JNIEnv* env, jobject thiz, jint button, jboolean pressed);

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onScroll(
    JNIEnv* env, jobject thiz, jfloat dx, jfloat dy);

#endif  // MCANDROID_NATIVE_BRIDGE_H
