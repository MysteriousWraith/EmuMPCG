package com.emumpcg.x11

import android.util.Log
import android.view.KeyEvent

interface InputListener {
    fun onKeyEvent(keyName: String, pressed: Boolean)
    fun onAndroidKeyEvent(event: KeyEvent): Boolean
    fun onPointerMove(dx: Float, dy: Float)
}

class InputBridge(private val onEventLog: (String) -> Unit = {}) : InputListener {
    override fun onKeyEvent(keyName: String, pressed: Boolean) {
        val state = if (pressed) "DOWN" else "UP"
        Log.d("EmuMPCGInput", "KEY $keyName $state")
        onEventLog("[INPUT] KEY $keyName $state")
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
        Log.d("EmuMPCGInput", "MOUSE dx=$dx dy=$dy")
    }
}
