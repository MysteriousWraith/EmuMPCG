package com.emumpcg.runtime

import android.content.Context
import java.io.File

data class ContainerSummary(
    val gameId: String,
    val sizeMb: Long,
    val system32DllCount: Int,
    val syswow64DllCount: Int,
    val hasLaunchScript: Boolean,
    val wineBinaryPath: String?,
    val translatorBinaryPath: String?
)

class ContainerManager(context: Context) {
    val rootDir: File = File(context.filesDir, "emumpcg_runtime").apply { mkdirs() }
    val packagesDir: File = File(rootDir, "packages").apply { mkdirs() }
    val containersDir: File = File(rootDir, "containers").apply { mkdirs() }
    val coversDir: File = File(rootDir, "covers").apply { mkdirs() }
    val tmpDir: File = File(rootDir, "tmp").apply { mkdirs() }

    fun getContainerDir(gameId: String): File = File(containersDir, gameId).apply { mkdirs() }

    fun getWinePrefixDir(gameId: String): File {
        val prefix = File(getContainerDir(gameId), "wineprefix").apply { mkdirs() }
        val driveC = File(prefix, "drive_c").apply { mkdirs() }
        File(driveC, "windows/system32").mkdirs()
        File(driveC, "windows/syswow64").mkdirs()
        File(driveC, "Program Files").mkdirs()
        File(driveC, "users/emumpcg/Documents").mkdirs()
        return prefix
    }

    fun getLaunchScriptFile(gameId: String): File = File(getContainerDir(gameId), "launch.sh")

    fun writeLaunchScript(game: GameEntry, profile: GameProfile, env: Map<String, String>): File {
        val wineBin = findInstalledWineBinary() ?: "wine64"
        val translatorBin = findInstalledTranslatorBinary() ?: "box64"
        val script = buildString {
            appendLine("#!/system/bin/sh")
            appendLine("# EmuMPCG v0.5 Auto-Generated Launch Script for ${game.title}")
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
        return ContainerSummary(
            gameId = gameId,
            sizeMb = folderSizeBytes(getContainerDir(gameId)) / (1024L * 1024L),
            system32DllCount = sys32.listFiles()?.count { it.name.endsWith(".dll", ignoreCase = true) } ?: 0,
            syswow64DllCount = syswow64.listFiles()?.count { it.name.endsWith(".dll", ignoreCase = true) } ?: 0,
            hasLaunchScript = getLaunchScriptFile(gameId).exists(),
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
