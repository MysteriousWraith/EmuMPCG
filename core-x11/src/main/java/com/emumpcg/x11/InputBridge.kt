package com.emumpcg.x11

import android.util.Log
import android.view.KeyEvent

interface InputListener {
    fun onKeyEvent(keyName: String, pressed: Boolean)
    fun onJoystickVector(x: Float, y: Float)
    fun onAndroidKeyEvent(event: KeyEvent): Boolean
    fun onPointerMove(dx: Float, dy: Float)
    fun onMouseClick(button: String)
}

class InputBridge(private val onEventLog: (String) -> Unit = {}) : InputListener {
    private var lastStickDir: String = "CENTER"

    override fun onKeyEvent(keyName: String, pressed: Boolean) {
        val state = if (pressed) "DOWN" else "UP"
        Log.d("EmuMPCGInput", "KEY $keyName $state")
        onEventLog("[KEY] $keyName $state")
    }

    override fun onJoystickVector(x: Float, y: Float) {
        val dir = buildString {
            if (y < -0.35f) append("W")
            if (y > 0.35f) append("S")
            if (x < -0.35f) append("A")
            if (x > 0.35f) append("D")
        }.ifEmpty { "CENTER" }
        if (dir != lastStickDir) {
            lastStickDir = dir
            onEventLog("[STICK] $dir")
        }
    }

    override fun onAndroidKeyEvent(event: KeyEvent): Boolean {
        val codeName = KeyEvent.keyCodeToString(event.keyCode)
        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) {
            onKeyEvent("HW:$codeName", pressed)
            return true
        }
        return false
    }

    override fun onPointerMove(dx: Float, dy: Float) {
        if (kotlin.math.abs(dx) > 4f || kotlin.math.abs(dy) > 4f) {
            Log.d("EmuMPCGInput", "MOUSE dx=${dx.toInt()} dy=${dy.toInt()}")
        }
    }

    override fun onMouseClick(button: String) {
        onEventLog("[MOUSE] $button CLICK")
    }
}
