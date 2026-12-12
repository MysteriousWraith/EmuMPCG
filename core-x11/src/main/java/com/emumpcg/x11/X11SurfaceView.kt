package com.emumpcg.x11

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView

class X11SurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    private var statusTitle: String = "EmuMPCG X11 Surface"
    private var statusSubtitle: String = "Готово к подключению X11-сервера (v0.3)"

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = 48f
        textAlign = Paint.Align.CENTER
    }

    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = 30f
        textAlign = Paint.Align.CENTER
    }

    private val gridPaint = Paint().apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 2f
    }

    init {
        holder.addCallback(this)
    }

    fun updateStatus(title: String, subtitle: String) {
        statusTitle = title
        statusSubtitle = subtitle
        drawFrame()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        drawFrame()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        drawFrame()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // Нативный X11 surface release (v0.3)
    }

    private fun drawFrame() {
        val canvas: Canvas = holder.lockCanvas() ?: return
        try {
            canvas.drawColor(Color.parseColor("#0B1120"))
            val step = 80f
            var x = 0f
            while (x < width) {
                canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
                x += step
            }
            var y = 0f
            while (y < height) {
                canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
                y += step
            }
            val cx = width / 2f
            val cy = height / 2f
            canvas.drawText(statusTitle, cx, cy - 16f, titlePaint)
            canvas.drawText(statusSubtitle, cx, cy + 36f, subPaint)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }
}
