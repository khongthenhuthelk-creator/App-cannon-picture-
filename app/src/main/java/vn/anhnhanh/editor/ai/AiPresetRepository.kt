package vn.anhnhanh.editor.ai

import android.content.Context
import org.json.JSONArray

data class AiPreset(
    val id: String,
    val title: String,
    val category: String,
    val needsMask: Boolean,
    val strengthDefault: Float,
    val prompt: String,
    val matrixPreset: String? = null
)

class AiPresetRepository(private val context: Context) {
    fun loadPresets(assetFileName: String = "presets.json"): List<AiPreset> {
        return loadAsset(assetFileName)
    }

    fun loadAllPresets(): List<AiPreset> {
        val combined = loadAsset("presets.json") + loadAsset("presets_extended.json")
        val duplicateIds = combined.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys
        require(duplicateIds.isEmpty()) { "Duplicate AI preset IDs: ${duplicateIds.joinToString()}" }
        return combined
    }

    private fun loadAsset(assetFileName: String): List<AiPreset> {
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
                    prompt = obj.getString("prompt"),
                    matrixPreset = if (obj.has("matrixPreset") && !obj.isNull("matrixPreset")) {
                        obj.getString("matrixPreset").takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                )
            )
        }
        return result
    }
}
