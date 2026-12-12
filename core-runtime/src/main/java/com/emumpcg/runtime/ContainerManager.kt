package com.emumpcg.runtime

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ContainerSummary(
    val gameId: String,
    val sizeMb: Long,
    val shaderCacheMb: Long,
    val system32DllCount: Int,
    val syswow64DllCount: Int,
    val hasLaunchScript: Boolean,
    val hasVulkanIcd: Boolean,
    val wineBinaryPath: String?,
    val translatorBinaryPath: String?
)

class ContainerManager(private val context: Context) {
    val rootDir: File = File(context.filesDir, "emumpcg_runtime").apply { mkdirs() }
    val packagesDir: File = File(rootDir, "packages").apply { mkdirs() }
    val containersDir: File = File(rootDir, "containers").apply { mkdirs() }
    val coversDir: File = File(rootDir, "covers").apply { mkdirs() }
    val tmpDir: File = File(rootDir, "tmp").apply { mkdirs() }

    fun getContainerDir(gameId: String): File = File(containersDir, gameId).apply { mkdirs() }

    fun getShaderCacheDir(gameId: String): File = File(getContainerDir(gameId), "shader_cache").apply { mkdirs() }

    fun clearShaderCache(gameId: String): Long {
        val dir = getShaderCacheDir(gameId)
        val freed = folderSizeBytes(dir)
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()
        return freed / (1024L * 1024L)
    }

    fun getWinePrefixDir(gameId: String): File {
        val prefix = File(getContainerDir(gameId), "wineprefix").apply { mkdirs() }
        val driveC = File(prefix, "drive_c").apply { mkdirs() }
        File(driveC, "windows/system32").mkdirs()
        File(driveC, "windows/syswow64").mkdirs()
        File(driveC, "Program Files").mkdirs()
        File(driveC, "users/emumpcg/Documents").mkdirs()
        File(driveC, "users/emumpcg/AppData/Roaming").mkdirs()
        File(driveC, "users/emumpcg/AppData/Local").mkdirs()
        return prefix
    }

    fun getDriveCDir(gameId: String): File = File(getWinePrefixDir(gameId), "drive_c")

    fun getLaunchScriptFile(gameId: String): File = File(getContainerDir(gameId), "launch.sh")

    fun getVulkanIcdFile(gameId: String): File = File(getContainerDir(gameId), "vk_icd.json")

    fun writeVulkanIcdJson(gameId: String, driverSoPath: String): File {
        val escaped = driverSoPath.replace("\\", "\\\\").replace("\"", "\\\"")
        val json = """
            {
              "file_format_version": "1.0.0",
              "ICD": {
                "library_path": "$escaped",
                "api_version": "1.3.296"
              }
            }
        """.trimIndent()
        val icdFile = getVulkanIcdFile(gameId)
        icdFile.writeText(json + "\n")
        return icdFile
    }

    fun findRuntimeLibraryDirs(): List<String> {
        val dirs = linkedSetOf<String>()
        packagesDir.listFiles()?.forEach { pkgDir ->
            if (pkgDir.isDirectory && (pkgDir.name.startsWith("wine_") || pkgDir.name.startsWith("translator_"))) {
                pkgDir.walkTopDown()
                    .filter { it.isDirectory && (it.name == "lib" || it.name == "lib64" || it.name == "x86_64-linux-gnu") }
                    .forEach { dirs.add(it.absolutePath) }
            }
        }
        return dirs.toList()
    }

    fun makeRuntimeBinariesExecutable(): Int {
        var count = 0
        packagesDir.listFiles()?.forEach { pkgDir ->
            if (pkgDir.isDirectory && (pkgDir.name.startsWith("wine_") || pkgDir.name.startsWith("translator_"))) {
                pkgDir.walkTopDown()
                    .filter { it.isFile && (it.parentFile?.name == "bin" || it.name in setOf("wine", "wine64", "wineserver", "box64", "FEXInterpreter")) }
                    .forEach { bin ->
                        if (bin.setExecutable(true, false)) count++
                    }
            }
        }
        return count
    }

    fun writeLaunchScript(game: GameEntry, profile: GameProfile, env: Map<String, String>): File {
        val wineBin = findInstalledWineBinary() ?: "wine64"
        val translatorBin = findInstalledTranslatorBinary() ?: "box64"
        val script = buildString {
            appendLine("#!/system/bin/sh")
            appendLine("# EmuMPCG v0.7 Auto-Generated Launch Script for ${game.title}")
            env.forEach { (k, v) ->
                val escaped = v.replace("\"", "\\\"")
                appendLine("export $k=\"$escaped\"")
            }
            appendLine("taskset -c ${profile.cpuAffinity.mask} \"$translatorBin\" \"$wineBin\" \"${game.executablePath}\" ${game.arguments}".trim())
        }
        val file = getLaunchScriptFile(game.id)
        file.writeText(script)
        file.setExecutable(true, false)
        return file
    }

