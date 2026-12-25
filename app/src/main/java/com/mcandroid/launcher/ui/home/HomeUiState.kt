package com.mcandroid.launcher.ui.home

import com.mcandroid.launcher.data.mojang.InstalledVersion
import com.mcandroid.launcher.data.mojang.ManifestVersion

/**
 * Неизменяемое состояние главного экрана.
 * [bridgeVersion] заполняется из нативного моста при создании ViewModel.
 */
data class HomeUiState(
    val nickname: String = HomeViewModel.DEFAULT_NICKNAME,
    val ramMiB: Int = HomeViewModel.DEFAULT_RAM_MIB,
    val bridgeVersion: String = "",
    val version: VersionUiState = VersionUiState(),
    val install: InstallUiState = InstallUiState.Idle,
    val runtime: RuntimeUiState = RuntimeUiState.Idle
)

/** Секция выбора версии игры. */
data class VersionUiState(
    /** Выбранная версия; "" — latest release (значение по умолчанию). */
    val selected: String = "",
    /** Установленные версии из filesDir. */
    val installed: List<InstalledVersion> = emptyList(),
    /** Версии из манифеста Mojang (загружаются при открытии списка). */
    val available: List<ManifestVersion> = emptyList(),
    /** Идёт загрузка манифеста для списка. */
    val pickerLoading: Boolean = false,
    /** Ошибка загрузки списка (показывается в диалоге). */
    val pickerError: String? = null,
    /** Манифест уже запрашивался в этой сессии. */
    val pickerLoaded: Boolean = false
) {
    /** Установлена ли выбранная версия ("" — судится по последней установке). */
    fun isSelectedInstalled(): Boolean {
        if (selected.isEmpty()) return installed.any { it.hasJar }
        return installed.any { it.id == selected && it.hasJar }
    }
}

/** Состояние установки рантайма (JRE + нативные библиотеки). */
sealed interface RuntimeUiState {

    data object Idle : RuntimeUiState

    data class Running(
        val stage: Stage,
        val componentId: String = "",
        val bytesDone: Long = 0L,
        val bytesTotal: Long = 0L,
        val filesExtracted: Int = 0
    ) : RuntimeUiState {
        val fraction: Float?
            get() = if (stage == Stage.DOWNLOAD && bytesTotal > 0) {
                (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data class Ready(val jreId: String, val libjvmPath: String) : RuntimeUiState

    data class Failed(val message: String) : RuntimeUiState

    enum class Stage { MANIFEST, DOWNLOAD, EXTRACT }
}

/** Состояние установки файлов игры — только данные, строки форматирует Compose. */
sealed interface InstallUiState {

    data object Idle : InstallUiState

    data class Running(
        val stage: Stage,
        val versionId: String = "",
        val itemIndex: Int = 0,
        val itemCount: Int = 0,
        val bytesDone: Long = 0L,
        val bytesTotal: Long = 0L
    ) : InstallUiState {
        /** Доля прогресса для линейного индикатора или null (неизвестно). */
        val fraction: Float?
            get() = when (stage) {
                Stage.CLIENT, Stage.ASSETS ->
                    if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else null

                Stage.LIBRARIES ->
                    if (itemCount > 0) itemIndex.toFloat() / itemCount else null

                else -> null
            }
    }

    data class Ready(val versionId: String, val javaVersion: Int?) : InstallUiState

    data class Failed(val message: String) : InstallUiState

    enum class Stage {
        MANIFEST,
        PROFILE,
        CLIENT,
        LIBRARIES,
        ASSET_INDEX,
        ASSETS,
        LOGGING
    }
}
