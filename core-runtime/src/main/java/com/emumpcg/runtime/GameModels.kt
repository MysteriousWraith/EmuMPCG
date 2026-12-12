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
enum class Box64Preset(val label: String, val dynarecSafeFlags: Int, val strongMem: Int) {
    PERFORMANCE("Performance (макс. FPS)", 1, 0),
    BALANCED("Balanced (Snapdragon)", 1, 1),
    COMPATIBILITY("Compatibility (стабильность)", 2, 2)
}

@Serializable
data class GameProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val resolution: String = "1280x720",
    val driver: GraphicsDriver = GraphicsDriver.TURNIP,
    val dxvkVersion: String = "2.4.1",
    val box64Preset: Box64Preset = Box64Preset.BALANCED,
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
    WINE("Wine / Proton"),
    BOX64("Box64 Translator"),
    DXVK("DXVK (DirectX -> Vulkan)"),
    DRIVER("GPU Driver (Turnip)")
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
