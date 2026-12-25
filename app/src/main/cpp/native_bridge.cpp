#include "native_bridge.h"
#include "mcandroid_input.h"

#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#define LOG_TAG "McNativeBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using CreateJavaVMFn = jint (*)(JavaVM**, void**, JavaVMInitArgs*);

std::mutex g_vm_mutex;
std::mutex g_window_mutex;
std::mutex g_error_mutex;

JavaVM* g_vm = nullptr;
void* g_jvm_handle = nullptr;
ANativeWindow* g_window = nullptr;
std::string g_last_error;
/** true, пока startJvm внутри main(): stopJvm ждёт завершения игры. */
std::atomic<bool> g_main_active{false};

/* ---------------------------- шина ввода ---------------------------- */

constexpr size_t kInputCapacity = 1024;
std::mutex g_input_mutex;
std::array<mcandroid_input_event, kInputCapacity> g_input_queue{};
size_t g_input_head = 0;   // индекс следующей записи
size_t g_input_count = 0;  // число валидных событий в буфере

void pushInput(mcandroid_input_event event) {
    std::lock_guard<std::mutex> lock(g_input_mutex);
    g_input_queue[g_input_head] = event;
    g_input_head = (g_input_head + 1) % kInputCapacity;
    if (g_input_count < kInputCapacity) {
        ++g_input_count;
    }
    // при переполнении самое старое событие уже вытеснено (head-сдвиг)
}

void pushKey(int32_t type, int32_t keyCode) {
    mcandroid_input_event event{};
    event.type = type;
    event.a = keyCode;
    pushInput(event);
}

void setError(std::string message) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    g_last_error = std::move(message);
}

void logError(const std::string& message) {
    LOGE("%s", message.c_str());
}

std::string takeError(const std::string& prefix) {
    std::string detail;
    {
        std::lock_guard<std::mutex> lock(g_error_mutex);
        detail = g_last_error;
    }
    if (!detail.empty()) {
        return prefix + ": " + detail;
    }
    return prefix;
}

