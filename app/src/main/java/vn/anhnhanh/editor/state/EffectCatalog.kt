package vn.anhnhanh.editor.state

import kotlin.random.Random

object EffectCatalog {
    val all20Effects: List<Pair<String, String>> = listOf(
        "sun_slash" to "Nắng xiên",
        "window_sun" to "Nắng cửa sổ",
        "foliage_sun" to "Nắng qua tán lá",
        "bubbles" to "Bong bóng",
        "bokeh" to "Bokeh",
        "newsprint" to "Báo giấy",
        "peach_blossom" to "Cánh hoa đào",
        "yellow_leaf" to "Lá vàng",
        "phoenix_petal" to "Cánh phượng đỏ",
        "smoke" to "Khói",
        "mist" to "Sương",
        "snow" to "Tuyết",
        "rain" to "Mưa",
        "prism_flare" to "Lóe lăng kính",
        "dust_motes" to "Bụi nắng",
        "film_grain" to "Hạt phim",
        "soft_halftone" to "Halftone nhẹ",
        "golden_rim" to "Viền nắng vàng",
        "morning_haze" to "Sương sớm",
        "confetti_soft" to "Pháo giấy nhẹ"
    )

    fun toggleEffect(
        current: List<EffectLayer>,
        id: String,
        name: String
    ): Pair<List<EffectLayer>, String?> {
        if (current.any { it.id == id }) {
            return current.filterNot { it.id == id } to null
        }
        if (current.size >= MAX_EFFECT_LAYERS) {
            return current to "Chỉ được chồng tối đa $MAX_EFFECT_LAYERS hiệu ứng cùng lúc."
        }
        return current + EffectLayer(id = id, name = name, seed = Random.nextLong()) to null
    }

    fun randomizeEffectPosition(current: List<EffectLayer>, id: String): List<EffectLayer> =
        current.map { layer ->
            if (layer.id == id) layer.copy(seed = Random.nextLong()) else layer
        }

    private const val MAX_EFFECT_LAYERS = 4
}
