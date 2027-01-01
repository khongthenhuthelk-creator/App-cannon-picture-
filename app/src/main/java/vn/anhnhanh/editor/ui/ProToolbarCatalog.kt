package vn.anhnhanh.editor.ui

data class ToolItem(
    val id: String,
    val label: String,
    val needsMask: Boolean = false
)

object ProToolbarCatalog {
    val mainTools: List<ToolItem> = listOf(
        ToolItem("preset", "Preset"),
        ToolItem("color", "Chỉnh màu"),
        ToolItem("match", "Match màu"),
        ToolItem("skin", "Màu da", needsMask = true),
        ToolItem("blemish", "Vết", needsMask = true),
        ToolItem("reshape", "Nắn dáng"),
        ToolItem("bokeh", "Bokeh"),
        ToolItem("remove_obj", "Xóa vật", needsMask = true),
        ToolItem("mask", "Mask", needsMask = true)
    )

    val presetCategories: List<String> = listOf(
        "Tất cả",
        "Yêu thích",
        "BST1_Cinema",
        "BST1_Cuoi",
        "Ky_yeu",
        "Tet"
    )
}
