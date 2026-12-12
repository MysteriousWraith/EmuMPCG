package com.emumpcg.x11

object NativeCoreBridge {
    private var loaded: Boolean = false

    init {
        loaded = runCatching {
            System.loadLibrary("emumpcg_core")
            true
        }.getOrDefault(false)
    }

    fun isNativeReady(): Boolean = loaded
    fun probeGpu(): String = if (loaded) runCatching { nativeProbeGpu() }.getOrDefault("Vulkan GPU") else "NDK не загружен"
    fun probeCpu(): String = if (loaded) runCatching { nativeProbeCpu() }.getOrDefault("ARM64 CPU") else "ARM64 CPU"
    fun probeVulkanExtensions(): String = if (loaded) runCatching { nativeProbeVulkanExtensions() }.getOrDefault("N/A") else "N/A"
    fun probeThermalC(): Float = if (loaded) runCatching { nativeProbeThermalC() }.getOrDefault(-1f) else -1f
    fun testDriverSo(path: String): String =
        if (loaded) runCatching { nativeTestDriverSo(path) }.getOrDefault("Ошибка вызова NDK") else "NDK не загружен"
    fun inspectElf(path: String): String =
        if (loaded) runCatching { nativeInspectElf(path) }.getOrDefault("N/A") else "NDK не загружен"
    fun chmodExecutable(path: String): Boolean =
        if (loaded) runCatching { nativeChmodExecutable(path) }.getOrDefault(false) else false
    fun pinCurrentThreadToCores(startCore: Int, endCore: Int): Boolean =
        if (loaded) runCatching { nativePinCores(startCore, endCore) }.getOrDefault(false) else false

    private external fun nativeProbeGpu(): String
    private external fun nativeProbeCpu(): String
    private external fun nativeProbeVulkanExtensions(): String
    private external fun nativeProbeThermalC(): Float
    private external fun nativeTestDriverSo(path: String): String
    private external fun nativeInspectElf(path: String): String
    private external fun nativeChmodExecutable(path: String): Boolean
    private external fun nativePinCores(startCore: Int, endCore: Int): Boolean
}
