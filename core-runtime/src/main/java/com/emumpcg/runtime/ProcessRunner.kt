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
        gpuInfo: String,
        elfInspector: (String) -> String = { "ELF" }
    ): Flow<String> = flow {
        emit("[EmuMPCG v0.7] Автономная сессия: ${game.title}")
        emit("[HW] $gpuInfo")
        emit("[PROFILE] ${profile.name} | ${profile.resolution} | ${profile.fpsLimit} FPS | BB=${profile.bigBlock} | Async=${profile.dxvkAsync}")

        val deployedDlls = containerManager.deployDllsToContainer(game.id, profile)
        if (deployedDlls > 0) {
            emit("[DRIVE_C] Внедрено $deployedDlls DLL (DXVK/VKD3D) в drive_c/windows/")
        }

        val launchScript = containerManager.writeLaunchScript(game, profile, env)
        emit("[SCRIPT] Сгенерирован: ${launchScript.name} (DISPLAY=${env["DISPLAY"] ?: ":0"})")

        val vkIcd = env["VK_ICD_FILENAMES"]
        if (vkIcd != null) {
            emit("[VULKAN-ICD] Манифест vk_icd.json подключён -> ${File(env["ADRENOTOOLS_DRIVER_PATH"] ?: "").name}")
        }

        val chmodCount = containerManager.makeRuntimeBinariesExecutable()
        if (chmodCount > 0) {
            emit("[BIN] Права +x выданы для $chmodCount бинарников рантайма")
        }

        val wineBin = containerManager.findInstalledWineBinary()
        val translatorBin = containerManager.findInstalledTranslatorBinary()
        emit("[RUNTIME] Wine: ${wineBin?.let { "${File(it).name} [${elfInspector(it)}]" } ?: "не установлен (жми «Установить движок» в Диске C:)"}")
        emit("[RUNTIME] Translator: ${translatorBin?.let { "${File(it).name} [${elfInspector(it)}]" } ?: "не установлен"}")

        if (wineBin == null) {
            emit("[READY] X11-мост и контейнер готовы. Установи движок Wine + Box64 во вкладке «Диск C:».")
            return@flow
        }

        emit("[EXEC] Запуск процесса: ${File(wineBin).name}...")
        try {
            val cmd = if (translatorBin != null) {
                listOf(translatorBin, wineBin, game.executablePath)
            } else {
                listOf(wineBin, game.executablePath)
            }
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.directory(containerManager.getDriveCDir(game.id))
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
            emit("[EXEC] Процесс завершился с кодом: $code")
        } catch (e: Exception) {
            emit("[EXEC-INFO] Android 15 SELinux ограничил прямой execve (${e.message}). В v0.8 подключим proot/bionic-обёртку в nativeLibraryDir.")
        } finally {
            activeProcess = null
        }
    }.flowOn(Dispatchers.IO)

    fun stop() {
        activeProcess?.destroyForcibly()
        activeProcess = null
    }
}
