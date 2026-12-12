package com.emumpcg.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

object DriverCatalogFetcher {

    private data class RepoSource(
        val apiUrl: String,
        val type: PackageType,
        val prefix: String
    )

    private val sources = listOf(
        RepoSource(
            apiUrl = "https://api.github.com/repos/K11MCH1/AdrenoToolsDrivers/releases?per_page=8",
            type = PackageType.DRIVER,
            prefix = "turnip"
        ),
        RepoSource(
            apiUrl = "https://api.github.com/repos/doitsujin/dxvk/releases?per_page=5",
            type = PackageType.DXVK,
            prefix = "dxvk"
        ),
        RepoSource(
            apiUrl = "https://api.github.com/repos/HansKristian-Work/vkd3d-proton/releases?per_page=4",
            type = PackageType.VKD3D,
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
                    val tag = rel.optString("tag_name", "unknown")
                    val relName = rel.optString("name", tag).ifBlank { tag }
                    val assets = rel.optJSONArray("assets") ?: continue
                    for (j in 0 until assets.length()) {
                        val asset = assets.getJSONObject(j)
                        val assetName = asset.optString("name", "")
                        val url = asset.optString("browser_download_url", "")
                        val sizeBytes = asset.optLong("size", 0L)
                        val lower = assetName.lowercase()
                        val validExt = lower.endsWith(".zip") || lower.endsWith(".tar.gz") || lower.endsWith(".tar.zst")
                        if (validExt && url.isNotBlank()) {
                            result.add(
                                RuntimePackage(
                                    id = "${src.prefix}_${tag}_${assetName.hashCode()}",
                                    name = if (src.type == PackageType.DRIVER) assetName.removeSuffix(".zip") else "$relName ($assetName)",
                                    version = tag.removePrefix("v"),
                                    type = src.type,
                                    downloadUrl = url,
                                    sizeMb = (sizeBytes / (1024L * 1024L)).toInt().coerceAtLeast(1)
                                )
                            )
                            break
                        }
                    }
                }
            }
            if (result.isEmpty()) error("GitHub API не вернул релизы (возможно, лимит запросов)")
            result
        }
    }

    private fun httpGet(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "EmuMPCG-Android/0.3")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
