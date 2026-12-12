package com.emumpcg.runtime

import java.io.File

object EnvBuilder {
    fun buildEnvironment(
        game: GameEntry,
        profile: GameProfile,
        winePrefix: File,
        tmpDir: File,
        display: String = ":0"
    ): Map<String, String> {
        val env = linkedMapOf(
            "DISPLAY" to display,
            "WINEPREFIX" to winePrefix.absolutePath,
            "TMPDIR" to tmpDir.absolutePath,
            "WINEESYNC" to if (profile.esync) "1" else "0",
            "WINEFSYNC" to "0",
            "BOX64_DYNAREC" to "1",
            "BOX64_DYNAREC_SAFEFLAGS" to profile.box64Preset.dynarecSafeFlags.toString(),
            "BOX64_DYNAREC_STRONGMEM" to profile.box64Preset.strongMem.toString(),
            "BOX64_DYNAREC_BIGBLOCK" to profile.bigBlock.toString(),
            "BOX64_DYNAREC_FASTNAN" to if (profile.fastNan) "1" else "0",
            "BOX64_DYNAREC_FASTROUND" to if (profile.fastRound) "1" else "0",
            "BOX64_NOBANNER" to "1",
            "DXVK_FRAME_RATE" to profile.fpsLimit.toString(),
            "MESA_LOADER_DRIVER_OVERRIDE" to if (profile.driver == GraphicsDriver.TURNIP) "kgsl" else "zink",
            "TU_DEBUG" to profile.tuDebug,
            "EMUMPCG_CPU_AFFINITY" to profile.cpuAffinity.mask,
            "EMUMPCG_RESOLUTION" to profile.resolution,
            "EMUMPCG_DXVK_VERSION" to profile.dxvkVersion,
            "EMUMPCG_GAME_EXE" to game.executablePath
        )

        if (profile.showHud) {
            env["DXVK_HUD"] = "fps,devinfo,memory,frametimes"
        }

        profile.extraEnv.forEach { (k, v) ->
            if (k.isNotBlank()) env[k.trim()] = v
        }
        return env
    }
}
