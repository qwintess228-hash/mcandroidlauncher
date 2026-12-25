package com.mcandroid.launcher.ui.game

import android.content.Context
import android.view.KeyEvent as AndroidKeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mcandroid.launcher.runtime.GameRuntime
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Игровой экран: SurfaceView (ANativeWindow для LWJGL/OpenGL) + оверлей
 * управления — виртуальный джойстик (WASD), look-зона (мышь), кнопки
 * LMB/RMB/Пробел/Shift/E/Esc и обработка физической клавиатуры.
 *
 * Все события уходят в GameRuntime -> шину mcandroid_input (коды GLFW).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GameScreen(
    nickname: String,
    onExit: () -> Unit,
    viewModel: GameViewModel = viewModel()
) {
    val state by viewModel.state.collectAsState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("mcandroid", Context.MODE_PRIVATE)
    }

    // Активные удерживаемые клавиши оверлея (для сброса при выходе из игры)
    val heldKeys = remember { mutableSetOf<Int>() }
    var shiftLocked by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val versionId = prefs.getString("selected_version", "") ?: ""
        val ramMiB = prefs.getInt("ram_mib", 1024)
        viewModel.startGame(nickname = nickname, ramMiB = ramMiB, versionId = versionId)
    }

    // Ввод играющему — только в состоянии InGame
    LaunchedEffect(state) {
        GameRuntime.inputEnabled = state is GameUiState.InGame
        if (state !is GameUiState.InGame) {
            for (code in heldKeys) GameRuntime.onKeyUp(code)
            heldKeys.clear()
            shiftLocked = false
        } else {
            focusManager.clearFocus()
            focusRequester.requestFocus()
        }
    }

    var showStopDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = state is GameUiState.InGame || state is GameUiState.Preparing || state is GameUiState.WaitingSurface) {
        if (state is GameUiState.InGame) {
            showStopDialog = true
        } else {
            onExit()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onKeyEvent { event ->
                handlePhysicalKey(event, state) { showStopDialog = true }
            }
            .focusRequester(focusRequester)
            .focusable()
    ) {
        // ---- поверхность игры (видна после готовности плана) ----
        if (state is GameUiState.WaitingSurface || state is GameUiState.InGame) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                val window = GameRuntime.attachSurface(holder.surface)
                                if (window == 0L) {
                                    viewModel.onSurfaceError(
                                        GameRuntime.getLastError()
                                            .ifEmpty { "Не удалось создать окно Surface" }
                                    )
                                } else {
                                    viewModel.onSurfaceReady()
                                }
                            }

                            override fun surfaceChanged(
                                holder: SurfaceHolder,
                                format: Int,
                                width: Int,
                                height: Int
                            ) = Unit

                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                viewModel.onSurfaceDestroyed()
                            }
                        })
                    }
                }
            )
        }

        when (val current = state) {
            GameUiState.Idle, GameUiState.Preparing -> CenteredStatus(
                title = "Подготовка запуска…",
                subtitle = "Профиль, рантайм и аргументы",
                showBack = true,
                onBack = onExit
            )

            GameUiState.WaitingSurface -> CenteredStatus(
                title = "Запуск игры…",
                subtitle = "Ожидание окна Surface",
                showBack = true,
                onBack = onExit
            )

            GameUiState.InGame -> {
                GameOverlay(
                    nickname = nickname,
                    heldKeys = heldKeys,
                    shiftLocked = shiftLocked,
                    onShiftToggle = { locked ->
                        shiftLocked = locked
                        val code = GameKeys.KEY_LEFT_SHIFT
                        if (locked) {
                            if (heldKeys.add(code)) GameRuntime.onKeyDown(code)
                        } else {
                            if (heldKeys.remove(code)) GameRuntime.onKeyUp(code)
                        }
                    },
                    onOpenStopDialog = { showStopDialog = true }
                )
            }

            is GameUiState.Exited -> EndOverlay(
                title = "Игра завершена",
                subtitle = "Код выхода: ${current.exitCode}",
                onExit = onExit
            )

            is GameUiState.Failed -> EndOverlay(
                title = "Не удалось запустить",
                subtitle = current.message,
                onExit = onExit
            )
        }
    }

    if (showStopDialog) {
        AlertDialog(
            onDismissRequest = { showStopDialog = false },
            title = { Text("Остановить игру?") },
            text = {
                Text("Состояние мира может не сохраниться.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showStopDialog = false
                    viewModel.stopGame()
                }) { Text("Остановить") }
            },
            dismissButton = {
                TextButton(onClick = { showStopDialog = false }) { Text("Продолжить") }
            }
        )
    }
}

