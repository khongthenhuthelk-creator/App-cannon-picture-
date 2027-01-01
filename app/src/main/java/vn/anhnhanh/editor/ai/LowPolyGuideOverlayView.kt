package vn.anhnhanh.editor.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

class LowPolyGuideOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    var framingMode: String = "half"
        set(value) {
            field = value
            invalidate()
        }

    private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(75, 255, 214, 102)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return

        val topY = when (framingMode) {
            "full" -> height * 0.14f
            "mobile" -> height * 0.25f
            else -> height * 0.20f
        }
        val midX = width * 0.5f
        val bottomY = height * 0.86f
        val facet = Path().apply {
            moveTo(midX, topY)
            lineTo(width * 0.22f, height * 0.52f)
            lineTo(width * 0.78f, height * 0.52f)
            close()
            moveTo(width * 0.22f, height * 0.52f)
            lineTo(midX, bottomY)
            lineTo(width * 0.78f, height * 0.52f)
            close()
        }
        canvas.drawPath(facet, meshPaint)
    }
}
