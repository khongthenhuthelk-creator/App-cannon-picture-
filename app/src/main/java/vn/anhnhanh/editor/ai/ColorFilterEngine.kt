package vn.anhnhanh.editor.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

object ColorFilterEngine {
    fun applyMatrixPreset(source: Bitmap, presetKey: String?, strength: Float): Bitmap {
        val preset = matrixFor(presetKey) ?: return source.copy(Bitmap.Config.ARGB_8888, false)
        val amount = strength.coerceIn(0f, 1f)
        val identity = ColorMatrix()
        val base = preset.array
        val original = identity.array
        val mixed = FloatArray(20) { index ->
            original[index] + (base[index] - original[index]) * amount
        }

        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(mixed))
        }
        Canvas(output).drawBitmap(source, 0f, 0f, paint)
        return output
    }

    private fun matrixFor(presetKey: String?): ColorMatrix? {
        val matrix = ColorMatrix()
        when (presetKey) {
            "warm_rich" -> matrix.set(floatArrayOf(
                1.08f, 0f, 0f, 0f, 6f,
                0f, 1.02f, 0f, 0f, 2f,
                0f, 0f, 0.94f, 0f, -2f,
                0f, 0f, 0f, 1f, 0f
            ))
            "leica_authentic" -> {
                matrix.setSaturation(0.92f)
                matrix.postConcat(scaleContrast(1.18f, -12f))
            }
            "zeiss_natural" -> {
                matrix.setSaturation(1.04f)
                matrix.postConcat(scaleContrast(1.06f, 0f))
            }
            "film_fade" -> {
                matrix.setSaturation(0.88f)
                matrix.postConcat(scaleContrast(0.92f, 18f))
            }
            "teal_orange_soft" -> matrix.set(floatArrayOf(
                1.10f, 0f, 0f, 0f, 4f,
                0f, 1.02f, 0.03f, 0f, 0f,
                0f, 0.03f, 1.06f, 0f, 2f,
                0f, 0f, 0f, 1f, 0f
            ))
            "editorial_bright" -> matrix.postConcat(scaleContrast(1.04f, 14f))
            "pop_hdr" -> {
                matrix.setSaturation(1.22f)
                matrix.postConcat(scaleContrast(1.16f, -4f))
            }
            "cn_clear_skin", "soft_glow" -> {
                matrix.setSaturation(0.98f)
                matrix.postConcat(scaleContrast(0.97f, 12f))
            }
            "food_fresh" -> {
                matrix.setSaturation(1.25f)
                matrix.postConcat(scaleContrast(1.08f, 6f))
            }
            else -> return null
        }
        return matrix
    }

    private fun scaleContrast(contrast: Float, translate: Float) = ColorMatrix(floatArrayOf(
        contrast, 0f, 0f, 0f, translate,
        0f, contrast, 0f, 0f, translate,
        0f, 0f, contrast, 0f, translate,
        0f, 0f, 0f, 1f, 0f
    ))
}
