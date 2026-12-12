package com.emumpcg.x11

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.SurfaceHolder
import android.view.SurfaceView

class X11SurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {
    private var gameTitle: String = "EmuMPCG v0.7"
    private var statusSubtitle: String = "Инициализация X11-фреймбуфера..."
    private var cursorX: Float = -1f
    private var cursorY: Float = -1f
    private var clickFlashAlpha: Int = 0
    private var surfaceReady: Boolean = false

    private val bgPaint = Paint().apply { color = Color.parseColor("#070B14") }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#111D35")
        strokeWidth = 1.5f
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 44f
        textAlign = Paint.Align.CENTER
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        textSize = 24f
        textAlign = Paint.Align.CENTER
    }
    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    init {
        holder.addCallback(this)
    }

    fun updateStatus(title: String, subtitle: String) {
        gameTitle = title
        statusSubtitle = subtitle
        if (surfaceReady) renderFrame()
    }

    fun moveCursor(dx: Float, dy: Float) {
        if (width <= 0 || height <= 0) return
        if (cursorX < 0f || cursorY < 0f) {
            cursorX = width / 2f
            cursorY = height / 2f
        }
        cursorX = (cursorX + dx * 1.45f).coerceIn(0f, width.toFloat())
        cursorY = (cursorY + dy * 1.45f).coerceIn(0f, height.toFloat())
        if (surfaceReady) renderFrame()
    }

    fun triggerClickEffect() {
        if (cursorX < 0f || cursorY < 0f) {
            cursorX = width / 2f
            cursorY = height / 2f
        }
        clickFlashAlpha = 220
        if (surfaceReady) renderFrame()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        if (cursorX < 0f) {
            cursorX = width / 2f
            cursorY = height / 2f
        }
        renderFrame()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceReady = true
        if (cursorX < 0f) {
            cursorX = width / 2f
            cursorY = height / 2f
        }
        renderFrame()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
    }

    private fun renderFrame() {
        val canvas: Canvas = holder.lockCanvas() ?: return
        try {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            canvas.drawRect(0f, 0f, w, h, bgPaint)

            val step = 64f
            var x = 0f
            while (x < w) {
                canvas.drawLine(x, 0f, x, h, gridPaint)
                x += step
            }
            var y = 0f
            while (y < h) {
                canvas.drawLine(0f, y, w, y, gridPaint)
                y += step
            }

            canvas.drawText(gameTitle, w / 2f, h / 2f - 16f, titlePaint)
            canvas.drawText(statusSubtitle, w / 2f, h / 2f + 26f, subPaint)

            if (cursorX >= 0f && cursorY >= 0f) {
                if (clickFlashAlpha > 0) {
                    ripplePaint.alpha = clickFlashAlpha
                    canvas.drawCircle(cursorX, cursorY, 26f, ripplePaint)
                    clickFlashAlpha = 0
                }
                val path = Path().apply {
                    moveTo(cursorX, cursorY)
                    lineTo(cursorX, cursorY + 26f)
                    lineTo(cursorX + 7f, cursorY + 20f)
                    lineTo(cursorX + 18f, cursorY + 20f)
                    close()
                }
                canvas.drawPath(path, cursorFillPaint)
                canvas.drawPath(path, cursorStrokePaint)
            }
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }
}
