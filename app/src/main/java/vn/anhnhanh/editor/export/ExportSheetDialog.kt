package vn.anhnhanh.editor.export

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class ExportSheetDialog(
    context: Context,
    private val totalPhotos: Int,
    private val initial: ExportConfig = ExportConfig(),
    private val onConfirmExport: (ExportConfig) -> Unit
) : Dialog(context) {

    private var config = initial

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111114"))
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }

        root.addView(titleText("Xuất ảnh theo ý bạn"))
        root.addView(sectionLabel("Định dạng"))
        root.addView(optionRow(
            items = ExportFormatOption.entries.map { it.label },
            selectedIndex = ExportFormatOption.entries.indexOf(config.format)
        ) { index -> config = config.copy(format = ExportFormatOption.entries[index]) })

        root.addView(sectionLabel("Chất lượng JPEG"))
        val qualities = listOf(100, 98, 95, 88)
        root.addView(optionRow(
            items = qualities.map { it.toString() },
            selectedIndex = qualities.indexOf(config.quality).coerceAtLeast(0)
        ) { index -> config = config.copy(quality = qualities[index]) })

        root.addView(sectionLabel("Cạnh dài tối đa"))
        val edges = listOf<Int?>(null, 6000, 4000, 3000)
        root.addView(optionRow(
            items = edges.map { it?.toString() ?: "Gốc" },
            selectedIndex = edges.indexOf(config.longEdgePx).coerceAtLeast(0)
        ) { index -> config = config.copy(longEdgePx = edges[index]) })

        root.addView(sectionLabel("Làm nét"))
        root.addView(optionRow(
            items = SharpenLevel.entries.map { it.label },
            selectedIndex = SharpenLevel.entries.indexOf(config.sharpen)
        ) { index -> config = config.copy(sharpen = SharpenLevel.entries[index]) })

        val cbExif = CheckBox(context).apply {
            text = "Giữ thông tin máy ảnh (EXIF)"
            setTextColor(Color.WHITE)
            maxLines = 1
            isChecked = config.keepExif
        }
        val cbGps = CheckBox(context).apply {
            text = "Giữ vị trí GPS"
            setTextColor(Color.WHITE)
            maxLines = 1
            isChecked = config.keepGps
        }
        root.addView(cbExif)
        root.addView(cbGps)
        root.addView(noteText(
            "TIFF 16-bit và PNG 16-bit hiện chỉ lưu cấu hình; cần native/backend để xuất dữ liệu 16-bit thực sự. " +
                "Bản hiện tại chỉ ghi JPEG, dùng ảnh xử lý tối đa 2048 px; EXIF/GPS chưa được sao chép."
        ))

        root.addView(Button(context).apply {
            text = "Xuất ảnh đang chọn"
            setBackgroundColor(Color.parseColor("#F59E0B"))
            setTextColor(Color.BLACK)
            maxLines = 1
            setOnClickListener {
                onConfirmExport(
                    config.copy(
                        keepExif = cbExif.isChecked,
                        keepGps = cbGps.isChecked,
                        exportAll = false
                    )
                )
                dismiss()
            }
        })
        root.addView(Button(context).apply {
            text = "Xuất tất cả ($totalPhotos ảnh gần đây)"
            setBackgroundColor(Color.parseColor("#27272A"))
            setTextColor(Color.WHITE)
            maxLines = 1
            setOnClickListener {
                onConfirmExport(
                    config.copy(
                        keepExif = cbExif.isChecked,
                        keepGps = cbGps.isChecked,
                        exportAll = true
                    )
                )
                dismiss()
            }
        })

        setContentView(ScrollView(context).apply { addView(root) })
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window?.setGravity(Gravity.BOTTOM)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    private fun titleText(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 20f
        setPadding(0, 0, 0, dp(12))
    }

    private fun sectionLabel(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.parseColor("#A1A1AA"))
        textSize = 13f
        setPadding(0, dp(12), 0, dp(6))
    }

    private fun noteText(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.parseColor("#FBBF24"))
        textSize = 12f
        setPadding(0, dp(8), 0, dp(10))
    }

    private fun optionRow(
        items: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit
    ): HorizontalScrollView {
        val buttons = mutableListOf<Button>()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            items.forEachIndexed { index, label ->
                val button = Button(context).apply {
                    text = label
                    isAllCaps = false
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    textSize = 12f
                    val active = index == selectedIndex
                    setBackgroundColor(Color.parseColor(if (active) "#F59E0B" else "#27272A"))
                    setTextColor(if (active) Color.BLACK else Color.WHITE)
                    setOnClickListener {
                        buttons.forEachIndexed { buttonIndex, item ->
                            val selected = buttonIndex == index
                            item.setBackgroundColor(Color.parseColor(if (selected) "#F59E0B" else "#27272A"))
                            item.setTextColor(if (selected) Color.BLACK else Color.WHITE)
                        }
                        onSelect(index)
                    }
                }
                buttons.add(button)
                addView(button, LinearLayout.LayoutParams(dp(82), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(4)
                })
            }
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
