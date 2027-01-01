package vn.anhnhanh.editor.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

class MaskCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var maskBitmap: Bitmap? = null
    private var maskCanvas: Canvas? = null
    private val currentPath = Path()
    private var isEraser = false
    private var hasMarks = false
    private var imageWidth = 0
    private var imageHeight = 0

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = DEFAULT_BRUSH_SIZE
    }
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = DEFAULT_BRUSH_SIZE
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 255, 64, 129)
    }
    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 64, 129)
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = DEFAULT_BRUSH_SIZE
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (width > 0 && height > 0 && (maskBitmap?.width != width || maskBitmap?.height != height)) {
            val previous = maskBitmap
            maskBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            maskCanvas = Canvas(maskBitmap!!)
            if (previous != null) {
                maskCanvas?.drawBitmap(previous, null, Rect(0, 0, width, height), null)
                previous.recycle()
            }
        }
    }

    fun setImageSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            imageWidth = width
            imageHeight = height
        }
    }

    fun setBrushSize(px: Float) {
        val size = px.coerceIn(8f, 180f)
        drawPaint.strokeWidth = size
        erasePaint.strokeWidth = size
        previewPaint.strokeWidth = size
    }

    fun setEraserMode(eraser: Boolean) {
        isEraser = eraser
    }

    fun clearMask() {
        maskBitmap?.eraseColor(Color.TRANSPARENT)
        currentPath.reset()
        hasMarks = false
        invalidate()
    }

    fun exportMaskBitmap(targetWidth: Int, targetHeight: Int): Bitmap? {
        val source = maskBitmap ?: return null
        if (!hasMarks || targetWidth <= 0 || targetHeight <= 0 || width <= 0 || height <= 0 ||
            imageWidth <= 0 || imageHeight <= 0
        ) return null

        val sourceRect = Rect().apply { imageContentRect().roundOut(this) }
        sourceRect.left = sourceRect.left.coerceIn(0, source.width - 1)
        sourceRect.top = sourceRect.top.coerceIn(0, source.height - 1)
        sourceRect.right = sourceRect.right.coerceIn(sourceRect.left + 1, source.width)
        sourceRect.bottom = sourceRect.bottom.coerceIn(sourceRect.top + 1, source.height)
        val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        Canvas(output).apply {
            drawColor(Color.BLACK)
            drawBitmap(source, sourceRect, Rect(0, 0, targetWidth, targetHeight), null)
        }
        return output
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!imageContentRect().contains(event.x, event.y)) return false
                currentPath.reset()
                currentPath.moveTo(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val imageRect = imageContentRect()
                currentPath.lineTo(
                    event.x.coerceIn(imageRect.left, imageRect.right),
                    event.y.coerceIn(imageRect.top, imageRect.bottom)
                )
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val imageRect = imageContentRect()
                currentPath.lineTo(
                    event.x.coerceIn(imageRect.left, imageRect.right),
                    event.y.coerceIn(imageRect.top, imageRect.bottom)
                )
                maskCanvas?.drawPath(currentPath, if (isEraser) erasePaint else drawPaint)
                if (!isEraser) hasMarks = true
                currentPath.reset()
                invalidate()
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        maskBitmap?.let { canvas.drawBitmap(it, 0f, 0f, overlayPaint) }
        if (!currentPath.isEmpty) canvas.drawPath(currentPath, previewPaint)
    }

    private fun imageContentRect(): RectF {
        if (width <= 0 || height <= 0 || imageWidth <= 0 || imageHeight <= 0) return RectF()
        val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
        val contentWidth = imageWidth * scale
        val contentHeight = imageHeight * scale
        val left = (width - contentWidth) / 2f
        val top = (height - contentHeight) / 2f
        return RectF(left, top, left + contentWidth, top + contentHeight)
    }

    companion object {
        private const val DEFAULT_BRUSH_SIZE = 48f
    }
}
