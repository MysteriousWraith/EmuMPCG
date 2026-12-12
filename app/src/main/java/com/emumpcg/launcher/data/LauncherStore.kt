package com.emumpcg.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.emumpcg.runtime.Box64Preset
import com.emumpcg.runtime.ContainerManager
import com.emumpcg.runtime.CpuAffinityPreset
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.GraphicsDriver
import com.emumpcg.runtime.PackageType
import com.emumpcg.runtime.RuntimePackage
import com.emumpcg.runtime.TouchOverlayLayout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class DeviceTelemetry(
    val model: String,
    val chip: String,
    val availRamGb: Double,
    val totalRamGb: Double
)

class LauncherStore(private val context: Context) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val gamesFile = File(context.filesDir, "games.json")
    private val profilesFile = File(context.filesDir, "profiles.json")
    private val liveCatalogFile = File(context.filesDir, "live_catalog.json")
    val containerManager = ContainerManager(context)

    fun readTelemetry(): DeviceTelemetry {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.ifBlank { Build.HARDWARE }
        } else {
            Build.HARDWARE
        }
        return DeviceTelemetry(
            model = Build.MODEL,
            chip = chip,
            availRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0),
            totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        )
    }

    fun loadProfiles(): List<GameProfile> {
        if (!profilesFile.exists()) {
            val defaults = listOf(
                GameProfile(
                    id = "snapdragon_max_fps",
                    name = "Snapdragon 8s — Max FPS",
                    resolution = "1280x720",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "2.4.1",
                    box64Preset = Box64Preset.PERFORMANCE,
                    bigBlock = 3,
                    fastNan = true,
                    fastRound = true,
                    esync = true,
                    cpuAffinity = CpuAffinityPreset.GAMING_CORES,
                    tuDebug = "noconform",
                    fpsLimit = 120,
                    showHud = true
                ),
                GameProfile(
                    id = "snapdragon_balanced",
                    name = "Snapdragon — Balanced",
                    resolution = "1280x720",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "2.4.1",
                    box64Preset = Box64Preset.BALANCED,
                    bigBlock = 2,
                    fastNan = true,
                    fastRound = true,
                    esync = true,
                    cpuAffinity = CpuAffinityPreset.ALL_CORES,
                    tuDebug = "noconform",
                    fpsLimit = 60,
                    showHud = true
                ),
                GameProfile(
                    id = "heavy_3d",
                    name = "Heavy 3D (DX11 / DX12)",
                    resolution = "960x544",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "2.4.1",
                    box64Preset = Box64Preset.PERFORMANCE,
                    bigBlock = 3,
                    fastNan = true,
                    fastRound = true,
                    esync = true,
                    cpuAffinity = CpuAffinityPreset.PERF_CORES,
                    tuDebug = "noconform,sysmem",
                    fpsLimit = 60,
                    showHud = true
                ),
                GameProfile(
                    id = "retro_2d",
                    name = "2D / Retro Light",
                    resolution = "1280x720",
                    driver = GraphicsDriver.VIRGL,
                    dxvkVersion = "1.10.3",
                    box64Preset = Box64Preset.COMPATIBILITY,
                    bigBlock = 1,
                    fastNan = false,
                    fastRound = false,
                    esync = true,
                    cpuAffinity = CpuAffinityPreset.ALL_CORES,
                    tuDebug = "noconform",
                    fpsLimit = 60,
                    showHud = false
                )
            )
            saveProfiles(defaults)
            return defaults
        }
        return runCatching {
            json.decodeFromString<List<GameProfile>>(profilesFile.readText())
        }.getOrDefault(emptyList())
    }

    fun saveProfiles(profiles: List<GameProfile>) {
        profilesFile.writeText(json.encodeToString(profiles))
    }

    fun loadGames(): List<GameEntry> {
        if (!gamesFile.exists()) {
            val sample = listOf(
                GameEntry(
                    id = "demo_winecfg",
                    title = "Wine Configuration (Тест)",
                    executablePath = "C:\\windows\\system32\\winecfg.exe",
                    profileId = "snapdragon_max_fps"
                )
            )
            saveGames(sample)
            return sample
        }
        return runCatching {
            json.decodeFromString<List<GameEntry>>(gamesFile.readText())
        }.getOrDefault(emptyList())
    }

    fun saveGames(games: List<GameEntry>) {
        gamesFile.writeText(json.encodeToString(games))
    }

    fun loadOverlayLayout(gameId: String): TouchOverlayLayout {
        val file = File(context.filesDir, "overlay_${gameId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.json")
        if (!file.exists()) return TouchOverlayLayout()
        return runCatching {
            json.decodeFromString<TouchOverlayLayout>(file.readText())
        }.getOrDefault(TouchOverlayLayout())
    }

    fun saveOverlayLayout(gameId: String, layout: TouchOverlayLayout) {
        val file = File(context.filesDir, "overlay_${gameId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.json")
        file.writeText(json.encodeToString(layout))
    }

    fun saveLiveCatalog(items: List<RuntimePackage>) {
        liveCatalogFile.writeText(json.encodeToString(items))
    }

    fun loadCatalogPackages(): List<RuntimePackage> {
        val cached = if (liveCatalogFile.exists()) {
            runCatching { json.decodeFromString<List<RuntimePackage>>(liveCatalogFile.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val fallback = listOf(
            RuntimePackage(
                id = "dxvk_2_4_1",
                name = "DXVK 2.4.1 (DX9–DX11 -> Vulkan)",
                version = "2.4.1",
                type = PackageType.DXVK,
                downloadUrl = "https://github.com/doitsujin/dxvk/releases/download/v2.4.1/dxvk-2.4.1.tar.gz",
                sizeMb = 14
            ),
            RuntimePackage(
                id = "dxvk_1_10_3",
                name = "DXVK 1.10.3 (Старые игры / OpenGL)",
                version = "1.10.3",
                type = PackageType.DXVK,
                downloadUrl = "https://github.com/doitsujin/dxvk/releases/download/v1.10.3/dxvk-1.10.3.tar.gz",
                sizeMb = 12
            ),
            RuntimePackage(
                id = "box64_0_3_2",
                name = "Box64 Dynarec ARM64 (v0.4 ядро)",
                version = "0.3.2",
                type = PackageType.BOX64,
                downloadUrl = "https://github.com/ptitSeb/box64/releases",
                sizeMb = 9
            ),
            RuntimePackage(
                id = "wine_9_22_bionic",
                name = "Wine 9.22 Bionic ARM64 (v0.4 ядро)",
                version = "9.22",
                type = PackageType.WINE,
                downloadUrl = "https://github.com/MysteriousWraith/EmuMPCG/releases",
                sizeMb = 148
            )
        )

        val merged = (cached + fallback).distinctBy { it.id }
        return merged.map { pkg ->
            pkg.copy(installed = containerManager.isPackageInstalled(pkg))
        }
    }
}
