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

    fun launchSession(
        game: GameEntry,
        profile: GameProfile,
        containerManager: ContainerManager,
        env: Map<String, String>,
        gpuInfo: String
    ): Flow<String> = flow {
        emit("[EmuMPCG v0.6] Инициализация контейнера: ${game.title}")
        emit("[HW] $gpuInfo")
        emit("[PROFILE] ${profile.name} | ${profile.resolution} | ${profile.fpsLimit} FPS | BigBlock=${profile.bigBlock} | Async=${profile.dxvkAsync}")

        val deployedDlls = containerManager.deployDllsToContainer(game.id, profile)
        if (deployedDlls > 0) {
            emit("[DRIVE_C] Внедрено $deployedDlls DLL (DXVK/VKD3D) в drive_c/windows/")
        }

        val launchScript = containerManager.writeLaunchScript(game, profile, env)
        emit("[SCRIPT] Сгенерирован: ${launchScript.name}")

        val customTurnip = env["ADRENOTOOLS_DRIVER_PATH"]
        if (customTurnip != null) {
            emit("[GPU] Кастомный драйвер: ${File(customTurnip).name}")
        }

        val wineBin = containerManager.findInstalledWineBinary()
        val translatorBin = containerManager.findInstalledTranslatorBinary()
        emit("[RUNTIME] Wine: ${wineBin?.let { File(it).name } ?: "не установлен (скачай WCP Wine в Драйверах)"}")
        emit("[RUNTIME] Translator: ${translatorBin?.let { File(it).name } ?: "не установлен (скачай Box64/FEX в Драйверах)"}")

        if (wineBin == null) {
            emit("[READY] Контейнер drive_c и launch.sh готовы. Установи WCP Wine/Proton во вкладке «Драйверы» или открой Termux:X11.")
            return@flow
        }

        emit("[EXEC] Попытка запуска через $wineBin...")
        try {
            val cmd = if (translatorBin != null) {
                listOf(translatorBin, wineBin, game.executablePath)
            } else {
                listOf(wineBin, game.executablePath)
            }
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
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
            emit("[EXEC] Завершено с кодом: $code")
        } catch (e: Exception) {
            emit("[EXEC-INFO] Прямой execve ограничен Android SELinux (${e.message}). Используй команду Termux из вкладки «Диск C:».")
        } finally {
            activeProcess = null
        }
    }.flowOn(Dispatchers.IO)

    fun stop() {
        activeProcess?.destroyForcibly()
        activeProcess = null
    }
}
