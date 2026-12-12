package com.emumpcg.launcher

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.emumpcg.launcher.data.LauncherStore
import com.emumpcg.launcher.ui.theme.EmuMpcgTheme
import com.emumpcg.launcher.ui.theme.NeonCyan
import com.emumpcg.launcher.ui.theme.NeonGreen
import com.emumpcg.launcher.ui.theme.NeonPurple
import com.emumpcg.runtime.EnvBuilder
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.OverlayButtonConfig
import com.emumpcg.runtime.ProcessRunner
import com.emumpcg.runtime.TouchOverlayLayout
import com.emumpcg.x11.InputBridge
import com.emumpcg.x11.NativeCoreBridge
import com.emumpcg.x11.X11SurfaceView
import kotlin.math.hypot
import kotlin.math.roundToInt

class EmulationActivity : ComponentActivity() {
    private lateinit var runner: ProcessRunner
    private var inputBridge: InputBridge? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveMode()

        val store = LauncherStore(applicationContext)
        runner = ProcessRunner(applicationContext)

        val gameId = intent.getStringExtra("game_id") ?: "unknown"
        val gameTitle = intent.getStringExtra("game_title") ?: "PC Game"
        val gameExe = intent.getStringExtra("game_exe") ?: ""
        val profileId = intent.getStringExtra("profile_id") ?: "snapdragon_max_fps"

        val profile = store.loadProfiles().find { it.id == profileId } ?: store.loadProfiles().first()
        val game = GameEntry(id = gameId, title = gameTitle, executablePath = gameExe, profileId = profile.id)
        val env = EnvBuilder.buildEnvironment(
            game = game,
            profile = profile,
            containerManager = store.containerManager
        )
        val gpuInfo = NativeCoreBridge.probeGpu()
        NativeCoreBridge.pinCurrentThreadToCores(profile.cpuAffinity.coreStart, profile.cpuAffinity.coreEnd)
        val initialLayout = store.loadOverlayLayout(game.id)

        setContent {
            EmuMpcgTheme {
                EmulationScreen(
                    gameTitle = game.title,
                    gpuInfo = gpuInfo,
                    runner = runner,
                    game = game,
                    profile = profile,
                    env = env,
                    initialLayout = initialLayout,
                    onSaveLayout = { store.saveOverlayLayout(game.id, it) },
                    onBridgeReady = { inputBridge = it },
                    onExit = {
                        runner.stop()
                        finish()
                    }
                )
            }
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK && event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (inputBridge?.onAndroidKeyEvent(event) == true) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        runner.stop()
        super.onDestroy()
    }
}

