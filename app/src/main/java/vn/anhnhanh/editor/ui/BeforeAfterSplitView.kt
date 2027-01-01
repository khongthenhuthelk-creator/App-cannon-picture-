package vn.anhnhanh.editor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

class BeforeAfterSplitView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var beforeBitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    var afterBitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /** 0f..1f: horizontal position of the vertical divider. */
    var splitRatio: Float = 0.5f
        set(value) {
            field = value.coerceIn(0.05f, 0.95f)
            invalidate()
        }

    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        strokeWidth = dp(2)
    }

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.FILL
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 15, 15, 18)
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(14)
        isFakeBoldText = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || afterBitmap == null) return false
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                splitRatio = event.x / width.toFloat()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val after = afterBitmap ?: return
        val before = beforeBitmap ?: after
        if (width <= 0 || height <= 0) return

        val dstRect = fitCenterRect(after.width, after.height, width, height)
        val splitX = (width * splitRatio).toInt()

        canvas.drawBitmap(after, null, dstRect, null)
        canvas.save()
        canvas.clipRect(0, 0, splitX, height)
        canvas.drawBitmap(before, null, dstRect, null)
        canvas.restore()

        canvas.drawLine(splitX.toFloat(), 0f, splitX.toFloat(), height.toFloat(), dividerPaint)
        canvas.drawCircle(splitX.toFloat(), height * 0.5f, dp(13), handlePaint)
        drawBadge(canvas, "TRƯỚC", dp(8), dp(10))
        val afterText = "SAU"
        drawBadge(canvas, afterText, width - labelTextPaint.measureText(afterText) - dp(22), dp(10))
    }

    private fun drawBadge(canvas: Canvas, text: String, left: Float, top: Float) {
        val textWidth = labelTextPaint.measureText(text)
        val horizontalPadding = dp(7)
        val badgeHeight = dp(24)
        canvas.drawRoundRect(
            left,
            top,
            left + textWidth + horizontalPadding * 2,
            top + badgeHeight,
            dp(5),
            dp(5),
            labelBgPaint
        )
        canvas.drawText(text, left + horizontalPadding, top + dp(17), labelTextPaint)
    }

    private fun fitCenterRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        if (srcW <= 0 || srcH <= 0) return Rect(0, 0, dstW, dstH)
        val scale = min(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
        val outW = max(1, (srcW * scale).toInt())
        val outH = max(1, (srcH * scale).toInt())
        val left = (dstW - outW) / 2
        val top = (dstH - outH) / 2
        return Rect(left, top, left + outW, top + outH)
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density
}
