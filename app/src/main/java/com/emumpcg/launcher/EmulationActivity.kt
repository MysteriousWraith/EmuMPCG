package com.emumpcg.launcher

import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalView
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
import com.emumpcg.launcher.ui.theme.NeonAmber
import com.emumpcg.launcher.ui.theme.NeonCyan
import com.emumpcg.launcher.ui.theme.NeonGreen
import com.emumpcg.launcher.ui.theme.NeonPurple
import com.emumpcg.runtime.ContainerManager
import com.emumpcg.runtime.EnvBuilder
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.OverlayButtonConfig
import com.emumpcg.runtime.ProcessRunner
import com.emumpcg.runtime.TouchOverlayLayout
import com.emumpcg.x11.InputBridge
import com.emumpcg.x11.NativeCoreBridge
import com.emumpcg.x11.X11DisplayBridge
import com.emumpcg.x11.X11SurfaceView
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

class EmulationActivity : ComponentActivity() {
    private lateinit var runner: ProcessRunner
    private var inputBridge: InputBridge? = null
    private var x11Bridge: X11DisplayBridge? = null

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
        val allGames = store.loadGames()
        val game = GameEntry(id = gameId, title = gameTitle, executablePath = gameExe, profileId = profile.id)
        val gpuInfo = NativeCoreBridge.probeGpu()
        NativeCoreBridge.pinCurrentThreadToCores(profile.cpuAffinity.coreStart, profile.cpuAffinity.coreEnd)
        val initialLayout = store.loadOverlayLayout(game.id)

