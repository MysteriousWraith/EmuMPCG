package com.emumpcg.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

object DriverCatalogFetcher {

    private data class RepoSource(
        val apiUrl: String,
        val defaultType: PackageType,
        val author: String,
        val prefix: String,
        val multiAsset: Boolean = false
    )

    private val sources = listOf(
        // 1. Mr. Purple Turnip Drivers (Unified A6XX/A7XX/A8XX — T28/T29/T30/T31)
        RepoSource(
            apiUrl = "https://api.github.com/repos/MrPurple666/purple-turnip/releases?per_page=8",
            defaultType = PackageType.DRIVER,
            author = "Mr. Purple",
            prefix = "mrpurple"
        ),
        // 2. StevenMXZ Adreno Tools Drivers (Mesa 26/27 & Gen8)
        RepoSource(
            apiUrl = "https://api.github.com/repos/StevenMXZ/Adreno-Tools-Drivers/releases?per_page=6",
            defaultType = PackageType.DRIVER,
            author = "StevenMXZ",
            prefix = "stevenmxz"
        ),
        // 3. K11MCH1 (Kimchi) AdrenoToolsDrivers
        RepoSource(
            apiUrl = "https://api.github.com/repos/K11MCH1/AdrenoToolsDrivers/releases?per_page=6",
            defaultType = PackageType.DRIVER,
            author = "K11MCH1",
            prefix = "kimchi"
        ),
        // 4. Weab-chan Turnip CI (Patched Mesa builds)
        RepoSource(
            apiUrl = "https://api.github.com/repos/Weab-chan/freedreno_turnip-CI/releases?per_page=5",
            defaultType = PackageType.DRIVER,
            author = "Weab-chan",
            prefix = "weabchan"
        ),
        // 5. Arihany Winlator WCP Hub (DXVK-GPLAsync, DXVK-Sarek, FEXCore, Wine/Proton .wcp)
        RepoSource(
            apiUrl = "https://api.github.com/repos/Arihany/WinlatorWCPHub/releases?per_page=4",
            defaultType = PackageType.DXVK,
            author = "WCP Hub",
            prefix = "wcphub",
            multiAsset = true
        ),
        // 6. Official DXVK
        RepoSource(
            apiUrl = "https://api.github.com/repos/doitsujin/dxvk/releases?per_page=4",
            defaultType = PackageType.DXVK,
            author = "Official",
            prefix = "dxvk"
        ),
        // 7. Official VKD3D-Proton
        RepoSource(
            apiUrl = "https://api.github.com/repos/HansKristian-Work/vkd3d-proton/releases?per_page=3",
            defaultType = PackageType.VKD3D,
            author = "Official",
            prefix = "vkd3d"
        )
    )

    suspend fun fetchLivePackages(): Result<List<RuntimePackage>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = mutableListOf<RuntimePackage>()
            for (src in sources) {
                val jsonText = httpGet(src.apiUrl) ?: continue
                val arr = JSONArray(jsonText)
                for (i in 0 until arr.length()) {
                    val rel = arr.getJSONObject(i)
                    val tag = rel.optString("tag_name", "latest")
                    val relName = rel.optString("name", tag).ifBlank { tag }
                    val assets = rel.optJSONArray("assets") ?: continue
                    var addedFromRelease = 0
                    for (j in 0 until assets.length()) {
                        val asset = assets.getJSONObject(j)
                        val assetName = asset.optString("name", "")
                        val url = asset.optString("browser_download_url", "")
                        val sizeBytes = asset.optLong("size", 0L)
                        val lower = assetName.lowercase()
                        val validExt = lower.endsWith(".zip") || lower.endsWith(".tar.gz") ||
                            lower.endsWith(".tar.xz") || lower.endsWith(".tar.zst") || lower.endsWith(".wcp")
                        if (!validExt || url.isBlank()) continue

                        val resolvedType = classifyAssetType(lower, src.defaultType)
                        val cleanName = assetName
                            .removeSuffix(".adpkg.zip")
                            .removeSuffix(".zip")
                            .removeSuffix(".tar.gz")
                            .removeSuffix(".tar.xz")
                            .removeSuffix(".tar.zst")
                            .removeSuffix(".wcp")

                        result.add(
                            RuntimePackage(
                                id = "${src.prefix}_${tag}_${assetName.hashCode()}",
                                name = if (src.multiAsset || src.defaultType == PackageType.DRIVER) cleanName else "$relName ($cleanName)",
                                version = tag.removePrefix("v"),
                                author = src.author,
                                type = resolvedType,
                                downloadUrl = url,
                                sizeMb = (sizeBytes / (1024L * 1024L)).toInt().coerceAtLeast(1)
                            )
                        )
                        addedFromRelease++
                        if (!src.multiAsset) break
                        if (addedFromRelease >= 12) break
                    }
                }
            }
            if (result.isEmpty()) error("GitHub API не вернул релизы (возможен временный лимит 60 запросов/час)")
            result.distinctBy { it.id }
        }
    }

    private fun classifyAssetType(lowerName: String, fallback: PackageType): PackageType = when {
        "turnip" in lowerName || "adreno" in lowerName || "freedreno" in lowerName -> PackageType.DRIVER
        "vkd3d" in lowerName -> PackageType.VKD3D
        "dxvk" in lowerName || "sarek" in lowerName || "gplasync" in lowerName -> PackageType.DXVK
        "box64" in lowerName || "fex" in lowerName -> PackageType.TRANSLATOR
        "wine" in lowerName || "proton" in lowerName -> PackageType.WINE
        else -> fallback
    }

    private fun httpGet(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "EmuMPCG-Android/0.4")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