std::string jstringToStd(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::vector<std::string> stringArrayToStd(JNIEnv* env, jobjectArray array) {
    std::vector<std::string> result;
    if (array == nullptr) return result;
    const jsize length = env->GetArrayLength(array);
    result.reserve(static_cast<size_t>(length));
    for (jsize i = 0; i < length; ++i) {
        auto element = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        result.push_back(jstringToStd(env, element));
        env->DeleteLocalRef(element);
    }
    return result;
}

/** Снимает текущее Java-исключение в читаемую строку и очищает флаг. */
std::string describeAndClearException(JNIEnv* env) {
    if (!env->ExceptionCheck()) return {};
    jthrowable throwable = env->ExceptionOccurred();
    env->ExceptionClear();
    if (throwable == nullptr) return "неизвестное исключение";
    std::string text = "исключение без описания";
    jclass objectClass = env->GetObjectClass(throwable);
    if (objectClass != nullptr) {
        jmethodID toString = env->GetMethodID(objectClass, "toString", "()Ljava/lang/String;");
        if (toString != nullptr) {
            auto message = static_cast<jstring>(env->CallObjectMethod(throwable, toString));
            if (!env->ExceptionCheck() && message != nullptr) {
                text = jstringToStd(env, message);
                env->DeleteLocalRef(message);
            } else {
                env->ExceptionClear();
            }
        } else {
            env->ExceptionClear();
        }
        env->DeleteLocalRef(objectClass);
    }
    env->DeleteLocalRef(throwable);
    return text;
}

void acquireWindowLocked(JNIEnv* env, jlong windowPtr) {
    auto* incoming = reinterpret_cast<ANativeWindow*>(static_cast<uintptr_t>(windowPtr));
    std::lock_guard<std::mutex> lock(g_window_mutex);
    if (g_window != nullptr && g_window != incoming) {
        ANativeWindow_release(g_window);
    }
    if (incoming != nullptr && g_window != incoming) {
        ANativeWindow_acquire(incoming);
    }
    g_window = incoming;
}

void releaseWindowLocked() {
    std::lock_guard<std::mutex> lock(g_window_mutex);
    if (g_window != nullptr) {
        ANativeWindow_release(g_window);
        g_window = nullptr;
    }
}

jlong currentWindow() {
    std::lock_guard<std::mutex> lock(g_window_mutex);
    return reinterpret_cast<jlong>(g_window);
}

/**
 * Полная очистка после остановки VM: уничтожает VM (если этот поток её "заявил"),
 * освобождает dlopen-хэндл. Возвращает true, если очистку выполнил этот вызов.
 */
bool destroyVmAndUnload(JavaVM* vm) {
    bool claimed = false;
    {
        std::lock_guard<std::mutex> lock(g_vm_mutex);
        if (g_vm == vm && vm != nullptr) {
            g_vm = nullptr;
            claimed = true;
        }
    }
    if (!claimed) return false;

    const jint destroyResult = vm->DestroyJavaVM();
    LOGI("DestroyJavaVM завершён с кодом %d", static_cast<int>(destroyResult));

    std::lock_guard<std::mutex> lock(g_vm_mutex);
    if (g_jvm_handle != nullptr) {
        dlclose(g_jvm_handle);
        g_jvm_handle = nullptr;
    }
    return true;
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_mcandroid_launcher_NativeBridge_nativeGetBridgeVersion(
        JNIEnv* env,
        jobject /* thiz */) {
    return env->NewStringUTF(mcandroid::kBridgeVersion);
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /* reserved */) {
    JNIEnv* env = nullptr;
    const jint getEnvResult = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (getEnvResult != JNI_OK || env == nullptr) {
        LOGE("JNI_OnLoad: не удалось получить JNIEnv (код %d)", static_cast<int>(getEnvResult));
        return JNI_ERR;
    }

#if defined(__aarch64__)
    LOGI("Нативный мост загружен (arm64-v8a), версия %s", mcandroid::kBridgeVersion);
#else
    LOGI("Нативный мост загружен (ABI не arm64!), версия %s", mcandroid::kBridgeVersion);
#endif

    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_startJvm(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jvmLibPath,
        jstring classpath,
        jstring mainClass,
        jobjectArray jvmArgs,
        jobjectArray gameArgs,
        jlong windowPtr) {

    const std::string libPath = jstringToStd(env, jvmLibPath);
    const std::string mainClassName = jstringToStd(env, mainClass);
    if (libPath.empty() || mainClassName.empty()) {
        setError("не задан путь к libjvm.so или главный класс");
        logError(takeError("startJvm"));
        return -7;
    }

    JavaVM* vm = nullptr;
    JNIEnv* mainEnv = nullptr;
    void* handle = nullptr;

    {
        std::lock_guard<std::mutex> lock(g_vm_mutex);
        if (g_vm != nullptr) {
            setError("JVM уже запущена");
            logError("startJvm: JVM уже запущена");
            return -1;
        }

        handle = dlopen(libPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
        if (handle == nullptr) {
            const char* dlerr = dlerror();
            setError(std::string("dlopen не удался: ") + (dlerr != nullptr ? dlerr : libPath));
            logError(takeError("startJvm"));
            return -2;
        }

        auto createJavaVm = reinterpret_cast<CreateJavaVMFn>(
            dlsym(handle, "JNI_CreateJavaVM"));
        if (createJavaVm == nullptr) {
            const char* dlerr = dlerror();
            setError(std::string("JNI_CreateJavaVM не найден: ") +
                     (dlerr != nullptr ? dlerr : "нет символа"));
            dlclose(handle);
            logError(takeError("startJvm"));
            return -3;
        }

        const std::string classpathValue = jstringToStd(env, classpath);
        const auto rawJvmArgs = stringArrayToStd(env, jvmArgs);

        std::vector<std::string> optionStrings;
        optionStrings.reserve(rawJvmArgs.size() + 2);

        bool hasClasspath = false;
        for (const auto& arg : rawJvmArgs) {
            if (arg.rfind("-Djava.class.path=", 0) == 0) {
                hasClasspath = true;
            }
            optionStrings.push_back(arg);
        }
        if (!classpathValue.empty() && !hasClasspath) {
            optionStrings.push_back("-Djava.class.path=" + classpathValue);
        }

        jlong effectiveWindow = windowPtr;
        if (effectiveWindow == 0) {
            effectiveWindow = currentWindow();
        }
        if (effectiveWindow != 0) {
            optionStrings.push_back(
                "-Dmcandroid.window.ptr=" + std::to_string(effectiveWindow));
        }

        // Буферы живут до конца функции: JVM копирует optionString при создании.
        std::vector<std::vector<char>> optionBuffers;
        optionBuffers.reserve(optionStrings.size());
        for (const auto& value : optionStrings) {
            optionBuffers.emplace_back(value.begin(), value.end());
            optionBuffers.back().push_back('\0');
        }

        std::vector<JavaVMOption> options(optionBuffers.size());
        for (size_t i = 0; i < optionBuffers.size(); ++i) {
            options[i].optionString = optionBuffers[i].data();
            options[i].extraInfo = nullptr;
        }

        JavaVMInitArgs initArgs{};
        // NDK не определяет JNI_VERSION_1_8;1.6 поддерживают все JRE (8/17/21).
        initArgs.version = JNI_VERSION_1_6;
        initArgs.nOptions = static_cast<jint>(options.size());
        initArgs.options = options.data();
        initArgs.ignoreUnrecognized = JNI_TRUE;

        const jint createResult = createJavaVm(&vm, reinterpret_cast<void**>(&mainEnv), &initArgs);

        if (createResult != JNI_OK || vm == nullptr || mainEnv == nullptr) {
            setError("JNI_CreateJavaVM вернул код " + std::to_string(createResult));
            dlclose(handle);
            vm = nullptr;
            logError(takeError("startJvm"));
            return -4;
        }

        g_vm = vm;
        g_jvm_handle = handle;
        if (windowPtr != 0) {
            acquireWindowLocked(env, windowPtr);
        }
    }

    LOGI("JVM создана, запуск класса %s", mainClassName.c_str());

    // Точка невозврата: дальше — поиск main и его вызов.
    std::string mainClassNamePath = mainClassName;
    for (auto& ch : mainClassNamePath) {
        if (ch == '.') ch = '/';
    }

    jint result = 0;
    std::string errorText;

    mainEnv->PushLocalFrame(32);

    jclass mainClassRef = mainEnv->FindClass(mainClassNamePath.c_str());
    if (mainClassRef == nullptr) {
        errorText = "главный класс не найден: " + mainClassName +
                    " (" + describeAndClearException(mainEnv) + ")";
        result = -5;
    } else {
        jmethodID mainMethod =
            mainEnv->GetStaticMethodID(mainClassRef, "main", "([Ljava/lang/String;)V");
        if (mainMethod == nullptr) {
            errorText = "static void main(String[]) не найден в " + mainClassName +
                        " (" + describeAndClearException(mainEnv) + ")";
            result = -5;
        } else {
            const auto rawGameArgs = stringArrayToStd(mainEnv, gameArgs);
            jclass stringClass = mainEnv->FindClass("java/lang/String");
            jobjectArray argsArray = mainEnv->NewObjectArray(
                static_cast<jsize>(rawGameArgs.size()), stringClass, nullptr);
            if (stringClass != nullptr) {
                mainEnv->DeleteLocalRef(stringClass);
            }
            for (size_t i = 0; i < rawGameArgs.size(); ++i) {
                jstring arg = mainEnv->NewStringUTF(rawGameArgs[i].c_str());
                mainEnv->SetObjectArrayElement(argsArray, static_cast<jsize>(i), arg);
                mainEnv->DeleteLocalRef(arg);
            }

            g_main_active.store(true);
            LOGI("Вызов main(%zu арг.)...", rawGameArgs.size());
            mainEnv->CallStaticVoidMethod(mainClassRef, mainMethod, argsArray);
            const std::string exceptionText = describeAndClearException(mainEnv);
            g_main_active.store(false);

            if (!exceptionText.empty()) {
                errorText = "main() завершился исключением: " + exceptionText;
                result = -6;
                LOGE("%s", errorText.c_str());
            } else {
                LOGI("main() вернулся, игра завершена");
            }

            if (argsArray != nullptr) {
                mainEnv->DeleteLocalRef(argsArray);
            }
        }
        mainEnv->DeleteLocalRef(mainClassRef);
    }

    mainEnv->PopLocalFrame(nullptr);

    if (result != 0) {
        setError(errorText);
        destroyVmAndUnload(vm);
        return result;
    }

    // Штатное завершение: освобождаем VM здесь, если stopJvm не успел раньше.
    destroyVmAndUnload(vm);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_stopJvm(JNIEnv* /* env */, jobject /* thiz */) {
    std::unique_lock<std::mutex> lock(g_vm_mutex);
    if (g_vm == nullptr) {
        return 1;
    }

    // Пока main() активен — ждём его завершения, не удерживая мьютекс.
    while (g_main_active.load()) {
        lock.unlock();
        std::this_thread::sleep_for(std::chrono::milliseconds(50));
        lock.lock();
        if (g_vm == nullptr) {
            return 1;
        }
    }

    JavaVM* vm = g_vm;
    g_vm = nullptr;

    lock.unlock();
    const jint destroyResult = vm->DestroyJavaVM();
    LOGI("stopJvm: DestroyJavaVM = %d", static_cast<int>(destroyResult));

    lock.lock();
    if (g_jvm_handle != nullptr) {
        dlclose(g_jvm_handle);
        g_jvm_handle = nullptr;
    }
    releaseWindowLocked();
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_setWindow(
        JNIEnv* env,
        jobject /* thiz */,
        jlong windowPtr) {
    acquireWindowLocked(env, windowPtr);
    LOGI("ANativeWindow сохранён: %p", reinterpret_cast<void*>(static_cast<uintptr_t>(windowPtr)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_clearWindow(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    releaseWindowLocked();
    LOGI("ANativeWindow освобождён");
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_getWindow(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    return currentWindow();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_getLastError(
        JNIEnv* env,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    return env->NewStringUTF(g_last_error.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_attachSurface(
        JNIEnv* env,
        jobject /* thiz */,
        jobject surface) {
    if (surface == nullptr) {
        setError("attachSurface: surface = null");
        return 0;
    }
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window == nullptr) {
        setError("attachSurface: ANativeWindow_fromSurface вернул null");
        logError(takeError("attachSurface"));
        return 0;
    }
    {
        // Ссылка от ANativeWindow_fromSurface становится нашей: старое окно
        // освобождаем, новое кладём в g_window без двойного acquire.
        std::lock_guard<std::mutex> lock(g_window_mutex);
        if (g_window != nullptr && g_window != window) {
            ANativeWindow_release(g_window);
        }
        g_window = window;
    }
    LOGI("ANativeWindow из Surface создан: %p", window);
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(window));
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onKeyDown(
        JNIEnv* /* env */, jobject /* thiz */, jint keyCode) {
    pushKey(MCANDROID_INPUT_KEY_DOWN, keyCode);
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onKeyUp(
        JNIEnv* /* env */, jobject /* thiz */, jint keyCode) {
    pushKey(MCANDROID_INPUT_KEY_UP, keyCode);
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onChar(
        JNIEnv* /* env */, jobject /* thiz */, jint code) {
    pushKey(MCANDROID_INPUT_CHAR, code);
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onMouseMove(
        JNIEnv* /* env */, jobject /* thiz */, jfloat dx, jfloat dy) {
    mcandroid_input_event event{};
    event.type = MCANDROID_INPUT_MOUSE_MOVE;
    event.c = dx;
    event.d = dy;
    pushInput(event);
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onMouseButton(
        JNIEnv* /* env */, jobject /* thiz */, jint button, jboolean pressed) {
    mcandroid_input_event event{};
    event.type = MCANDROID_INPUT_MOUSE_BUTTON;
    event.a = button;
    event.b = pressed == JNI_TRUE ? 1 : 0;
    pushInput(event);
}

extern "C" JNIEXPORT void JNICALL
Java_com_mcandroid_launcher_runtime_GameRuntime_onScroll(
        JNIEnv* /* env */, jobject /* thiz */, jfloat dx, jfloat dy) {
    mcandroid_input_event event{};
    event.type = MCANDROID_INPUT_SCROLL;
    event.c = dx;
    event.d = dy;
    pushInput(event);
}

extern "C" __attribute__((visibility("default"))) int32_t mcandroid_input_poll(
        mcandroid_input_event* out,
        int32_t cap) {
    if (out == nullptr || cap <= 0) return 0;
    std::lock_guard<std::mutex> lock(g_input_mutex);
    if (g_input_count == 0) return 0;
    const size_t toRead = static_cast<size_t>(
        std::min<int64_t>(cap, static_cast<int64_t>(g_input_count)));
    const size_t oldest = (g_input_head + kInputCapacity - g_input_count) % kInputCapacity;
    for (size_t i = 0; i < toRead; ++i) {
        out[i] = g_input_queue[(oldest + i) % kInputCapacity];
    }
    g_input_count -= toRead;
    return static_cast<int32_t>(toRead);
}
