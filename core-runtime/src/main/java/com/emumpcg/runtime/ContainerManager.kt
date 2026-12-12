package com.emumpcg.runtime

import android.content.Context
import java.io.File

class ContainerManager(context: Context) {
    val rootDir: File = File(context.filesDir, "emumpcg_runtime").apply { mkdirs() }
    val packagesDir: File = File(rootDir, "packages").apply { mkdirs() }
    val containersDir: File = File(rootDir, "containers").apply { mkdirs() }
    val tmpDir: File = File(rootDir, "tmp").apply { mkdirs() }

    fun getContainerDir(gameId: String): File = File(containersDir, gameId).apply { mkdirs() }

    fun getWinePrefixDir(gameId: String): File = File(getContainerDir(gameId), "wineprefix").apply { mkdirs() }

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

    fun totalStorageMb(): Long {
        fun folderSize(file: File): Long {
            if (!file.exists()) return 0L
            if (file.isFile) return file.length()
            return file.listFiles()?.sumOf { folderSize(it) } ?: 0L
        }
        return folderSize(rootDir) / (1024L * 1024L)
    }
}