/** Обработка физической клавиатуры: Android KeyEvent -> GLFW -> шина ввода. */
@OptIn(ExperimentalComposeUiApi::class)
private fun handlePhysicalKey(
    event: androidx.compose.ui.input.key.KeyEvent,
    state: GameUiState,
    onOpenStopDialog: () -> Unit
): Boolean {
    if (state !is GameUiState.InGame) return false
    val native = event.nativeKeyEvent
    val mapped = GameKeys.fromAndroidKeyCode(native.keyCode)
    val isEscape = mapped == GameKeys.KEY_ESCAPE ||
        native.keyCode == AndroidKeyEvent.KEYCODE_BACK
    if (isEscape) {
        if (event.type == KeyEventType.KeyDown) onOpenStopDialog()
        return true
    }
    if (mapped == null) return false
    return when (event.type) {
        KeyEventType.KeyDown -> {
            GameRuntime.onKeyDown(mapped)
            val unicode = native.unicodeChar
            if (unicode >= 0x20 && unicode != 0x7F) {
                GameRuntime.onChar(unicode)
            }
            true
        }

        KeyEventType.KeyUp -> {
            GameRuntime.onKeyUp(mapped)
            true
        }

        else -> false
    }
}

@Composable
private fun CenteredStatus(
    title: String,
    subtitle: String,
    showBack: Boolean,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (showBack) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onBack) { Text("Назад") }
        }
    }
}

@Composable
private fun EndOverlay(title: String, subtitle: String, onExit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onExit) { Text("В меню") }
    }
}

/* ============================== оверлей управления ============================== */

@Composable
private fun GameOverlay(
    nickname: String,
    heldKeys: MutableSet<Int>,
    shiftLocked: Boolean,
    onShiftToggle: (Boolean) -> Unit,
    onOpenStopDialog: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Верхняя панель: статус + Esc/Выход
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "▶ $nickname",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .background(Color(0x66000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(label = "Esc") {
                    GameRuntime.onKeyDown(GameKeys.KEY_ESCAPE)
                    GameRuntime.onKeyUp(GameKeys.KEY_ESCAPE)
                }
                SmallButton(label = "Выход", onClick = onOpenStopDialog)
            }
        }

        Spacer(Modifier.weight(1f))

        // Зона обзора (правая часть экрана): drag = движение мыши
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        GameRuntime.onMouseMove(dragAmount.x, dragAmount.y)
                    }
                }
        ) {
            // Прицел в центре зоны обзора
            Canvas(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(22.dp)
            ) {
                drawCircle(
                    color = Color(0xCCFFFFFF),
                    radius = 7.dp.toPx(),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                )
                drawLine(
                    color = Color(0xCCFFFFFF),
                    start = Offset(size.width / 2, 0f),
                    end = Offset(size.width / 2, size.height / 2 - 9.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = Color(0xCCFFFFFF),
                    start = Offset(size.width / 2, size.height / 2 + 9.dp.toPx()),
                    end = Offset(size.width / 2, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        // Нижняя панель: джойстик слева, кнопки действий справа
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Joystick(heldKeys = heldKeys)

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MouseButton(label = "LMB", button = GameKeys.MOUSE_LEFT)
                    MouseButton(label = "RMB", button = GameKeys.MOUSE_RIGHT)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HoldButton(label = "E", keyCode = GameKeys.KEY_E)
                    HoldButton(label = "Прыжок", keyCode = GameKeys.KEY_SPACE)
                }
                ToggleButton(
                    label = "Shift",
                    active = shiftLocked,
                    onToggle = onShiftToggle
                )
            }
        }
    }
}

/** Кнопка-«тап»: короткое нажатие клавиши GLFW (down+up). */
@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 12.dp,
            vertical = 4.dp
        )
    ) { Text(label, style = MaterialTheme.typography.labelMedium) }
}