@Composable
private fun EmulationScreen(
    gameTitle: String,
    gpuInfo: String,
    runner: ProcessRunner,
    game: GameEntry,
    profile: GameProfile,
    env: Map<String, String>,
    initialLayout: TouchOverlayLayout,
    onSaveLayout: (TouchOverlayLayout) -> Unit,
    onBridgeReady: (InputBridge) -> Unit,
    onExit: () -> Unit
) {
    val logs = remember { mutableStateListOf<String>() }
    var showLogs by remember { mutableStateOf(true) }
    var showOverlay by remember { mutableStateOf(true) }
    var editMode by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf(initialLayout) }
    var screenSize by remember { mutableStateOf(IntSize(1920, 1080)) }

    val inputBridge = remember { InputBridge { logs.add(it) } }
    val density = LocalDensity.current

    LaunchedEffect(inputBridge) { onBridgeReady(inputBridge) }
    LaunchedEffect(game.id) {
        runner.launchDiagnostics(game, profile, env, gpuInfo).collect { line -> logs.add(line) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { if (it.width > 0 && it.height > 0) screenSize = it }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                X11SurfaceView(ctx).apply {
                    updateStatus(gameTitle, "${profile.resolution} • $gpuInfo")
                }
            }
        )

        if (showOverlay && !editMode && layout.showTouchpadMouse) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.55f)
                    .align(Alignment.CenterEnd)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            inputBridge.onPointerMove(dragAmount.x, dragAmount.y)
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { inputBridge.onMouseClick("LEFT") })
                    }
            )
        }

        // Верхняя HUD-плашка GPU / FPS
        if (profile.showHud && !editMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xAA070B14))
                    .border(1.dp, NeonGreen.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${profile.resolution} • ${profile.fpsLimit} FPS • BigBlock ${profile.bigBlock}",
                    color = NeonGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Панель управления справа сверху
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalButton(onClick = {
                if (editMode) onSaveLayout(layout)
                editMode = !editMode
            }) {
                Text(if (editMode) "Сохранить" else "Редактор", fontSize = 11.sp)
            }
            FilledTonalButton(onClick = { showOverlay = !showOverlay }) {
                Text(if (showOverlay) "Скрыть" else "Кнопки", fontSize = 11.sp)
            }
            FilledTonalButton(onClick = { showLogs = !showLogs }) {
                Text(if (showLogs) "Лог OFF" else "Лог ON", fontSize = 11.sp)
            }
            Button(
                onClick = onExit,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
            ) {
                Text("Выход", fontSize = 11.sp)
            }
        }

        // Панель настроек редактора раскладки + быстрые пресеты
        if (editMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE60F172A))
                    .border(1.dp, NeonPurple, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Размер", color = NeonCyan, fontSize = 11.sp)
                    Slider(
                        value = layout.buttonSizeDp,
                        onValueChange = { layout = layout.copy(buttonSizeDp = it) },
                        valueRange = 42f..74f,
                        modifier = Modifier.width(95.dp)
                    )
                    Text("Прозр.", color = NeonCyan, fontSize = 11.sp)
                    Slider(
                        value = layout.opacity,
                        onValueChange = { layout = layout.copy(opacity = it) },
                        valueRange = 0.25f..0.95f,
                        modifier = Modifier.width(85.dp)
                    )
                    TextButton(onClick = {
                        val extras = listOf("F", "Q", "G", "1", "2", "3", "4", "ENTER")
                        val nextKey = extras.firstOrNull { k -> layout.buttons.none { it.keyCode == k } } ?: "ENTER"
                        val added = OverlayButtonConfig("btn_${System.currentTimeMillis()}", nextKey, nextKey, 0.5f, 0.5f)
                        layout = layout.copy(buttons = layout.buttons + added)
                    }) { Text("+ Кнопка", color = NeonPurple, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { layout = layout.copy(buttons = TouchOverlayLayout.shooterPreset()) }) {
                        Text("Пресет: Шутер", color = Color.White, fontSize = 11.sp)
                    }
                    TextButton(onClick = { layout = layout.copy(buttons = TouchOverlayLayout.rpgPreset()) }) {
                        Text("Пресет: RPG", color = Color.White, fontSize = 11.sp)
                    }
                    TextButton(onClick = { layout = layout.copy(buttons = TouchOverlayLayout.minimalPreset()) }) {
                        Text("Минимум", color = Color.White, fontSize = 11.sp)
                    }
                }
            }
        }

        if (showLogs && !editMode) {
            LazyColumn(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .widthIn(max = 390.dp)
                    .heightIn(max = 165.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA070B14))
                    .padding(8.dp)
            ) {
                items(logs.takeLast(30)) { line ->
                    Text(
                        text = line,
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        if (showOverlay && layout.showJoystick) {
            VirtualJoystick(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, bottom = 20.dp),
                opacity = layout.opacity,
                onMove = { x, y -> inputBridge.onJoystickVector(x, y) }
            )
        }

        if (showOverlay) {
            val btnSizePx = with(density) { layout.buttonSizeDp.dp.toPx() }
            layout.buttons.forEach { btn ->
                key(btn.id) {
                    val xPx = (btn.xFraction * (screenSize.width - btnSizePx)).roundToInt()
                    val yPx = (btn.yFraction * (screenSize.height - btnSizePx)).roundToInt()

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .size(layout.buttonSizeDp.dp)
                            .clip(CircleShape)
                            .background((if (editMode) NeonPurple else NeonCyan).copy(alpha = layout.opacity * 0.42f))
                            .border(1.5.dp, (if (editMode) NeonPurple else NeonCyan).copy(alpha = layout.opacity), CircleShape)
                            .pointerInput(editMode, screenSize, layout.buttonSizeDp) {
                                if (editMode) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val maxW = (screenSize.width - btnSizePx).coerceAtLeast(1f)
                                        val maxH = (screenSize.height - btnSizePx).coerceAtLeast(1f)
                                        layout = layout.copy(
                                            buttons = layout.buttons.map { item ->
                                                if (item.id == btn.id) {
                                                    item.copy(
                                                        xFraction = ((item.xFraction * maxW + dragAmount.x) / maxW).coerceIn(0f, 1f),
                                                        yFraction = ((item.yFraction * maxH + dragAmount.y) / maxH).coerceIn(0f, 1f)
                                                    )
                                                } else item
                                            }
                                        )
                                    }
                                } else {
                                    detectTapGestures(
                                        onPress = {
                                            inputBridge.onKeyEvent(btn.keyCode, true)
                                            tryAwaitRelease()
                                            inputBridge.onKeyEvent(btn.keyCode, false)
                                        }
                                    )
                                }
                            }
                    ) {
                        Text(
                            text = btn.label,
                            color = Color.White.copy(alpha = (layout.opacity + 0.25f).coerceAtMost(1f)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualJoystick(
    modifier: Modifier = Modifier,
    opacity: Float,
    onMove: (Float, Float) -> Unit
) {
    val baseRadiusDp = 62.dp
    val knobRadiusDp = 23.dp
    val maxDistPx = with(LocalDensity.current) { (baseRadiusDp - knobRadiusDp).toPx() }
    var knobOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .size(baseRadiusDp * 2)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { knobOffset = Offset.Zero; onMove(0f, 0f) },
                    onDragCancel = { knobOffset = Offset.Zero; onMove(0f, 0f) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val next = knobOffset + dragAmount
                        val dist = hypot(next.x, next.y)
                        knobOffset = if (dist > maxDistPx && dist > 0f) {
                            Offset(next.x / dist * maxDistPx, next.y / dist * maxDistPx)
                        } else next
                        onMove(knobOffset.x / maxDistPx, knobOffset.y / maxDistPx)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = NeonCyan.copy(alpha = opacity * 0.22f), radius = size.minDimension / 2f, center = center)
            drawCircle(
                color = NeonCyan.copy(alpha = opacity * 0.7f),
                radius = size.minDimension / 2f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
            )
            drawCircle(color = NeonCyan.copy(alpha = opacity * 0.85f), radius = knobRadiusDp.toPx(), center = center + knobOffset)
        }
    }
}
