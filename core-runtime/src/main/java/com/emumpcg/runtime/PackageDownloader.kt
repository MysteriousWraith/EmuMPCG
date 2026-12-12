package com.emumpcg.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

object PackageDownloader {

    suspend fun downloadAndInstall(
        urlString: String,
        targetDir: File,
        tmpDir: File,
        onProgress: (Float, String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(0f, "Подключение к GitHub...")
            val fileName = urlString.substringAfterLast("/").substringBefore("?").ifBlank { "package.zip" }
            val tmpFile = File(tmpDir, "dl_${System.currentTimeMillis()}_$fileName")

            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "EmuMPCG-Android/0.5")
            }

            try {
                val code = connection.responseCode
                if (code !in 200..299) error("HTTP $code при скачивании")

                val totalBytes = connection.contentLengthLong
                var downloaded = 0L

                BufferedInputStream(connection.inputStream).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.8f)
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

            onProgress(0.85f, "Распаковка ($fileName)...")
            val metaSummary = ArchiveExtractor.extractArchive(tmpFile, targetDir)
            tmpFile.delete()

            File(targetDir, ".emumpcg_meta").writeText(metaSummary)
            onProgress(1f, "Готово: $metaSummary")
            metaSummary
        }
    }

    suspend fun importLocalStream(
        inputStream: InputStream,
        fileName: String,
        targetDir: File,
        tmpDir: File,
        onProgress: (Float, String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(0.25f, "Копирование $fileName...")
            val tmpFile = File(tmpDir, "import_${System.currentTimeMillis()}_$fileName")
            inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output, 32 * 1024)
                }
            }
            onProgress(0.7f, "Распаковка $fileName...")
            val metaSummary = ArchiveExtractor.extractArchive(tmpFile, targetDir)
            tmpFile.delete()
            File(targetDir, ".emumpcg_meta").writeText(metaSummary)
            onProgress(1f, "Импортировано: $metaSummary")
            metaSummary
        }
    }
}
