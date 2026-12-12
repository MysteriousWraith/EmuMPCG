package com.emumpcg.x11

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Локальный X11-сокетовый мост (DISPLAY=127.0.0.1:0 -> TCP 6000),
 * принимающий подключения X11-клиентов (Wine/Xorg) внутри процесса EmuMPCG.
 */
class X11DisplayBridge(private val onLog: (String) -> Unit) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    var activeDisplay: String = "127.0.0.1:0"
        private set

    fun start(displayNumber: Int = 0): Boolean {
        if (running.get()) return true
        val port = 6000 + displayNumber
        return runCatching {
            val socket = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            activeDisplay = "127.0.0.1:$displayNumber"
            running.set(true)
            onLog("[X11] Локальный X11-мост запущен на DISPLAY=$activeDisplay (TCP :$port)")
            thread(name = "EmuMPCG-X11-Bridge", isDaemon = true) {
                while (running.get()) {
                    try {
                        val client = socket.accept()
                        onLog("[X11] Подключился X11-клиент: ${client.remoteSocketAddress}")
                        client.close()
                    } catch (_: Exception) {
                        if (running.get()) break
                    }
                }
            }
            true
        }.getOrElse { err ->
            onLog("[X11] Порт :$port занят (${err.message}), пробую :1...")
            if (displayNumber == 0) start(1) else false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }
}
