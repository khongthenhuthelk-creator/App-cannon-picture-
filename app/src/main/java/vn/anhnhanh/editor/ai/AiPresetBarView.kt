package vn.anhnhanh.editor.ai

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

class AiPresetBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    interface Listener {
        fun onPresetSelected(preset: AiPreset)
        fun onStrengthChanged(strength: Float)
        fun onToggleMaskMode(enabled: Boolean)
        fun onClearMask()
        fun onApplyPreset(preset: AiPreset, strength: Float)
    }

    var listener: Listener? = null
    private val chipContainer = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val strengthLabel = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 12f
    }
    private val strengthSeekBar = SeekBar(context).apply { max = 100 }
    private val btnMask = Button(context).apply {
        text = "Mask: Tắt"
        maxLines = 1
        textSize = 12f
    }
    private val btnClearMask = Button(context).apply {
        text = "Xóa mask"
        maxLines = 1
        textSize = 12f
    }
    private val btnApply = Button(context).apply {
        text = "Áp dụng"
        maxLines = 1
        textSize = 12f
    }
    private var presetIds: List<String> = emptyList()
    private var presets: List<AiPreset> = emptyList()
    private var selectedPreset: AiPreset? = null
    private var maskEnabled = false

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#EE18181B"))
        setPadding(dp(8), dp(6), dp(8), dp(4))

        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipContainer)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(strengthLabel)
        addView(strengthSeekBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))

        val maskActions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(btnMask, LayoutParams(dp(96), dp(42)))
            addView(btnClearMask, LayoutParams(dp(88), dp(42)))
            addView(btnApply, LayoutParams(dp(96), dp(42)))
        }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(maskActions)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        strengthSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                strengthLabel.text = "Cường độ: $progress%"
                if (fromUser) listener?.onStrengthChanged(progress / 100f)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        btnMask.setOnClickListener {
            maskEnabled = !maskEnabled
            updateMaskButton()
            listener?.onToggleMaskMode(maskEnabled)
        }
        btnClearMask.setOnClickListener { listener?.onClearMask() }
        btnApply.setOnClickListener {
            selectedPreset?.let { listener?.onApplyPreset(it, strengthSeekBar.progress / 100f) }
        }
    }

    fun setPresets(items: List<AiPreset>) {
        val ids = items.map { it.id }
        presets = items
        if (ids == presetIds) return
        presetIds = ids
        chipContainer.removeAllViews()
        items.forEach { preset ->
            chipContainer.addView(Button(context).apply {
                text = if (preset.needsMask) "${preset.title} *" else preset.title
                isAllCaps = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = 13f
                setOnClickListener { selectPreset(preset) }
            })
        }
    }

    fun setMaskMode(enabled: Boolean) {
        maskEnabled = enabled
        updateMaskButton()
    }

    fun clearSelection() {
        selectedPreset = null
        strengthSeekBar.progress = 50
        strengthLabel.text = "Cường độ: 50%"
        maskEnabled = false
        updateMaskButton()
    }

    fun selectPresetById(id: String) {
        presets.firstOrNull { it.id == id }?.let(::selectPreset)
    }

    private fun selectPreset(preset: AiPreset) {
        selectedPreset = preset
        strengthSeekBar.progress = (preset.strengthDefault * 100).toInt().coerceIn(0, 100)
        strengthLabel.text = "Cường độ: ${strengthSeekBar.progress}%"
        maskEnabled = preset.needsMask
        updateMaskButton()
        listener?.onPresetSelected(preset)
        listener?.onToggleMaskMode(maskEnabled)
        listener?.onStrengthChanged(strengthSeekBar.progress / 100f)
    }

    private fun updateMaskButton() {
        btnMask.text = if (maskEnabled) "Mask: Bật" else "Mask: Tắt"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
