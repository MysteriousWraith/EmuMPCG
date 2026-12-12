package com.emumpcg.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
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
import com.emumpcg.x11.NativeCoreBridge
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

data class DeviceTelemetry(
    val model: String,
    val chip: String,
    val gpuInfo: String,
    val cpuInfo: String,
    val tempC: Float,
    val availRamGb: Double,
    val totalRamGb: Double
)

class LauncherStore(private val context: Context) {
    val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val gamesFile = File(context.filesDir, "games.json")
    private val profilesFile = File(context.filesDir, "profiles.json")
    private val liveCatalogFile = File(context.filesDir, "live_catalog.json")
    val containerManager = ContainerManager(context)

    fun readTemperatureC(): Float {
        val ndkTemp = NativeCoreBridge.probeThermalC()
        if (ndkTemp in 18f..95f) return ndkTemp
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return if (tenths > 0) tenths / 10f else 0f
    }

    fun readAvailRamGb(): Double {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
    }

    fun readTelemetry(): DeviceTelemetry {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.ifBlank { Build.HARDWARE }
        } else Build.HARDWARE
        return DeviceTelemetry(
            model = Build.MODEL,
            chip = chip,
            gpuInfo = NativeCoreBridge.probeGpu(),
            cpuInfo = NativeCoreBridge.probeCpu(),
            tempC = readTemperatureC(),
            availRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0),
            totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        )
    }

    fun copyCoverImage(uri: Uri, gameId: String): String? {
        return runCatching {
            val outFile = File(containerManager.coversDir, "cover_${gameId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.img")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
            if (outFile.exists()) outFile.absolutePath else null
        }.getOrNull()
    }

    fun exportProfilesJson(profiles: List<GameProfile>): String = json.encodeToString(profiles)

    fun importProfilesJson(rawJson: String): Result<List<GameProfile>> = runCatching {
        json.decodeFromString<List<GameProfile>>(rawJson)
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
                    dxvkAsync = true,
                    presentMode = "mailbox",
                    box64CallRet = true,
                    shaderCacheEnabled = true,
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
                    dxvkAsync = true,
                    presentMode = "fifo",
                    box64CallRet = true,
                    shaderCacheEnabled = true,
                    cpuAffinity = CpuAffinityPreset.ALL_CORES,
                    tuDebug = "noconform",
                    fpsLimit = 60,
                    showHud = true
                ),
                GameProfile(
                    id = "heavy_3d",
                    name = "Heavy 3D (Unreal / DX11-12)",
                    resolution = "960x544",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "2.4.1",
                    box64Preset = Box64Preset.PERFORMANCE,
                    bigBlock = 3,
                    fastNan = true,
                    fastRound = true,
                    esync = true,
                    dxvkAsync = true,
                    presentMode = "mailbox",
                    box64CallRet = true,
                    shaderCacheEnabled = true,
                    cpuAffinity = CpuAffinityPreset.PERF_CORES,
                    tuDebug = "noconform,sysmem",
                    fpsLimit = 60,
                    showHud = true
                ),
                GameProfile(
                    id = "retro_2d",
                    name = "Unity / DX9 / 2D Light",
                    resolution = "1280x720",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "1.10.3",
                    box64Preset = Box64Preset.COMPATIBILITY,
                    bigBlock = 2,
                    fastNan = false,
                    fastRound = false,
                    esync = true,
                    dxvkAsync = true,
                    presentMode = "fifo",
                    box64CallRet = false,
                    shaderCacheEnabled = true,
                    cpuAffinity = CpuAffinityPreset.ALL_CORES,
                    tuDebug = "noconform",
                    fpsLimit = 60,
                    showHud = true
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
                    displayPath = "C:\\windows\\system32\\winecfg.exe",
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
        } else emptyList()

        val fallback = listOf(
            RuntimePackage(
                id = "mrpurple_t31v2",
                name = "Turnip Mr. Purple T31v2-toasted (A6xx/A7xx/A8xx)",
                version = "27.0.0-T31v2",
                author = "Mr. Purple",
                type = PackageType.DRIVER,
                downloadUrl = "https://github.com/MrPurple666/purple-turnip/releases/download/vturnip_mrpurple_T31v2-toasted.adpkg/turnip_mrpurple_T31v2-toasted.adpkg.zip",
                sizeMb = 4
            ),
            RuntimePackage(
                id = "dxvk_2_4_1",
                name = "DXVK 2.4.1 Official (DX9–DX11 -> Vulkan)",
                version = "2.4.1",
                author = "Official",
                type = PackageType.DXVK,
                downloadUrl = "https://github.com/doitsujin/dxvk/releases/download/v2.4.1/dxvk-2.4.1.tar.gz",
                sizeMb = 14
            ),
            RuntimePackage(
                id = "dxvk_1_10_3",
                name = "DXVK 1.10.3 Legacy (Старые игры)",
                version = "1.10.3",
                author = "Official",
                type = PackageType.DXVK,
                downloadUrl = "https://github.com/doitsujin/dxvk/releases/download/v1.10.3/dxvk-1.10.3.tar.gz",
                sizeMb = 12
            )
        )

        val merged = (cached + fallback).distinctBy { it.id }
        return merged.map { pkg ->
            val installed = containerManager.isPackageInstalled(pkg)
            pkg.copy(
                installed = installed,
                installedMeta = if (installed) containerManager.readPackageMeta(pkg) else ""
            )
        }
    }
}
