package com.emumpcg.runtime

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class GraphicsDriver(val label: String) {
    TURNIP("Turnip (Adreno Vulkan)"),
    VIRGL("VirGL (Universal OpenGL)"),
    ZINK("Zink (OpenGL over Vulkan)")
}

@Serializable
enum class Box64Preset(val label: String, val dynarecSafeFlags: Int, val strongMem: Int, val defaultBigBlock: Int) {
    PERFORMANCE("Max Performance (FPS)", 1, 0, 3),
    BALANCED("Balanced (Snapdragon)", 1, 1, 2),
    COMPATIBILITY("Compatibility (Стабильно)", 2, 2, 1)
}

@Serializable
enum class CpuAffinityPreset(val label: String, val mask: String) {
    ALL_CORES("Все ядра (0–7)", "0-7"),
    PERF_CORES("Мощные ядра (4–7)", "4-7"),
    GAMING_CORES("Игровые ядра (3–7)", "3-7")
}

@Serializable
data class GameProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val resolution: String = "1280x720",
    val driver: GraphicsDriver = GraphicsDriver.TURNIP,
    val dxvkVersion: String = "2.4.1",
    val box64Preset: Box64Preset = Box64Preset.PERFORMANCE,
    val bigBlock: Int = 3,
    val fastNan: Boolean = true,
    val fastRound: Boolean = true,
    val esync: Boolean = true,
    val cpuAffinity: CpuAffinityPreset = CpuAffinityPreset.GAMING_CORES,
    val tuDebug: String = "noconform",
    val fpsLimit: Int = 60,
    val showHud: Boolean = true,
    val extraEnv: Map<String, String> = emptyMap()
)

@Serializable
data class GameEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val executablePath: String,
    val workingDir: String = "",
    val profileId: String,
    val arguments: String = ""
)

@Serializable
enum class PackageType(val label: String) {
    DRIVER("Драйвер (Turnip)"),
    DXVK("DXVK (DX9–DX11)"),
    VKD3D("VKD3D (DX12)"),
    BOX64("Box64"),
    WINE("Wine / Proton")
}

@Serializable
data class RuntimePackage(
    val id: String,
    val name: String,
    val version: String,
    val type: PackageType,
    val downloadUrl: String,
    val sizeMb: Int,
    val installed: Boolean = false
)

@Serializable
data class OverlayButtonConfig(
    val id: String,
    val label: String,
    val keyCode: String,
    val xFraction: Float,
    val yFraction: Float
)

@Serializable
data class TouchOverlayLayout(
    val buttonSizeDp: Float = 56f,
    val opacity: Float = 0.65f,
    val showJoystick: Boolean = true,
    val showTouchpadMouse: Boolean = true,
    val buttons: List<OverlayButtonConfig> = defaultButtons()
) {
    companion object {
        fun defaultButtons(): List<OverlayButtonConfig> = listOf(
            OverlayButtonConfig("lmb", "LMB", "MOUSE_LEFT", 0.78f, 0.72f),
            OverlayButtonConfig("rmb", "RMB", "MOUSE_RIGHT", 0.88f, 0.56f),
            OverlayButtonConfig("spc", "JUMP", "SPACE", 0.88f, 0.76f),
            OverlayButtonConfig("shf", "RUN", "SHIFT", 0.08f, 0.36f),
            OverlayButtonConfig("e", "E", "E", 0.74f, 0.54f),
            OverlayButtonConfig("r", "R", "R", 0.64f, 0.68f),
            OverlayButtonConfig("tab", "TAB", "TAB", 0.44f, 0.86f),
            OverlayButtonConfig("esc", "ESC", "ESC", 0.54f, 0.86f)
        )
    }
}
