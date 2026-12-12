package com.emumpcg.launcher

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.emumpcg.launcher.data.LauncherStore
import com.emumpcg.launcher.ui.theme.EmuMpcgTheme
import com.emumpcg.runtime.EnvBuilder
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.ProcessRunner
import com.emumpcg.x11.InputBridge
import com.emumpcg.x11.X11SurfaceView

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
        val profileId = intent.getStringExtra("profile_id") ?: "snapdragon_balanced"

        val profile = store.loadProfiles().find { it.id == profileId } ?: store.loadProfiles().first()
        val game = GameEntry(id = gameId, title = gameTitle, executablePath = gameExe, profileId = profile.id)
        val env = EnvBuilder.buildEnvironment(
            game = game,
            profile = profile,
            winePrefix = store.containerManager.getWinePrefixDir(game.id),
            tmpDir = store.containerManager.tmpDir
        )

        setContent {
            EmuMpcgTheme {
                EmulationScreen(
                    gameTitle = game.title,
                    runner = runner,
                    game = game,
                    profile = profile,
                    env = env,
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
    runner: ProcessRunner,
    game: GameEntry,
    profile: GameProfile,
    env: Map<String, String>,
    onBridgeReady: (InputBridge) -> Unit,
    onExit: () -> Unit
) {
    val logs = remember { mutableStateListOf<String>() }
    var showLogs by remember { mutableStateOf(true) }
    var showOverlay by remember { mutableStateOf(true) }
    val inputBridge = remember { InputBridge { logs.add(it) } }

    LaunchedEffect(inputBridge) {
        onBridgeReady(inputBridge)
    }

    LaunchedEffect(game.id) {
        runner.launchDiagnostics(game, profile, env).collect { line ->
            logs.add(line)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                X11SurfaceView(ctx).apply {
                    updateStatus(gameTitle, "${profile.resolution} • ${profile.driver.label} • ${profile.fpsLimit} FPS")
                }
            }
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(onClick = { showOverlay = !showOverlay }) {
                Text(if (showOverlay) "Скрыть кнопки" else "Кнопки")
            }
            FilledTonalButton(onClick = { showLogs = !showLogs }) {
                Text(if (showLogs) "Скрыть лог" else "Лог")
            }
            Button(
                onClick = onExit,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
            ) {
                Text("Выход")
            }
        }

        if (showLogs) {
            LazyColumn(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .widthIn(max = 460.dp)
                    .heightIn(max = 220.dp)
                    .background(Color(0xAA000000))
                    .padding(8.dp)
            ) {
                items(logs) { line ->
                    Text(
                        text = line,
                        color = Color(0xFF38BDF8),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        if (showOverlay) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OverlayKey("W") { inputBridge.onKeyEvent("W", true) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OverlayKey("A") { inputBridge.onKeyEvent("A", true) }
                    OverlayKey("S") { inputBridge.onKeyEvent("S", true) }
                    OverlayKey("D") { inputBridge.onKeyEvent("D", true) }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OverlayKey("ESC") { inputBridge.onKeyEvent("ESC", true) }
                OverlayKey("SPC") { inputBridge.onKeyEvent("SPACE", true) }
                OverlayKey("ENT") { inputBridge.onKeyEvent("ENTER", true) }
            }
        }
    }
}

@Composable
private fun OverlayKey(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0x8838BDF8)),
        modifier = Modifier.size(54.dp)
    ) {
        Text(label, fontSize = 12.sp, color = Color.White)
    }
}
