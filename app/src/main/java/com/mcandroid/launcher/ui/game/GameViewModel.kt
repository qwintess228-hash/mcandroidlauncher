package com.mcandroid.launcher.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcandroid.launcher.LauncherApp
import com.mcandroid.launcher.data.mojang.GamePaths
import com.mcandroid.launcher.data.mojang.VersionProfileParser
import com.mcandroid.launcher.data.runtime.RuntimeInstaller
import com.mcandroid.launcher.domain.ClasspathBuilder
import com.mcandroid.launcher.domain.launch.LaunchArgumentsBuilder
import com.mcandroid.launcher.domain.launch.LaunchSettings
import com.mcandroid.launcher.runtime.GameRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Готовит и запускает игру: профиль с диска -> рантайм (JRE + .so) ->
 * classpath -> аргументы JVM/main -> GameRuntime.startJvm (блокирует
 * IO-поток до выхода из игры).
 *
 * Готовность поверхности: [onSurfaceReady] / [onSurfaceDestroyed] —
 * старт происходит только когда есть И подготовленный план, И окно.
 */
class GameViewModel : ViewModel() {

    private val paths = GamePaths.fromAppContext(LauncherApp.appContext)
    private val runtimeInstaller = RuntimeInstaller.createDefault()

    private val _state = MutableStateFlow<GameUiState>(GameUiState.Idle)
    val state: StateFlow<GameUiState> = _state.asStateFlow()

    private val surfaceReady = MutableStateFlow(false)
    private val startGate = AtomicBoolean(false)
    @Volatile
    private var prepared: PreparedLaunch? = null

    private data class PreparedLaunch(
        val libjvmPath: String,
        val classpath: String,
        val mainClass: String,
        val jvmArgs: Array<String>,
        val gameArgs: Array<String>
    )

    /** Точка входа экрана: начинает подготовку, если не идёт уже. */
    fun startGame(nickname: String, ramMiB: Int, versionId: String) {
        when (_state.value) {
            GameUiState.Idle, is GameUiState.Exited, is GameUiState.Failed -> Unit
            else -> return
        }
        startGate.set(false)
        prepared = null
        _state.value = GameUiState.Preparing

        viewModelScope.launch {
            try {
                val plan = withContext(Dispatchers.IO) {
                    prepare(nickname, ramMiB, versionId)
                }
                prepared = plan
                if (surfaceReady.value) {
                    launchJvm()
                } else {
                    _state.value = GameUiState.WaitingSurface
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                startGate.set(false)
                _state.value = GameUiState.Failed(
                    error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    /** SurfaceView создалась: запоминаем окно и запускаем, если план готов. */
    fun onSurfaceReady() {
        surfaceReady.value = true
        if (prepared != null) {
            launchJvm()
        }
    }

    fun onSurfaceDestroyed() {
        surfaceReady.value = false
        GameRuntime.clearWindow()
    }

    fun onSurfaceError(message: String) {
        startGate.set(false)
        _state.value = GameUiState.Failed(message)
    }

    /** Остановка игры: DestroyJavaVM блокируется до выхода main(). */
    fun stopGame() {
        viewModelScope.launch(Dispatchers.IO) {
            GameRuntime.stopJvm()
        }
    }

    private fun launchJvm() {
        val plan = prepared ?: return
        if (!surfaceReady.value) return
        if (!startGate.compareAndSet(false, true)) return

        _state.value = GameUiState.InGame
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val exitCode = GameRuntime.startJvm(
                    jvmLibPath = plan.libjvmPath,
                    classpath = plan.classpath,
                    mainClass = plan.mainClass,
                    jvmArgs = plan.jvmArgs,
                    gameArgs = plan.gameArgs,
                    windowPtr = GameRuntime.getWindow()
                )
                startGate.set(false)
                _state.value = GameUiState.Exited(exitCode)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                startGate.set(false)
                _state.value = GameUiState.Failed(
                    error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    private suspend fun prepare(nickname: String, ramMiB: Int, versionId: String): PreparedLaunch {
        require(versionId.isNotEmpty()) {
            "Игра не установлена — версия не выбрана"
        }
        val jsonFile = paths.versionJson(versionId)
        require(jsonFile.isFile) {
            "Файлы игры не установлены (нет $versionId.json)"
        }
        val jarFile = paths.versionJar(versionId)
        require(jarFile.isFile) {
            "Клиент $versionId.jar отсутствует — установите файлы игры"
        }

        val profile = VersionProfileParser.parse(jsonFile.readText(Charsets.UTF_8))

        val runtime = runtimeInstaller.ensure(profile.javaVersionMajor ?: DEFAULT_JAVA)

        val classpath = ClasspathBuilder.build(profile, paths)
        require(classpath.isNotEmpty()) { "Пустой classpath" }

        val plan = LaunchArgumentsBuilder.build(
            profile = profile,
            paths = paths,
            settings = LaunchSettings(nickname = nickname, ramMiB = ramMiB),
            classpath = classpath,
            libraryPath = runtime.javaLibraryPath
        )

        return PreparedLaunch(
            libjvmPath = runtime.libjvm.absolutePath,
            classpath = ClasspathBuilder.asString(classpath),
            mainClass = profile.mainClass,
            jvmArgs = plan.jvmArgs.toTypedArray(),
            gameArgs = plan.gameArgs.toTypedArray()
        )
    }

    private companion object {
        const val DEFAULT_JAVA = 17
    }
}
