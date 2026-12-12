package com.emumpcg.launcher.data

import android.content.Context
import com.emumpcg.runtime.Box64Preset
import com.emumpcg.runtime.ContainerManager
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.GraphicsDriver
import com.emumpcg.runtime.PackageType
import com.emumpcg.runtime.RuntimePackage
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class LauncherStore(context: Context) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val gamesFile = File(context.filesDir, "games.json")
    private val profilesFile = File(context.filesDir, "profiles.json")
    val containerManager = ContainerManager(context)

    fun loadProfiles(): List<GameProfile> {
        if (!profilesFile.exists()) {
            val defaults = listOf(
                GameProfile(
                    id = "snapdragon_balanced",
                    name = "Snapdragon 8s — Balanced",
                    resolution = "1280x720",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "2.4.1",
                    box64Preset = Box64Preset.BALANCED,
                    fpsLimit = 60,
                    showHud = true
                ),
                GameProfile(
                    id = "max_perf",
                    name = "Max Performance (Turnip)",
                    resolution = "960x544",
                    driver = GraphicsDriver.TURNIP,
                    dxvkVersion = "2.4.1",
                    box64Preset = Box64Preset.PERFORMANCE,
                    fpsLimit = 120,
                    showHud = true
                ),
                GameProfile(
                    id = "retro_2d",
                    name = "2D / Retro Light",
                    resolution = "1280x720",
                    driver = GraphicsDriver.VIRGL,
                    dxvkVersion = "1.10.3",
                    box64Preset = Box64Preset.COMPATIBILITY,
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
                    profileId = "snapdragon_balanced"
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

    fun loadCatalogPackages(): List<RuntimePackage> {
        val base = listOf(
            RuntimePackage(
                id = "turnip_adreno",
                name = "Mesa Turnip Adreno Driver",
                version = "25.0.0",
                type = PackageType.DRIVER,
                downloadUrl = "https://github.com/K11MCH1/AdrenoToolsDrivers/releases/latest/download/turnip.zip",
                sizeMb = 6
            ),
            RuntimePackage(
                id = "dxvk_2_4_1",
                name = "DXVK (DX9–DX11 -> Vulkan)",
                version = "2.4.1",
                type = PackageType.DXVK,
                downloadUrl = "https://github.com/doitsujin/dxvk/releases/download/v2.4.1/dxvk-2.4.1.tar.gz",
                sizeMb = 14
            ),
            RuntimePackage(
                id = "box64_arm64",
                name = "Box64 Dynarec ARM64",
                version = "0.3.2",
                type = PackageType.BOX64,
                downloadUrl = "https://github.com/ptitSeb/box64/releases",
                sizeMb = 9
            ),
            RuntimePackage(
                id = "wine_bionic",
                name = "Wine 9.22 (Bionic ARM64)",
                version = "9.22",
                type = PackageType.WINE,
                downloadUrl = "https://github.com/MysteriousWraith/EmuMPCG/releases",
                sizeMb = 148
            )
        )
        return base.map { pkg ->
            pkg.copy(installed = containerManager.isPackageInstalled(pkg))
        }
    }
}
