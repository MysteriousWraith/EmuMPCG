package com.emumpcg.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object PackageDownloader {

    suspend fun downloadAndInstall(
        urlString: String,
        targetDir: File,
        tmpDir: File,
        onProgress: (Float, String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(0f, "Подключение к серверу...")
            val ext = when {
                urlString.endsWith(".zip", ignoreCase = true) -> ".zip"
                urlString.endsWith(".tar.gz", ignoreCase = true) -> ".tar.gz"
                urlString.endsWith(".tar.zst", ignoreCase = true) -> ".tar.zst"
                else -> ".bin"
            }
            val tmpFile = File(tmpDir, "pkg_${System.currentTimeMillis()}$ext")
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "EmuMPCG-Android/0.3")
            }

            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    error("HTTP $code при загрузке пакета")
                }

                val totalBytes = connection.contentLengthLong
                var downloaded = 0L

                BufferedInputStream(connection.inputStream).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.85f)
                                onProgress(pct, "Загрузка: ${downloaded / 1024} / ${totalBytes / 1024} КБ")
                            } else {
                                onProgress(0.45f, "Загрузка: ${downloaded / 1024} КБ")
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }

            onProgress(0.9f, "Установка пакета...")
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            if (ext == ".zip") {
                val canonicalTarget = targetDir.canonicalPath
                ZipInputStream(BufferedInputStream(tmpFile.inputStream())).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val outFile = File(targetDir, entry.name)
                        if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                            error("Небезопасный путь в архиве: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                tmpFile.delete()
            } else {
                tmpFile.copyTo(File(targetDir, "archive$ext"), overwrite = true)
                tmpFile.delete()
            }

            File(targetDir, ".installed").writeText("source=$urlString\n")
            onProgress(1f, "Установлено")
        }
    }
}
