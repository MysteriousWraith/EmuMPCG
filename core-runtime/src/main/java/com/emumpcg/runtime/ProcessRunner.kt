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
        env: Map<String, String>
    ): Flow<String> = flow {
        emit("[EmuMPCG v0.3] Старт сессии: ${game.title}")
        emit("[EmuMPCG] Профиль: ${profile.name} | ${profile.resolution} | ${profile.fpsLimit} FPS")
        emit("[EmuMPCG] CPU Affinity: ${profile.cpuAffinity.label} | BigBlock=${profile.bigBlock}")
        emit("[EmuMPCG] Драйвер: ${profile.driver.label} (TU_DEBUG=${profile.tuDebug})")

        val loader = File(nativeLibDir(), "libemumpcg_loader.so")
        if (!loader.exists()) {
            emit("[INFO] Нативный слой Wine+Box64+X11 подключается в v0.4.")
            emit("[OK] Среда готова (${env.size} env-флагов). Тестируй стик, тачпад мыши и редактор кнопок!")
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