        setContent {
            EmuMpcgTheme {
                EmulationScreen(
                    gameTitle = game.title,
                    gpuInfo = gpuInfo,
                    store = store,
                    allGames = allGames,
                    runner = runner,
                    containerManager = store.containerManager,
                    game = game,
                    profile = profile,
                    initialLayout = initialLayout,
                    onSaveLayout = { store.saveOverlayLayout(game.id, it) },
                    onBridgeReady = { inputBridge = it },
                    onX11BridgeReady = { x11Bridge = it },
                    onExit = {
                        runner.stop()
                        x11Bridge?.stop()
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
            if (inputBridge?.onAndroidKeyEvent(event) == true) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        runner.stop()
        x11Bridge?.stop()
        super.onDestroy()
    }
}

@Composable
private fun EmulationScreen(
    gameTitle: String,
    gpuInfo: String,
    store: LauncherStore,
    allGames: List<GameEntry>,
    runner: ProcessRunner,
    containerManager: ContainerManager,
    game: GameEntry,
    profile: GameProfile,
    initialLayout: TouchOverlayLayout,
    onSaveLayout: (TouchOverlayLayout) -> Unit,
    onBridgeReady: (InputBridge) -> Unit,
    onX11BridgeReady: (X11DisplayBridge) -> Unit,
    onExit: () -> Unit
) {
    val logs = remember { mutableStateListOf<String>() }
    var showLogs by remember { mutableStateOf(true) }
    var showOverlay by remember { mutableStateOf(true) }
    var showKeyboard by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var showKeyPicker by remember { mutableStateOf(false) }
    var showCopyLayoutDialog by remember { mutableStateOf(false) }
    var selectedBtnId by remember { mutableStateOf<String?>(null) }
    var layout by remember { mutableStateOf(initialLayout) }
    var screenSize by remember { mutableStateOf(IntSize(1920, 1080)) }
    var liveFps by remember { mutableIntStateOf(60) }
    var liveTempC by remember { mutableFloatStateOf(store.readTemperatureC()) }
    var liveRamGb by remember { mutableDoubleStateOf(store.readAvailRamGb()) }
    var surfaceViewRef by remember { mutableStateOf<X11SurfaceView?>(null) }
    val toggledBtnIds = remember { mutableStateListOf<String>() }

    val inputBridge = remember { InputBridge { logs.add(it) } }
    val x11Bridge = remember { X11DisplayBridge { msg -> logs.add(msg) } }
    val density = LocalDensity.current
    val view = LocalView.current

    fun vibrateIfEnabled() {
        if (layout.hapticEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    // Реальный счётчик FPS отрисовки экрана
    LaunchedEffect(Unit) {
        var frames = 0
        var lastMark = System.nanoTime()
        while (true) {
            withFrameNanos { now ->
                frames++
                val elapsed = now - lastMark
                if (elapsed >= 500_000_000L) {
                    liveFps = ((frames * 1_000_000_000L) / elapsed).toInt()
                    frames = 0
                    lastMark = now
                }
            }
        }
    }

    // Живой калиброванный термо-монитор и RAM (каждые 2 секунды)
    LaunchedEffect(Unit) {
        while (true) {
            liveTempC = store.readTemperatureC()
            liveRamGb = store.readAvailRamGb()
            delay(2000L)
        }
    }

    LaunchedEffect(inputBridge) { onBridgeReady(inputBridge) }
    LaunchedEffect(x11Bridge) { onX11BridgeReady(x11Bridge) }

    LaunchedEffect(game.id) {
        x11Bridge.start(0)
        val env = EnvBuilder.buildEnvironment(game, profile, containerManager, display = x11Bridge.activeDisplay)
        runner.launchSession(
            game = game,
            profile = profile,
            containerManager = containerManager,
            env = env,
            gpuInfo = gpuInfo,
            elfInspector = { NativeCoreBridge.inspectElf(it) }
        ).collect { line -> logs.add(line) }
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
                    updateStatus(gameTitle, "${profile.resolution} • $gpuInfo • X11 Ready")
                    surfaceViewRef = this
                }
            }
        )

        // Правый тачпад-мышь: свайп = живой курсор, тап = ЛКМ, двойной тап = DoubleClick
        if (showOverlay && !editMode && !showKeyboard && layout.showTouchpadMouse) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.55f)
                    .align(Alignment.CenterEnd)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            surfaceViewRef?.moveCursor(dragAmount.x, dragAmount.y)
                            inputBridge.onPointerMove(dragAmount.x, dragAmount.y)
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                surfaceViewRef?.triggerClickEffect()
                                inputBridge.onMouseClick("LEFT CLICK")
                            },
                            onDoubleTap = {
                                surfaceViewRef?.triggerClickEffect()
                                inputBridge.onMouseClick("DOUBLE CLICK")
                            }
                        )
                    }
            )
        }

        // Компактная Термо-HUD плашка ВНИЗУ по центру (FPS + калиброванная °C + RAM)
        if (profile.showHud && !editMode && !showKeyboard) {
            val hudColor = when {
                liveTempC >= 44f -> Color(0xFFEF4444)
                liveTempC >= 40f -> NeonAmber
                else -> NeonGreen
            }
            val tempLabel = if (liveTempC > 0f) String.format(Locale.US, "%.0f°C", liveTempC) else "--°C"
            val ramLabel = String.format(Locale.US, "%.1fГБ", liveRamGb)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xCC070B14))
                    .border(1.dp, hudColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "$liveFps FPS • $tempLabel • $ramLabel • X11 • BB${profile.bigBlock}",
                    color = hudColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Верхняя панель инструментов справа
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            FilledTonalButton(onClick = { showKeyboard = !showKeyboard }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                Text(if (showKeyboard) "Клава OFF" else "Клава", fontSize = 11.sp)
            }
            FilledTonalButton(onClick = {
                if (editMode) {
                    onSaveLayout(layout)
                    selectedBtnId = null
                }
                editMode = !editMode
            }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                Text(if (editMode) "Сохр." else "Ред.", fontSize = 11.sp)
            }
            FilledTonalButton(onClick = { showOverlay = !showOverlay }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                Text(if (showOverlay) "Скрыть" else "Кнопки", fontSize = 11.sp)
            }
            FilledTonalButton(onClick = { showLogs = !showLogs }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                Text(if (showLogs) "Лог" else "Лог+", fontSize = 11.sp)
            }
            Button(
                onClick = onExit,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
            ) { Text("Выход", fontSize = 11.sp) }
        }

        // Умный редактор раскладки: размер, прозрачность, вибро, Toggle, выбор клавиши, копирование
        if (editMode) {
            val selectedBtn = layout.buttons.find { it.id == selectedBtnId }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEE0F172A))
                    .border(1.dp, NeonPurple, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Разм.", color = NeonCyan, fontSize = 10.sp)
                    Slider(value = layout.buttonSizeDp, onValueChange = { layout = layout.copy(buttonSizeDp = it) }, valueRange = 40f..74f, modifier = Modifier.width(80.dp))
                    Text("Прозр.", color = NeonCyan, fontSize = 10.sp)
                    Slider(value = layout.opacity, onValueChange = { layout = layout.copy(opacity = it) }, valueRange = 0.25f..0.95f, modifier = Modifier.width(74.dp))
                    TextButton(onClick = { showKeyPicker = true }) {
                        Text("+ Клавиша", color = NeonPurple, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    if (selectedBtn != null) {
                        TextButton(onClick = {
                            layout = layout.copy(
                                buttons = layout.buttons.map {
                                    if (it.id == selectedBtn.id) it.copy(isToggle = !it.isToggle) else it
                                }
                            )
                        }) {
                            Text(
                                if (selectedBtn.isToggle) "Режим: Toggle" else "Режим: Hold",
                                color = if (selectedBtn.isToggle) NeonGreen else NeonAmber,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        TextButton(onClick = {
                            layout = layout.copy(buttons = layout.buttons.filterNot { it.id == selectedBtn.id })
                            selectedBtnId = null
                        }) { Text("Удалить", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = { layout = layout.copy(hapticEnabled = !layout.hapticEnabled) }) {
                        Text(
                            if (layout.hapticEnabled) "Вибро: ВКЛ" else "Вибро: ВЫКЛ",
                            color = if (layout.hapticEnabled) NeonGreen else Color.Gray,
                            fontSize = 11.sp
                        )
                    }
                    TextButton(onClick = { layout = layout.copy(buttons = TouchOverlayLayout.shooterPreset()) }) { Text("Шутер", color = Color.White, fontSize = 11.sp) }
                    TextButton(onClick = { layout = layout.copy(buttons = TouchOverlayLayout.rpgPreset()) }) { Text("RPG", color = Color.White, fontSize = 11.sp) }
                    TextButton(onClick = { layout = layout.copy(buttons = TouchOverlayLayout.minimalPreset()) }) { Text("Минимум", color = Color.White, fontSize = 11.sp) }
                    if (allGames.size > 1) {
                        TextButton(onClick = { showCopyLayoutDialog = true }) {
                            Text("Копировать из...", color = NeonCyan, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (showLogs && !editMode) {
            LazyColumn(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .widthIn(max = 360.dp)
                    .heightIn(max = 155.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA070B14))
                    .padding(8.dp)
            ) {
                items(logs.takeLast(30)) { line ->
                    Text(text = line, color = NeonCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        if (showOverlay && !showKeyboard && layout.showJoystick) {
            VirtualJoystick(
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 20.dp),
                opacity = layout.opacity,
                onMove = { x, y -> inputBridge.onJoystickVector(x, y) }
            )
        }

        if (showOverlay && !showKeyboard) {
            val btnSizePx = with(density) { layout.buttonSizeDp.dp.toPx() }
            layout.buttons.forEach { btn ->
                key(btn.id) {
                    val xPx = (btn.xFraction * (screenSize.width - btnSizePx)).roundToInt()
                    val yPx = (btn.yFraction * (screenSize.height - btnSizePx)).roundToInt()
                    val isSelected = editMode && selectedBtnId == btn.id
                    val isToggledOn = btn.isToggle && toggledBtnIds.contains(btn.id)
                    val accent = when {
                        isSelected -> NeonAmber
                        isToggledOn -> NeonGreen
                        editMode -> NeonPurple
                        else -> NeonCyan
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .size(layout.buttonSizeDp.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = if (isToggledOn) 0.58f else layout.opacity * 0.42f))
                            .border(if (isSelected || isToggledOn) 2.5.dp else 1.5.dp, accent.copy(alpha = layout.opacity), CircleShape)
                            .pointerInput(editMode, screenSize, layout.buttonSizeDp, btn.isToggle, layout.hapticEnabled) {
                                if (editMode) {
                                    detectDragGestures(
                                        onDragStart = { selectedBtnId = btn.id },
                                        onDrag = { change, dragAmount ->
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
                                    )
                                } else if (btn.isToggle) {
                                    detectTapGestures(
                                        onTap = {
                                            vibrateIfEnabled()
                                            if (toggledBtnIds.contains(btn.id)) {
                                                toggledBtnIds.remove(btn.id)
                                                inputBridge.onKeyEvent(btn.keyCode, false)
                                            } else {
                                                toggledBtnIds.add(btn.id)
                                                inputBridge.onKeyEvent(btn.keyCode, true)
                                            }
                                        }
                                    )
                                } else {
                                    detectTapGestures(
                                        onPress = {
                                            vibrateIfEnabled()
                                            inputBridge.onKeyEvent(btn.keyCode, true)
                                            tryAwaitRelease()
                                            inputBridge.onKeyEvent(btn.keyCode, false)
                                        }
                                    )
                                }
                            }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = btn.label,
                                color = Color.White.copy(alpha = (layout.opacity + 0.25f).coerceAtMost(1f)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (btn.isToggle) {
                                Text(
                                    text = if (isToggledOn) "ON" else "TGL",
                                    color = if (isToggledOn) Color.Black else NeonGreen,
                                    fontSize = 7.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showKeyboard) {
            MiniQwertyKeyboard(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                onKeyPress = { key ->
                    vibrateIfEnabled()
                    inputBridge.onKeyEvent(key, true)
                    inputBridge.onKeyEvent(key, false)
                }
            )
        }
    }

    if (showKeyPicker) {
        val availableKeys = listOf(
            "F", "Q", "G", "C", "V", "X", "Z", "M", "I", "B",
            "1", "2", "3", "4", "5", "SHIFT", "CTRL", "ALT", "SPACE", "ENTER", "TAB", "ESC",
            "MOUSE_LEFT", "MOUSE_RIGHT"
        )
        AlertDialog(
            onDismissRequest = { showKeyPicker = false },
            title = { Text("Выбрать клавишу для кнопки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    availableKeys.chunked(4).forEach { rowKeys ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            rowKeys.forEach { keyCode ->
                                val shortLabel = when (keyCode) {
                                    "MOUSE_LEFT" -> "LMB"
                                    "MOUSE_RIGHT" -> "RMB"
                                    "SPACE" -> "SPC"
                                    else -> keyCode
                                }
                                OutlinedButton(
                                    onClick = {
                                        val added = OverlayButtonConfig(
                                            id = "btn_${System.currentTimeMillis()}",
                                            label = shortLabel,
                                            keyCode = keyCode,
                                            xFraction = 0.5f,
                                            yFraction = 0.5f,
                                            isToggle = false
                                        )
                                        layout = layout.copy(buttons = layout.buttons + added)
                                        selectedBtnId = added.id
                                        showKeyPicker = false
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(shortLabel, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showKeyPicker = false }) { Text("Отмена") } }
        )
    }

    if (showCopyLayoutDialog) {
        val otherGames = allGames.filter { it.id != game.id }
        AlertDialog(
            onDismissRequest = { showCopyLayoutDialog = false },
            title = { Text("Скопировать раскладку из игры") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    otherGames.forEach { other ->
                        OutlinedButton(
                            onClick = {
                                layout = store.loadOverlayLayout(other.id)
                                showCopyLayoutDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(other.title)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCopyLayoutDialog = false }) { Text("Закрыть") } }
        )
    }
}

@Composable
private fun MiniQwertyKeyboard(modifier: Modifier = Modifier, onKeyPress: (String) -> Unit) {
    val rows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "BKSP"),
        listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
        listOf("A", "S", "D", "F", "G", "H", "J", "K", "L", "ENT"),
        listOf("SHIFT", "Z", "X", "C", "V", "B", "N", "M", "SPACE")
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xDD0B1120))
            .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                row.forEach { keyLabel ->
                    val weight = if (keyLabel == "SPACE") 2.2f else if (keyLabel.length > 1) 1.4f else 1f
                    FilledTonalButton(
                        onClick = { onKeyPress(keyLabel) },
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.weight(weight).height(36.dp)
                    ) {
                        Text(keyLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
    val baseRadiusDp = 60.dp
    val knobRadiusDp = 22.dp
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
