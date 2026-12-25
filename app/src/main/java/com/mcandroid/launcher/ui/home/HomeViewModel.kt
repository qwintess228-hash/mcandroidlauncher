package com.mcandroid.launcher.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcandroid.launcher.LauncherApp
import com.mcandroid.launcher.NativeBridge
import com.mcandroid.launcher.data.mojang.GameInstaller
import com.mcandroid.launcher.data.mojang.InstallProgress
import com.mcandroid.launcher.data.mojang.VersionCatalog
import com.mcandroid.launcher.data.runtime.RuntimeInstaller
import com.mcandroid.launcher.data.runtime.RuntimeProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel главного экрана: оффлайн-профиль (никнейм, ОЗУ), выбор версии,
 * установка файлов игры и рантайма.
 *
 * Профиль персистентен: nickname / ram_mib / selected_version живут в
 * SharedPreferences "mcandroid" — тот же файл читают MainActivity (запуск)
 * и GameViewModel (старт JVM).
 */
class HomeViewModel : ViewModel() {

    private val installer: GameInstaller = GameInstaller.createDefault()
    private val runtimeInstaller: RuntimeInstaller = RuntimeInstaller.createDefault()
    private val versionCatalog = VersionCatalog.createDefault()

    private val prefs = LauncherApp.appContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        HomeUiState(bridgeVersion = NativeBridge.getBridgeVersion())
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        // Восстановление оффлайн-профиля из SharedPreferences.
        val nickname = prefs.getString(KEY_NICKNAME, DEFAULT_NICKNAME)
            ?.filter { char ->
                char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '_'
            }
            ?.take(NICKNAME_MAX_LENGTH)
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_NICKNAME
        val ram = prefs.getInt(KEY_RAM_MIB, DEFAULT_RAM_MIB)
            .coerceIn(RAM_MIN_MIB, RAM_MAX_MIB)
        val selected = prefs.getString(KEY_SELECTED_VERSION, "").orEmpty()

        _uiState.update {
            it.copy(nickname = nickname, ramMiB = ram, version = it.version.copy(selected = selected))
        }

        viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) { versionCatalog.installed() }
            _uiState.update { state ->
                state.copy(version = state.version.copy(installed = installed))
            }
        }
    }

    /**
     * Никнейм по правилам Minecraft: латиница, цифры, подчёркивание,
     * длина не более [NICKNAME_MAX_LENGTH]. Недопустимые символы отбрасываются.
     */
    fun onNicknameChange(value: String) {
        val sanitized = value.filter { char ->
            char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '_'
        }.take(NICKNAME_MAX_LENGTH)
        _uiState.update { it.copy(nickname = sanitized) }
        prefs.edit().putString(KEY_NICKNAME, sanitized).apply()
    }

    /** Приводит значение к сетке [RAM_STEP_MIB] в диапазоне [RAM_MIN_MIB]..[RAM_MAX_MIB]. */
    fun onRamChange(value: Int) {
        val coerced = value.coerceIn(RAM_MIN_MIB, RAM_MAX_MIB)
        val snapped = ((coerced - RAM_MIN_MIB) / RAM_STEP_MIB) * RAM_STEP_MIB + RAM_MIN_MIB
        _uiState.update { it.copy(ramMiB = snapped) }
        prefs.edit().putInt(KEY_RAM_MIB, snapped).apply()
    }

    /**
     * Выбор версии: "" = latest release. Сохраняет выбор в профиль —
     * установщик и игровой экран читают его отсюда же.
     */
    fun onSelectVersion(versionId: String) {
        _uiState.update { it.copy(version = it.version.copy(selected = versionId)) }
        prefs.edit().putString(KEY_SELECTED_VERSION, versionId).apply()
    }

    /** Открытие диалога выбора: ленивая загрузка каталога из манифеста. */
    fun onVersionPickerOpen() {
        val current = _uiState.value.version
        if (current.pickerLoading || current.pickerLoaded) return

        _uiState.update { it.copy(version = it.version.copy(pickerLoading = true, pickerError = null)) }
        viewModelScope.launch {
            try {
                val manifest = withContext(Dispatchers.IO) { versionCatalog.manifest() }
                _uiState.update { state ->
                    state.copy(
                        version = state.version.copy(
                            available = manifest.versions,
                            pickerLoading = false,
                            pickerError = null,
                            pickerLoaded = true
                        )
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { state ->
                    state.copy(
                        version = state.version.copy(
                            pickerLoading = false,
                            pickerError = error.message ?: error.javaClass.simpleName
                        )
                    )
                }
            }
        }
    }

    /**
     * Установка (или обновление) файлов выбранной версии; при пустом
     * выборе — latest release. По завершении выбор закрепляется за
     * реально установленной версией, список обновляется.
     */
    fun onInstallFiles() {
        val current = _uiState.value.install
        if (current is InstallUiState.Running) return

        val selected = _uiState.value.version.selected.takeIf { it.isNotEmpty() }

        _uiState.update {
            it.copy(install = InstallUiState.Running(InstallUiState.Stage.MANIFEST))
        }

        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    installer.install(versionId = selected) { progress ->
                        val uiState = progress.toUiState()
                        _uiState.update { state -> state.copy(install = uiState) }
                    }
                }
                onInstalled(result.versionId)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        install = InstallUiState.Failed(
                            error.message ?: error.javaClass.simpleName
                        )
                    )
                }
            }
        }
    }

    /** Установка рантайма: native-компоненты + JRE под версию из профиля игры. */
    fun onInstallRuntime() {
        val current = _uiState.value.runtime
        if (current is RuntimeUiState.Running) return

        val requiredJava = (_uiState.value.install as? InstallUiState.Ready)?.javaVersion
            ?: DEFAULT_JAVA_VERSION

        _uiState.update {
            it.copy(runtime = RuntimeUiState.Running(RuntimeUiState.Stage.MANIFEST))
        }

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    runtimeInstaller.ensure(requiredJava) { progress ->
                        val uiState = progress.toUiState()
                        _uiState.update { state -> state.copy(runtime = uiState) }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        runtime = RuntimeUiState.Failed(
                            error.message ?: error.javaClass.simpleName
                        )
                    )
                }
            }
        }
    }

    /** Закрепляет выбор за установленной версией и обновляет список. */
    private fun onInstalled(versionId: String) {
        prefs.edit().putString(KEY_SELECTED_VERSION, versionId).apply()
        _uiState.update { state ->
            state.copy(version = state.version.copy(selected = versionId))
        }
        viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) { versionCatalog.installed() }
            _uiState.update { state ->
                state.copy(version = state.version.copy(installed = installed))
            }
        }
    }

    private fun RuntimeProgress.toUiState(): RuntimeUiState = when (this) {
        is RuntimeProgress.Manifest ->
            RuntimeUiState.Running(RuntimeUiState.Stage.MANIFEST)

        is RuntimeProgress.Downloading ->
            RuntimeUiState.Running(
                RuntimeUiState.Stage.DOWNLOAD,
                componentId = componentId,
                bytesDone = done,
                bytesTotal = total
            )

        is RuntimeProgress.Extracting ->
            RuntimeUiState.Running(
                RuntimeUiState.Stage.EXTRACT,
                componentId = componentId,
                filesExtracted = files
            )

        is RuntimeProgress.Ready ->
            RuntimeUiState.Ready(
                jreId = result.selectedJreId,
                libjvmPath = result.libjvm.absolutePath
            )
    }

    private fun InstallProgress.toUiState(): InstallUiState = when (this) {
        is InstallProgress.Manifest ->
            InstallUiState.Running(InstallUiState.Stage.MANIFEST)

        is InstallProgress.Profile ->
            InstallUiState.Running(InstallUiState.Stage.PROFILE, versionId = versionId)

        is InstallProgress.Client ->
            InstallUiState.Running(
                InstallUiState.Stage.CLIENT,
                bytesDone = done,
                bytesTotal = total
            )

        is InstallProgress.Libraries ->
            InstallUiState.Running(
                InstallUiState.Stage.LIBRARIES,
                itemIndex = index,
                itemCount = total
            )

        is InstallProgress.AssetIndex ->
            InstallUiState.Running(InstallUiState.Stage.ASSET_INDEX)

        is InstallProgress.Assets ->
            InstallUiState.Running(
                InstallUiState.Stage.ASSETS,
                itemIndex = done,
                itemCount = total,
                bytesDone = bytesDone,
                bytesTotal = bytesTotal
            )

        is InstallProgress.Logging ->
            InstallUiState.Running(InstallUiState.Stage.LOGGING)

        is InstallProgress.Finished ->
            InstallUiState.Ready(result.versionId, result.javaVersionMajor)
    }

    companion object {
        const val DEFAULT_NICKNAME = "Player"
        const val DEFAULT_RAM_MIB = 2048

        const val NICKNAME_MAX_LENGTH = 16

        const val RAM_MIN_MIB = 512
        const val RAM_MAX_MIB = 8192
        const val RAM_STEP_MIB = 512

        /** Версия Java по умолчанию, если профиль игры ещё не установлен. */
        const val DEFAULT_JAVA_VERSION = 17

        /** Имя SharedPreferences — общий профиль приложения. */
        const val PREFS_NAME = "mcandroid"
        const val KEY_NICKNAME = "nickname"
        const val KEY_RAM_MIB = "ram_mib"
        const val KEY_SELECTED_VERSION = "selected_version"
    }
}
