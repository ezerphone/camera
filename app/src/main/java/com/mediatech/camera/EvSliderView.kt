package com.mediatech.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** מחוון בהירות אנכי בצורת שמש, מופיע ליד עיגול הפוקוס. fraction: 0 = הכי כהה (למטה), 1 = הכי בהיר (למעלה). */
class EvSliderView(context: Context) : View(context) {
    var fraction = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); strokeWidth = 2f * d; strokeCap = Paint.Cap.ROUND }
    private val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF19A22.toInt() }
    private val ray = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF19A22.toInt(); strokeWidth = 2f * d; strokeCap = Paint.Cap.ROUND }
    private val pad = 18f * d

    /** מיקום y (בקואורדינטות המסך של ההורה) -> fraction */
    fun fractionForParentY(parentY: Float): Float {
        val top = y + pad
        val bottom = y + height - pad
        return 1f - ((parentY - top) / (bottom - top)).coerceIn(0f, 1f)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val top = pad
        val bottom = height - pad
        c.drawLine(cx, top, cx, bottom, line)
        val cy = bottom - (bottom - top) * fraction
        val r = 7f * d
        c.drawCircle(cx, cy, r, sun)
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            c.drawLine(
                cx + (r + 3f * d) * cos(a).toFloat(), cy + (r + 3f * d) * sin(a).toFloat(),
                cx + (r + 7f * d) * cos(a).toFloat(), cy + (r + 7f * d) * sin(a).toFloat(), ray
            )
        }
    }
}
