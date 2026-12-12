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
        emit("[EmuMPCG v0.2] Запуск: ${game.title}")
        emit("[EmuMPCG] EXE: ${game.executablePath}")
        emit("[EmuMPCG] Профиль: ${profile.name} (${profile.resolution}, ${profile.driver.label})")
        emit("[EmuMPCG] nativeLibraryDir: ${nativeLibDir().absolutePath}")

        val loader = File(nativeLibDir(), "libemumpcg_loader.so")
        if (!loader.exists()) {
            emit("[WARN] Нативный загрузчик libemumpcg_loader.so будет подключён на этапе v0.3.")
            emit("[INFO] Переменные окружения (${env.size} шт.):")
            env.forEach { (k, v) -> emit("  $k=$v") }
            emit("[OK] Среда и ввод готовы. Попробуй сенсорные кнопки или геймпад.")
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