    fun backupSavesToDownloads(gameId: String, gameTitle: String): Result<String> = runCatching {
        val userDir = File(getDriveCDir(gameId), "users/emumpcg")
        if (!userDir.exists()) userDir.mkdirs()

        val safeTitle = gameTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "game" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val zipName = "EmuMPCG_Saves_${safeTitle}_$stamp.zip"

        val tmpZip = File(tmpDir, zipName)
        var fileCount = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip))).use { zos ->
            userDir.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(userDir).path.replace("\\", "/")
                zos.putNextEntry(ZipEntry(rel))
                FileInputStream(f).use { it.copyTo(zos) }
                zos.closeEntry()
                fileCount++
            }
            if (fileCount == 0) {
                zos.putNextEntry(ZipEntry("README_SAVES.txt"))
                zos.write("Папка сохранений для $gameTitle пока пуста.\n".toByteArray())
                zos.closeEntry()
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, zipName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EmuMPCG_Saves")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Не удалось создать файл в Download/EmuMPCG_Saves")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tmpZip).use { it.copyTo(out) }
            }
            tmpZip.delete()
            "Download/EmuMPCG_Saves/$zipName ($fileCount файлов)"
        } else {
            val savesDir = File(context.getExternalFilesDir(null), "EmuMPCG_Saves").apply { mkdirs() }
            val dest = File(savesDir, zipName)
            tmpZip.copyTo(dest, overwrite = true)
            tmpZip.delete()
            "${dest.absolutePath} ($fileCount файлов)"
        }
    }

    fun deployDllsToContainer(gameId: String, profile: GameProfile): Int {
        val prefix = getWinePrefixDir(gameId)
        val sys32 = File(prefix, "drive_c/windows/system32")
        val syswow64 = File(prefix, "drive_c/windows/syswow64")
        var copied = 0

        val sourceDirs = listOfNotNull(
            getPackageDirById(PackageType.DXVK, profile.selectedDxvkId),
            getPackageDirById(PackageType.VKD3D, profile.selectedVkd3dId)
        )

        for (srcDir in sourceDirs) {
            srcDir.walkTopDown().filter { it.isFile && it.name.endsWith(".dll", ignoreCase = true) }.forEach { dll ->
                val parentLower = dll.parentFile?.name?.lowercase() ?: ""
                val destDir = when {
                    "x32" in parentLower || "syswow64" in parentLower || "i386" in parentLower -> syswow64
                    else -> sys32
                }
                dll.copyTo(File(destDir, dll.name), overwrite = true)
                copied++
            }
        }
        return copied
    }

    fun resetContainer(gameId: String) {
        val dir = getContainerDir(gameId)
        if (dir.exists()) dir.deleteRecursively()
        getWinePrefixDir(gameId)
    }

    fun findInstalledWineBinary(): String? {
        return packagesDir.walkTopDown()
            .firstOrNull { it.isFile && (it.name == "wine64" || it.name == "wine") }
            ?.absolutePath
    }

    fun findInstalledTranslatorBinary(): String? {
        return packagesDir.walkTopDown()
            .firstOrNull { it.isFile && (it.name == "box64" || it.name == "FEXInterpreter") }
            ?.absolutePath
    }

    fun inspectContainer(gameId: String): ContainerSummary {
        val prefix = getWinePrefixDir(gameId)
        val sys32 = File(prefix, "drive_c/windows/system32")
        val syswow64 = File(prefix, "drive_c/windows/syswow64")
        val cacheDir = getShaderCacheDir(gameId)
        return ContainerSummary(
            gameId = gameId,
            sizeMb = folderSizeBytes(getContainerDir(gameId)) / (1024L * 1024L),
            shaderCacheMb = folderSizeBytes(cacheDir) / (1024L * 1024L),
            system32DllCount = sys32.listFiles()?.count { it.name.endsWith(".dll", ignoreCase = true) } ?: 0,
            syswow64DllCount = syswow64.listFiles()?.count { it.name.endsWith(".dll", ignoreCase = true) } ?: 0,
            hasLaunchScript = getLaunchScriptFile(gameId).exists(),
            hasVulkanIcd = getVulkanIcdFile(gameId).exists(),
            wineBinaryPath = findInstalledWineBinary(),
            translatorBinaryPath = findInstalledTranslatorBinary()
        )
    }

    fun getPackageDir(pkg: RuntimePackage): File {
        val safeId = pkg.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(packagesDir, "${pkg.type.name.lowercase()}_$safeId")
    }

    fun getPackageDirById(type: PackageType, id: String): File? {
        if (id.isBlank()) return null
        val safeId = id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(packagesDir, "${type.name.lowercase()}_$safeId")
        return if (dir.exists()) dir else null
    }

    fun findPrimarySoPath(dir: File?): String? {
        if (dir == null || !dir.exists()) return null
        return dir.walkTopDown()
            .firstOrNull { it.isFile && it.name.endsWith(".so") && it.name.contains("vulkan", ignoreCase = true) }
            ?.absolutePath
            ?: dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".so") }?.absolutePath
    }

    fun isPackageInstalled(pkg: RuntimePackage): Boolean {
        val dir = getPackageDir(pkg)
        return dir.exists() && (dir.listFiles()?.isNotEmpty() == true)
    }

    fun readPackageMeta(pkg: RuntimePackage): String {
        val metaFile = File(getPackageDir(pkg), ".emumpcg_meta")
        return if (metaFile.exists()) metaFile.readText().trim() else ""
    }

    fun removePackage(pkg: RuntimePackage): Boolean {
        val dir = getPackageDir(pkg)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    fun totalStorageMb(): Long = folderSizeBytes(rootDir) / (1024L * 1024L)

    private fun folderSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { folderSizeBytes(it) } ?: 0L
    }
}
