package com.akash.dot.skydive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.sin

internal enum class DotState(val color: Long) {
    CONNECTING(0xffffba48), LISTENING(0xff399cff), THINKING(0xffaa78ff),
    SPEAKING(0xff00dcc3), WORKING(0xffffb445), SUCCESS(0xff35ce72),
    ERROR(0xffff536b), MUTED(0xff909aa9)
}

/** Draw the status badge inside the existing pointer, preserving its hotspot. */
internal class SignalCursor(context: Context) : AppCompatImageView(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var state = DotState.CONNECTING
    var phase = 0f
        set(value) {
            field = value
            invalidate()
        }

    fun signal(next: DotState): Boolean {
        if (state == next) return false
        state = next
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val u = width / 44f
        canvas.save()
        canvas.translate(34f * u, 33f * u)
        canvas.scale(u, u)
        pen.style = Paint.Style.FILL
        pen.color = 0xff101727.toInt()
        canvas.drawCircle(0f, 0f, 9f, pen)
        pen.color = state.color.toInt()
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 2f
        when (state) {
            DotState.SUCCESS -> {
                canvas.drawLine(-4f, 0f, -1f, 3f, pen)
                canvas.drawLine(-1f, 3f, 4f, -3f, pen)
            }
            DotState.ERROR -> {
                canvas.drawLine(-3f, -3f, 3f, 3f, pen)
                canvas.drawLine(3f, -3f, -3f, 3f, pen)
            }
            DotState.MUTED -> canvas.drawLine(-4f, 4f, 4f, -4f, pen)
            DotState.SPEAKING -> for (i in -1..1) {
                val h = 3.5f + 2f * sin(phase * 38f + i * 2)
                canvas.drawLine(i * 3.6f, -h, i * 3.6f, h, pen)
            }
            DotState.LISTENING -> canvas.drawCircle(0f, 0f, 4f + sin(phase * 12.566f), pen)
            else -> canvas.drawArc(-5f, -5f, 5f, 5f, phase * 1440f, 235f, false, pen)
        }
        canvas.restore()
    }
}