/** Кнопка мыши: удержание = нажатая кнопка мыши. */
@Composable
private fun MouseButton(label: String, button: Int) {
    Box(
        modifier = Modifier
            .size(width = 74.dp, height = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xB3222222))
            .pointerInput(button) { holdGesture(
                onPress = { GameRuntime.onMouseButton(button, true) },
                onRelease = { GameRuntime.onMouseButton(button, false) }
            ) },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/** Кнопка удержания клавиши (E, Пробел). */
@Composable
private fun HoldButton(label: String, keyCode: Int) {
    Box(
        modifier = Modifier
            .size(width = 74.dp, height = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xB3222222))
            .pointerInput(keyCode) { holdGesture(
                onPress = { GameRuntime.onKeyDown(keyCode) },
                onRelease = { GameRuntime.onKeyUp(keyCode) }
            ) },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/** Переключаемая клавиша (Shift): тап включает/выключает удержание. */
@Composable
private fun ToggleButton(label: String, active: Boolean, onToggle: (Boolean) -> Unit) {
    val activeState = rememberUpdatedState(active)
    Box(
        modifier = Modifier
            .size(width = 74.dp, height = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Color(0xE63F7C4B) else Color(0xB3222222))
            .pointerInput(Unit) { tapGesture { onToggle(!activeState.value) } },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (active) Color.White else Color(0xFFCCCCCC),
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/**
 * Жест «удержание»: onPress при касании, onRelease — когда палец уходит.
 * Выполняется в корутине pointerInput (поток UI), вызовы — JNI в шину ввода.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.holdGesture(
    onPress: () -> Unit,
    onRelease: () -> Unit
) {
    awaitEachGestureLocal {
        val down = awaitFirstDown()
        down.consume()
        onPress()
        try {
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.none { it.pressed }) break
            }
        } finally {
            onRelease()
        }
    }
}

/** Жест «тап»: однократное onRelease-действие при отпускании. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.tapGesture(
    onTap: () -> Unit
) {
    awaitEachGestureLocal {
        val down = awaitFirstDown()
        down.consume()
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.none { it.pressed }) break
        }
        onTap()
    }
}

/**
 * Виртуальный джойстик: палец смещает вектор, вектор генерирует
 * удерживаемые W/A/S/D (секции 45°, порог dead-zone 0.3).
 */
@Composable
private fun Joystick(heldKeys: MutableSet<Int>) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var vector by remember { mutableStateOf(Offset.Zero) }

    fun applyVector(vx: Float, vy: Float) {
        val wanted = mutableSetOf<Int>()
        if (vy < -0.3f) wanted += GameKeys.KEY_W
        if (vy > 0.3f) wanted += GameKeys.KEY_S
        if (vx < -0.3f) wanted += GameKeys.KEY_A
        if (vx > 0.3f) wanted += GameKeys.KEY_D
        for (code in heldKeys.toList()) {
            if (code !in wanted && code != GameKeys.KEY_LEFT_SHIFT) {
                heldKeys.remove(code)
                GameRuntime.onKeyUp(code)
            }
        }
        for (code in wanted) {
            if (heldKeys.add(code)) GameRuntime.onKeyDown(code)
        }
    }

    Box(
        modifier = Modifier
            .size(148.dp)
            .clip(CircleShape)
            .background(Color(0x4D000000))
            .onSizeChanged { size = it }
            .pointerInput(size) {
                awaitEachGestureLocal {
                    val down = awaitFirstDown()
                    down.consume()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.width / 2f
                    fun moveTo(position: Offset) {
                        var dx = position.x - center.x
                        var dy = position.y - center.y
                        val len = hypot(dx, dy)
                        if (len > radius) {
                            dx = dx / len * radius
                            dy = dy / len * radius
                        }
                        knob = Offset(dx, dy)
                        val nx = dx / radius
                        val ny = dy / radius
                        vector = Offset(nx, ny)
                        applyVector(nx, ny)
                    }
                    moveTo(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        moveTo(change.position)
                        change.consume()
                    }
                    knob = Offset.Zero
                    vector = Offset.Zero
                    applyVector(0f, 0f)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = Color(0x33FFFFFF),
                radius = size.width / 2f - 4.dp.toPx(),
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(knob.x.roundToInt(), knob.y.roundToInt()) }
                .size(56.dp)
                .clip(CircleShape)
                .background(Color(0xCC3F7C4B))
        )
    }
}

/* ============================== локальные обёртки жестов ============================== */

/**
 * Обёртка над awaitEachGesture: блок выполняется в AwaitPointerEventScope
 * (там живут awaitFirstDown/awaitPointerEvent).
 */
private suspend fun PointerInputScope.awaitEachGestureLocal(
    block: suspend AwaitPointerEventScope.() -> Unit
) {
    awaitEachGesture(block)
}
