package vn.anhnhanh.editor.ai

import android.content.Context
import org.json.JSONArray

data class AiPreset(
    val id: String,
    val title: String,
    val category: String,
    val needsMask: Boolean,
    val strengthDefault: Float,
    val prompt: String
)

class AiPresetRepository(private val context: Context) {
    fun loadPresets(assetFileName: String = "presets.json"): List<AiPreset> {
        val jsonText = context.assets.open(assetFileName).bufferedReader().use { it.readText() }
        val array = JSONArray(jsonText)
        val result = ArrayList<AiPreset>(array.length())

        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                AiPreset(
                    id = obj.getString("id"),
                    title = obj.getString("title"),
                    category = obj.getString("category"),
                    needsMask = obj.optBoolean("needsMask", false),
                    strengthDefault = obj.optDouble("strengthDefault", 0.5).toFloat(),
                    prompt = obj.getString("prompt")
                )
            )
        }
        return result
    }
}
