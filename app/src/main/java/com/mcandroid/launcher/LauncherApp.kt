package com.mcandroid.launcher

import android.app.Application
import android.content.Context

/**
 * Точка входа приложения. Хранит глобальный контекст для нижних слоёв
 * (загрузчик Mojang, Runtime Manager), которым не нужна ссылка на Activity.
 */
class LauncherApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: LauncherApp
            private set

        val appContext: Context
            get() = instance.applicationContext
    }
}
