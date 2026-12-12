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

    fun probeGpu(): String = if (loaded) {
        runCatching { nativeProbeGpu() }.getOrDefault("Vulkan GPU: ошибка")
    } else {
        "NDK не загружен"
    }

    fun probeCpu(): String = if (loaded) {
        runCatching { nativeProbeCpu() }.getOrDefault("ARM64 CPU")
    } else {
        "ARM64 CPU"
    }

    fun pinCurrentThreadToCores(startCore: Int, endCore: Int): Boolean = if (loaded) {
        runCatching { nativePinCores(startCore, endCore) }.getOrDefault(false)
    } else {
        false
    }

    private external fun nativeProbeGpu(): String
    private external fun nativeProbeCpu(): String
    private external fun nativePinCores(startCore: Int, endCore: Int): Boolean
}
