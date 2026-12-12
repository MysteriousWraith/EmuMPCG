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
enum class CpuAffinityPreset(val label: String, val mask: String, val coreStart: Int, val coreEnd: Int) {
    ALL_CORES("Все ядра (0–7)", "0-7", 0, 7),
    GAMING_CORES("Игровые ядра (3–7)", "3-7", 3, 7),
    PERF_CORES("Мощные ядра (4–7)", "4-7", 4, 7)
}

@Serializable
data class GameProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val resolution: String = "1280x720",
    val driver: GraphicsDriver = GraphicsDriver.TURNIP,
    val selectedTurnipId: String = "",
    val selectedDxvkId: String = "",
    val selectedVkd3dId: String = "",
    val dxvkVersion: String = "2.4.1",
    val box64Preset: Box64Preset = Box64Preset.PERFORMANCE,
    val bigBlock: Int = 3,
    val fastNan: Boolean = true,
    val fastRound: Boolean = true,
    val esync: Boolean = true,
    val dxvkAsync: Boolean = true,
    val presentMode: String = "mailbox",
    val box64CallRet: Boolean = true,
    val shaderCacheEnabled: Boolean = true,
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
    val displayPath: String = "",
    val workingDir: String = "",
    val profileId: String,
    val arguments: String = "",
    val coverPath: String = ""
)

@Serializable
enum class PackageType(val label: String) {
    DRIVER("Turnip / GPU"),
    DXVK("DXVK"),
    VKD3D("VKD3D (DX12)"),
    TRANSLATOR("Box64 / FEX"),
    WINE("Wine / Proton")
}

@Serializable
data class RuntimePackage(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "Community",
    val type: PackageType,
    val downloadUrl: String,
    val sizeMb: Int,
    val installed: Boolean = false,
    val installedMeta: String = ""
)

@Serializable
data class OverlayButtonConfig(
    val id: String,
    val label: String,
    val keyCode: String,
    val xFraction: Float,
    val yFraction: Float,
    val isToggle: Boolean = false
)

@Serializable
data class TouchOverlayLayout(
    val buttonSizeDp: Float = 54f,
    val opacity: Float = 0.65f,
    val showJoystick: Boolean = true,
    val showTouchpadMouse: Boolean = true,
    val hapticEnabled: Boolean = true,
    val buttons: List<OverlayButtonConfig> = shooterPreset()
) {
    companion object {
        fun shooterPreset(): List<OverlayButtonConfig> = listOf(
            OverlayButtonConfig("run", "RUN", "SHIFT", 0.24f, 0.78f, isToggle = true),
            OverlayButtonConfig("lmb", "FIRE", "MOUSE_LEFT", 0.78f, 0.72f),
            OverlayButtonConfig("rmb", "AIM", "MOUSE_RIGHT", 0.89f, 0.52f, isToggle = true),
            OverlayButtonConfig("spc", "JUMP", "SPACE", 0.89f, 0.76f),
            OverlayButtonConfig("e", "USE", "E", 0.75f, 0.48f),
            OverlayButtonConfig("r", "RELOAD", "R", 0.65f, 0.68f),
            OverlayButtonConfig("c", "CROUCH", "CTRL", 0.65f, 0.84f, isToggle = true),
            OverlayButtonConfig("tab", "TAB", "TAB", 0.44f, 0.87f),
            OverlayButtonConfig("esc", "ESC", "ESC", 0.54f, 0.87f)
        )

        fun rpgPreset(): List<OverlayButtonConfig> = listOf(
            OverlayButtonConfig("run", "RUN", "SHIFT", 0.24f, 0.78f, isToggle = true),
            OverlayButtonConfig("lmb", "ATK", "MOUSE_LEFT", 0.80f, 0.72f),
            OverlayButtonConfig("rmb", "BLK", "MOUSE_RIGHT", 0.89f, 0.54f),
            OverlayButtonConfig("spc", "DODGE", "SPACE", 0.89f, 0.78f),
            OverlayButtonConfig("e", "E", "E", 0.74f, 0.50f),
            OverlayButtonConfig("q", "Q", "Q", 0.64f, 0.54f),
            OverlayButtonConfig("k1", "1", "1", 0.36f, 0.87f),
            OverlayButtonConfig("k2", "2", "2", 0.45f, 0.87f),
            OverlayButtonConfig("inv", "I", "I", 0.54f, 0.87f),
            OverlayButtonConfig("esc", "ESC", "ESC", 0.63f, 0.87f)
        )

        fun minimalPreset(): List<OverlayButtonConfig> = listOf(
            OverlayButtonConfig("lmb", "LMB", "MOUSE_LEFT", 0.80f, 0.74f),
            OverlayButtonConfig("rmb", "RMB", "MOUSE_RIGHT", 0.89f, 0.56f),
            OverlayButtonConfig("spc", "SPC", "SPACE", 0.89f, 0.78f),
            OverlayButtonConfig("esc", "ESC", "ESC", 0.48f, 0.87f)
        )
    }
}
