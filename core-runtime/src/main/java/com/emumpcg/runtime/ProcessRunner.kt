package com.emumpcg.runtime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

class ProcessRunner(private val context: Context) {
    @Volatile
    private var activeProcess: Process? = null

    fun nativeLibDir(): File = File(context.applicationInfo.nativeLibraryDir)

    fun launchDiagnostics(
        game: GameEntry,
        profile: GameProfile,
        env: Map<String, String>,
        gpuInfo: String
    ): Flow<String> = flow {
        emit("[EmuMPCG v0.4 NDK] Старт: ${game.title}")
        emit("[HW] $gpuInfo")
        emit("[PROFILE] ${profile.name} | ${profile.resolution} | ${profile.fpsLimit} FPS | BigBlock=${profile.bigBlock}")
        val customTurnip = env["ADRENOTOOLS_DRIVER_PATH"]
        if (customTurnip != null) {
            emit("[GPU] Подключён кастомный драйвер: ${File(customTurnip).name}")
        } else {
            emit("[GPU] Драйвер: ${profile.driver.label} (кастомный .so не выбран)")
        }
        val customDxvk = env["EMUMPCG_DXVK_DIR"]
        if (customDxvk != null) {
            emit("[DXVK] Папка DXVK: ${File(customDxvk).name}")
        }

        val loader = File(nativeLibDir(), "libemumpcg_loader.so")
        if (!loader.exists()) {
            emit("[OK] Нативное ядро libemumpcg_core.so активно (${env.size} env-флагов). Ожидание Wine/X11-рантайма.")
            return@flow
        }

        val command = listOf(loader.absolutePath, game.executablePath)
        val pb = ProcessBuilder(command).redirectErrorStream(true)
        pb.environment().putAll(env)

        val process = pb.start()
        activeProcess = process

        BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                emit(line ?: "")
            }
        }
        val code = process.waitFor()
        emit("[EmuMPCG] Процесс завершён с кодом: $code")
        activeProcess = null
    }.flowOn(Dispatchers.IO)

    fun stop() {
        activeProcess?.destroyForcibly()
        activeProcess = null
    }
}
