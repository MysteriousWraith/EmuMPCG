package com.emumpcg.runtime

import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object ArchiveExtractor {

    fun extractArchive(archiveFile: File, targetDir: File): String {
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        val name = archiveFile.name.lowercase()
        val magic = readMagic(archiveFile)

        when {
            // ZIP or AdrenoTools .adpkg.zip
            magic.size >= 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() -> {
                extractZip(archiveFile, targetDir)
            }
            // ZSTD (.tar.zst / .tzst / .wcp compressed with zstd)
            magic.size >= 4 && magic[0] == 0x28.toByte() && magic[1] == 0xB5.toByte() &&
                magic[2] == 0x2F.toByte() && magic[3] == 0xFD.toByte() -> {
                ZstdInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zstdIn ->
                    extractTarStream(zstdIn, targetDir)
                }
            }
            // XZ (.tar.xz / .txz / .wcp compressed with xz)
            magic.size >= 6 && magic[0] == 0xFD.toByte() && magic[1] == 0x37.toByte() &&
                magic[2] == 0x7A.toByte() && magic[3] == 0x58.toByte() -> {
                XZInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { xzIn ->
                    extractTarStream(xzIn, targetDir)
                }
            }
            // GZIP (.tar.gz / .tgz)
            magic.size >= 2 && magic[0] == 0x1F.toByte() && magic[1] == 0x8B.toByte() -> {
                GzipCompressorInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { gzIn ->
                    extractTarStream(gzIn, targetDir)
                }
            }
            name.endsWith(".zip") -> extractZip(archiveFile, targetDir)
            else -> {
                archiveFile.copyTo(File(targetDir, archiveFile.name), overwrite = true)
            }
        }

        return inspectExtractedPackage(targetDir)
    }

    private fun readMagic(file: File): ByteArray {
        val buf = ByteArray(8)
        FileInputStream(file).use { fis ->
            val n = fis.read(buf)
            return if (n > 0) buf.copyOf(n) else ByteArray(0)
        }
    }

    private fun extractZip(zipFile: File, targetDir: File) {
        val canonicalTarget = targetDir.canonicalPath
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                    error("Небезопасный путь в ZIP: ${entry.name}")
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
    }

    private fun extractTarStream(input: java.io.InputStream, targetDir: File) {
        val canonicalTarget = targetDir.canonicalPath
        TarArchiveInputStream(input).use { tis ->
            var entry = tis.nextEntry
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                    error("Небезопасный путь в TAR: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else if (!entry.isSymbolicLink && !entry.isLink) {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos -> tis.copyTo(fos) }
                    if ((entry.mode and 0b001000000) != 0) {
                        outFile.setExecutable(true, false)
                    }
                }
                entry = tis.nextEntry
            }
        }
    }

    fun inspectExtractedPackage(dir: File): String {
        val metaJson = dir.walkTopDown().firstOrNull { it.name == "meta.json" }
        val profileJson = dir.walkTopDown().firstOrNull { it.name == "profile.json" }
        val soFiles = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.toList()
        val dllFiles = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".dll", ignoreCase = true) }.toList()

        return buildString {
            if (metaJson != null) append("AdrenoTools (meta.json) • ")
            if (profileJson != null) append("WCP (profile.json) • ")
            if (soFiles.isNotEmpty()) append("${soFiles.size} .so ")
            if (dllFiles.isNotEmpty()) append("${dllFiles.size} .dll ")
            if (isEmpty()) append("Файлов: ${dir.walkTopDown().count { it.isFile }}")
        }.trim()
    }
}
