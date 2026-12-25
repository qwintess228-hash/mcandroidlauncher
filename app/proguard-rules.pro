# Нативный мост: JNI-методы вызываются по именам из Kotlin-объектов
# NativeBridge и GameRuntime. Без этих правил R8 переименует классы
# и native-методы при сборке release, и JNI-ссылки сломаются.
-keep class com.mcandroid.launcher.NativeBridge { *; }
-keep class com.mcandroid.launcher.runtime.GameRuntime { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Application-класс ссылается из манифеста (AGP добавляет keep автоматически,
# правило ниже страхует при переносе пакета).
-keep public class com.mcandroid.launcher.LauncherApp { public <init>(); }

# Необязательные кодировщики commons-compress (xz/zstd) — в проекте не используются,
# но R8 может запросить их предупреждения при анализе.
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**

# Игровой экран (оверлей джойстика/кнопок): составные лямбды Compose
-keep class com.mcandroid.launcher.ui.game.** { *; }
