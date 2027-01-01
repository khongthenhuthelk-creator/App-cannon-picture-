package vn.anhnhanh.editor

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.ViewFlipper
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import vn.anhnhanh.editor.ai.AiEditRequest
import vn.anhnhanh.editor.ai.AiEditResult
import vn.anhnhanh.editor.ai.AiPreset
import vn.anhnhanh.editor.ai.AiPresetBarView
import vn.anhnhanh.editor.ai.AiPresetRepository
import vn.anhnhanh.editor.ai.ColorFilterEngine
import vn.anhnhanh.editor.ai.LowPolyGuideOverlayView
import vn.anhnhanh.editor.ai.MaskCanvasView
import vn.anhnhanh.editor.ai.StubAiEditService
import vn.anhnhanh.editor.camera.CanonConnectWatcher
import vn.anhnhanh.editor.camera.CameraTetherGuide
import vn.anhnhanh.editor.camera.DetectedPhoto
import vn.anhnhanh.editor.export.ExportConfig
import vn.anhnhanh.editor.export.ExportFormatOption
import vn.anhnhanh.editor.export.ExportSheetDialog
import vn.anhnhanh.editor.export.SharpenLevel
import vn.anhnhanh.editor.state.BatchCopyOptions
import vn.anhnhanh.editor.state.BatchEditorEngine
import vn.anhnhanh.editor.state.EditorMode
import vn.anhnhanh.editor.state.EffectCatalog
import vn.anhnhanh.editor.state.MakeupStyle
import vn.anhnhanh.editor.state.PhotoEditorState
import vn.anhnhanh.editor.state.SimpleStep
import vn.anhnhanh.editor.ui.BeforeAfterSplitView
import vn.anhnhanh.editor.ui.ProToolbarCatalog
import vn.anhnhanh.editor.ui.ToolItem
import java.io.IOException

class MainActivity : ComponentActivity() {
    private lateinit var imagePreview: BeforeAfterSplitView
    private lateinit var emptyPreview: TextView
    private lateinit var statusView: TextView
    private lateinit var autoColorSwitch: Switch
    private lateinit var watchNewPhotosSwitch: Switch
    private lateinit var folderButton: Button
    private lateinit var recentAdapter: RecentPhotoAdapter
    private lateinit var maskCanvas: MaskCanvasView
    private lateinit var lowPolyOverlay: LowPolyGuideOverlayView
    private lateinit var poseHintView: TextView
    private lateinit var aiPresetBar: AiPresetBarView
    private lateinit var watcher: CanonConnectWatcher
    private lateinit var pickImageLauncher: ActivityResultLauncher<PickVisualMediaRequest>
    private lateinit var pickFolderLauncher: ActivityResultLauncher<Uri?>
    private lateinit var readPermissionLauncher: ActivityResultLauncher<String>

    private var selectedFolderUri: Uri? = null
    private var currentPhoto: Bitmap? = null
    private var currentBaseBitmap: Bitmap? = null
    private var currentPreview: Bitmap? = null
    private var selectedAiPreset: AiPreset? = null
    private var aiStrength = 0.5f
    private var activeLook = Look.Original
    private var manualPhotoLocked = false
    private var photoLoadGeneration = 0
    private var editorState = PhotoEditorState(photoId = NO_PHOTO_ID)
    private val aiService = StubAiEditService()
    private val recentPhotos = mutableListOf<DetectedPhoto>()
    private val photoStates = mutableMapOf<String, PhotoEditorState>()
    private var aiPresets: List<AiPreset> = emptyList()
    private val favoritePresetIds = mutableSetOf<String>()
    private var activePresetCategory = ProToolbarCatalog.presetCategories.first()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_studio_layout)
        configureWindowInsets()
        bindViews()
        autoColorSwitch.isChecked = false
        watchNewPhotosSwitch.isChecked = false
        registerLaunchers()
        loadSavedFolder()
        configureRecentPhotos()
        configureAiPresets()
        configurePoses()
        configureLocalFilters()
        configureEditorModes()
        configureProToolbar()
        configureStudioTabs()
        configureEditorActions()

        watcher = CanonConnectWatcher(
            context = this,
            scope = lifecycleScope,
            onNewPhotoDetected = onNewPhotoDetected@{ photo ->
                if (!watchNewPhotosSwitch.isChecked || manualPhotoLocked) return@onNewPhotoDetected
                setStatus("Ảnh mới: ${photo.displayName}")
                addRecentPhoto(photo)
                loadPhoto(photo.uri, fromWatcher = true)
            },
            onScanError = ::setStatus
        )
        configureAutoColor()
        configureWatchNewPhotos()

        if (watchNewPhotosSwitch.isChecked && !hasMediaReadPermission()) {
            requestMediaReadPermission()
        }
    }

    override fun onStart() {
        super.onStart()
        if (::watcher.isInitialized && watchNewPhotosSwitch.isChecked) startWatcher()
    }

    override fun onStop() {
        if (::watcher.isInitialized) watcher.stop()
        super.onStop()
    }

    private fun bindViews() {
        imagePreview = findViewById(R.id.beforeAfterPreview)
        emptyPreview = findViewById(R.id.tvEmptyPreview)
        statusView = findViewById(R.id.tvCanonStatus)
        autoColorSwitch = findViewById(R.id.switchAutoColor)
        watchNewPhotosSwitch = findViewById(R.id.switchWatchNewPhotos)
        folderButton = findViewById(R.id.btnPickCanonFolder)
        maskCanvas = findViewById(R.id.maskCanvas)
        lowPolyOverlay = findViewById(R.id.lowPolyOverlay)
        poseHintView = findViewById(R.id.tvPoseHint)
        aiPresetBar = findViewById(R.id.aiPresetBar)
    }

    private fun registerLaunchers() {
        pickImageLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                manualPhotoLocked = !watchNewPhotosSwitch.isChecked
                val name = queryDisplayName(uri) ?: "Ảnh đã chọn"
                addRecentPhoto(DetectedPhoto(uri, name, System.currentTimeMillis() / 1000L, "Đã chọn"))
                loadPhoto(uri)
            }
        }
        pickFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                try {
                    val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    contentResolver.takePersistableUriPermission(uri, flags)
                    selectedFolderUri = uri
                    getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                        .edit().putString(KEY_FOLDER_URI, uri.toString()).apply()
                    folderButton.text = "Đổi thư mục"
                    setStatus("Đã chọn thư mục Camera Connect. Đang quét mỗi giây.")
                    restartWatcherIfEnabled()
                } catch (error: SecurityException) {
                    setStatus("Không lưu được quyền thư mục: ${error.localizedMessage ?: "bị từ chối"}")
                }
            }
        }
        readPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                setStatus("Đã cấp quyền đọc ảnh. Đang quét Camera Connect.")
                currentPhoto?.let { renderCurrentPhoto() }
            } else {
                setStatus("Chưa có quyền thư viện ảnh. Chọn thư mục Camera Connect để quét bằng SAF.")
            }
            if (watchNewPhotosSwitch.isChecked) startWatcher()
        }
    }

    private fun loadSavedFolder() {
        selectedFolderUri = getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FOLDER_URI, null)?.let(Uri::parse)
        if (selectedFolderUri != null) folderButton.text = "Đổi thư mục"
        folderButton.setOnClickListener { pickFolderLauncher.launch(selectedFolderUri) }
    }

    private fun configureRecentPhotos() {
        val recycler = findViewById<RecyclerView>(R.id.rvRecentPhotos)
        recentAdapter = RecentPhotoAdapter(this, lifecycleScope, ::loadRecentPhoto)
        recycler.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        recycler.adapter = recentAdapter
    }

    private fun configureAiPresets() {
        aiPresets = AiPresetRepository(this).loadAllPresets()
        aiPresetBar.setPresets(aiPresets)
        aiPresetBar.listener = object : AiPresetBarView.Listener {
            override fun onPresetSelected(preset: AiPreset) {
                selectedAiPreset = preset
                aiStrength = preset.strengthDefault.coerceIn(0f, 1f)
                activeLook = Look.Original
                updateEditorState(editorState.copy(presetId = preset.id), render = false)
                maskCanvas.clearMask()
                renderCurrentPhoto()
                setStatus(
                    if (preset.matrixPreset == null) {
                        "Preset ${preset.title}: endpoint AI chưa cấu hình."
                    } else {
                        "Đang xem trước bộ lọc ${preset.title}."
                    }
                )
            }

            override fun onStrengthChanged(strength: Float) {
                aiStrength = strength.coerceIn(0f, 1f)
                renderCurrentPhoto()
            }

            override fun onToggleMaskMode(enabled: Boolean) {
                maskCanvas.isEnabled = enabled
                maskCanvas.visibility = if (enabled) View.VISIBLE else View.GONE
            }

            override fun onClearMask() {
                maskCanvas.clearMask()
            }

            override fun onApplyPreset(preset: AiPreset, strength: Float) {
                applyAiPreset(preset, strength)
            }
        }
    }

    private fun configurePoses() {
        val poses = loadPoseGuides()
        val container = findViewById<LinearLayout>(R.id.poseContainer)
        poses.forEach { pose ->
            container.addView(Button(this).apply {
                text = pose.title
                isAllCaps = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = 13f
                setOnClickListener {
                    lowPolyOverlay.framingMode = pose.framing
                    lowPolyOverlay.visibility = View.VISIBLE
                    findViewById<Button>(R.id.btnToggleLowPoly).text = "Guide: Bật"
                    poseHintView.text = "${pose.title}: ${pose.lowPolyHint}"
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
            ).apply {
                marginEnd = dp(4)
            })
        }
        findViewById<Button>(R.id.btnToggleLowPoly).setOnClickListener {
            val showGuide = lowPolyOverlay.visibility != View.VISIBLE
            lowPolyOverlay.visibility = if (showGuide) View.VISIBLE else View.GONE
            it as Button
            it.text = if (showGuide) "Guide: Bật" else "Guide: Tắt"
        }
    }

    private fun configureLocalFilters() {
        val container = findViewById<LinearLayout>(R.id.filterContainer)
        Look.entries.forEach { look ->
            container.addView(Button(this).apply {
                text = look.title
                isAllCaps = false
                maxLines = 1
                textSize = 13f
                setOnClickListener {
                    activeLook = look
                    selectedAiPreset = null
                    aiPresetBar.clearSelection()
                    updateEditorState(editorState.copy(presetId = look.name), render = false)
                    renderCurrentPhoto()
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(40)
            ))
        }
    }

    private fun configureEditorModes() {
        findViewById<Button>(R.id.btnSimpleMode).setOnClickListener {
            updateEditorState(editorState.copy(mode = EditorMode.SIMPLE), render = false)
        }
        findViewById<Button>(R.id.btnProMode).setOnClickListener {
            updateEditorState(editorState.copy(mode = EditorMode.PRO), render = false)
        }

        val stepContainer = findViewById<LinearLayout>(R.id.simpleStepContainer)
        SimpleStep.entries.forEach { step ->
            stepContainer.addView(Button(this).apply {
                text = step.title
                isAllCaps = false
                setOnClickListener {
                    updateEditorState(editorState.copy(simpleStep = step), render = false)
                    renderEditorPanels()
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
            ).apply {
                marginEnd = dp(4)
            })
        }

        val palette = findViewById<LinearLayout>(R.id.proPaletteContainer)
        Look.entries.filterNot { it == Look.Original }.forEach { look ->
            addEditorButton(palette, look.title) {
                activeLook = look
                selectedAiPreset = null
                aiPresetBar.clearSelection()
                updateEditorState(editorState.copy(presetId = look.name), render = true)
            }
        }

        val tools = findViewById<LinearLayout>(R.id.proToolsContainer)
        addEditorButton(tools, "Hiệu ứng") { showEffectsDialog() }
        addEditorButton(tools, "Batch") { runBatchCopy() }
        addEditorButton(tools, "Canon") { showCameraTetherGuide() }
        addEditorButton(tools, "Histogram") {
            val enabled = !editorState.pro.histogramEnabled
            updateEditorState(editorState.copy(pro = editorState.pro.copy(histogramEnabled = enabled)), render = false)
            setStatus(if (enabled) "Đã bật cài đặt histogram." else "Đã tắt cài đặt histogram.")
        }
        renderEditorPanels()
    }

    private fun configureProToolbar() {
        val toolbar = findViewById<LinearLayout>(R.id.proToolbarContainer)
        ProToolbarCatalog.mainTools.forEach { tool ->
            addEditorButton(toolbar, tool.label) { handleProTool(tool) }
        }

        val categories = findViewById<LinearLayout>(R.id.proPresetCategoriesContainer)
        ProToolbarCatalog.presetCategories.forEach { category ->
            addEditorButton(categories, category) {
                activePresetCategory = category
                populateProPresetResults()
            }
        }

        favoritePresetIds += getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_FAVORITE_PRESETS, emptySet())
            .orEmpty()
        populateProPresetResults()
        renderEditorPanels()
    }

    private fun configureStudioTabs() {
        val pages = findViewById<ViewFlipper>(R.id.studioPages)
        listOf(
            R.id.btnTabEdit to 0,
            R.id.btnTabAi to 1,
            R.id.btnTabRecent to 2,
            R.id.btnTabPose to 3,
            R.id.btnTabColor to 4
        ).forEach { (buttonId, page) ->
            findViewById<Button>(buttonId).setOnClickListener {
                pages.displayedChild = page
            }
        }
    }

    private fun handleProTool(tool: ToolItem) {
        when (tool.id) {
            "preset" -> {
                activePresetCategory = ProToolbarCatalog.presetCategories.first()
                populateProPresetResults()
                setStatus("Chọn nhóm và preset trong thanh công cụ chuyên nghiệp.")
            }
            "color" -> setStatus("Chọn màu trong bảng màu ở bảng Chuyên nghiệp.")
            "match" -> setStatus("Match màu chưa được cấu hình.")
            "skin", "blemish", "remove_obj", "mask" -> {
                val enabled = if (tool.id == "mask") !maskCanvas.isEnabled else true
                maskCanvas.isEnabled = enabled
                maskCanvas.visibility = if (enabled) View.VISIBLE else View.GONE
                updateEditorState(
                    editorState.copy(pro = editorState.pro.copy(hasRegionMask = enabled)),
                    render = false
                )
                setStatus(
                    if (enabled) "${tool.label}: vẽ vùng chọn; bộ xử lý tương ứng chưa được cấu hình."
                    else "Đã tắt vùng mask."
                )
            }
            "reshape" -> setStatus("Nắn dáng chưa được cấu hình.")
            "bokeh" -> showEffectsDialog()
            else -> setStatus("Công cụ ${tool.label} chưa được cấu hình.")
        }
    }

    private fun populateProPresetResults() {
        val container = findViewById<LinearLayout>(R.id.proPresetResultsContainer)
        container.removeAllViews()
        val presets = when (activePresetCategory) {
            "Tất cả" -> aiPresets
            "Yêu thích" -> aiPresets.filter { it.id in favoritePresetIds }
            "BST1_Cinema" -> aiPresets.filter { it.category in setOf("camera_style", "app_style") }
            "BST1_Cuoi" -> aiPresets.filter { it.category in setOf("portrait", "cn_beauty") }
            "Ky_yeu" -> aiPresets.filter { it.category in setOf("portrait", "lighting") }
            "Tet" -> aiPresets.filter {
                it.id.contains("tet", ignoreCase = true) ||
                    it.title.contains("tết", ignoreCase = true) ||
                    it.category == "cn_beauty"
            }
            else -> emptyList()
        }
        if (presets.isEmpty()) {
            addEditorButton(container, "Chưa có preset trong nhóm") {}
            return
        }
        presets.forEach { preset ->
            val label = if (preset.id in favoritePresetIds) "★ ${preset.title}" else preset.title
            val button = Button(this).apply {
                text = label
                isAllCaps = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = 13f
                setOnClickListener { aiPresetBar.selectPresetById(preset.id) }
                setOnLongClickListener {
                    if (!favoritePresetIds.add(preset.id)) favoritePresetIds.remove(preset.id)
                    getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putStringSet(KEY_FAVORITE_PRESETS, favoritePresetIds.toSet())
                        .apply()
                    populateProPresetResults()
                    setStatus(
                        if (preset.id in favoritePresetIds) "Đã thêm ${preset.title} vào Yêu thích."
                        else "Đã bỏ ${preset.title} khỏi Yêu thích."
                    )
                    true
                }
            }
            container.addView(button, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
            ).apply {
                marginEnd = dp(4)
            })
        }
    }

    private fun addEditorButton(container: LinearLayout, title: String, onClick: () -> Unit) {
        container.addView(Button(this).apply {
            text = title
            isAllCaps = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            textSize = 13f
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(40)
        ).apply {
            marginEnd = dp(4)
        })
    }

    private fun updateEditorState(state: PhotoEditorState, render: Boolean) {
        editorState = state
        if (state.photoId != NO_PHOTO_ID) photoStates[state.photoId] = state
        renderEditorPanels()
        if (render) renderCurrentPhoto()
    }

    private fun renderEditorPanels() {
        val simple = editorState.mode == EditorMode.SIMPLE
        findViewById<Button>(R.id.btnSimpleMode).text = if (simple) "✓ Đơn giản" else "Đơn giản"
        findViewById<Button>(R.id.btnProMode).text = if (simple) "Chuyên nghiệp" else "✓ Chuyên nghiệp"
        findViewById<View>(R.id.simpleStepScroll).visibility = if (simple) View.VISIBLE else View.GONE
        findViewById<View>(R.id.simpleStepTools).visibility = if (simple) View.VISIBLE else View.GONE
        findViewById<View>(R.id.proEditorPanel).visibility = if (simple) View.GONE else View.VISIBLE
        findViewById<View>(R.id.proToolbarScroll).visibility = if (simple) View.GONE else View.VISIBLE
        findViewById<View>(R.id.proPresetCategoriesScroll).visibility = if (simple) View.GONE else View.VISIBLE
        findViewById<View>(R.id.proPresetResultsScroll).visibility = if (simple) View.GONE else View.VISIBLE
        if (simple) renderSimpleStepTools()
    }

    private fun renderSimpleStepTools() {
        val container = findViewById<LinearLayout>(R.id.simpleStepTools)
        container.removeAllViews()
        when (editorState.simpleStep) {
            SimpleStep.AUTO_NORMALIZE -> {
                container.addView(CheckBox(this).apply {
                    text = "Tự cân sáng và tương phản"
                    setTextColor(android.graphics.Color.WHITE)
                    maxLines = 1
                    isChecked = editorState.autoNormalized
                    setOnCheckedChangeListener { _, checked ->
                        updateEditorState(editorState.copy(autoNormalized = checked), render = true)
                    }
                })
            }
            SimpleStep.PRESET_COLOR -> {
                Look.entries.forEach { look ->
                    addEditorButton(container, look.title) {
                        activeLook = look
                        selectedAiPreset = null
                        aiPresetBar.clearSelection()
                        updateEditorState(editorState.copy(presetId = look.name), render = true)
                    }
                }
            }
            SimpleStep.PORTRAIT -> {
                val settings = editorState.portrait
                container.addView(CheckBox(this).apply {
                    text = "Làm mịn da"
                    setTextColor(android.graphics.Color.WHITE)
                    maxLines = 1
                    isChecked = settings.skinEnabled
                    setOnCheckedChangeListener { _, checked ->
                        updateEditorState(editorState.copy(portrait = editorState.portrait.copy(skinEnabled = checked)), render = false)
                        setStatus("Đã lưu cài đặt chân dung; xử lý AI chân dung chưa được cấu hình.")
                    }
                })
                container.addView(CheckBox(this).apply {
                    text = "Giữ nốt ruồi"
                    setTextColor(android.graphics.Color.WHITE)
                    maxLines = 1
                    isChecked = settings.keepMoles
                    setOnCheckedChangeListener { _, checked ->
                        updateEditorState(editorState.copy(portrait = editorState.portrait.copy(keepMoles = checked)), render = false)
                    }
                })
                addEditorButton(container, "Kiểu trang điểm") {
                    val styles = MakeupStyle.entries
                    AlertDialog.Builder(this)
                        .setTitle("Kiểu trang điểm")
                        .setItems(styles.map { it.label }.toTypedArray()) { _, which ->
                            val style = styles[which]
                            updateEditorState(editorState.copy(portrait = editorState.portrait.copy(makeupStyle = style)), render = false)
                            setStatus("Đã lưu kiểu ${style.label}; bộ xử lý trang điểm chưa được cấu hình.")
                        }
                        .show()
                }
            }
            SimpleStep.BLUR_BG, SimpleStep.REMOVE_OBJECT -> {
                addEditorButton(container, if (editorState.pro.hasRegionMask) "Tắt vùng chọn" else "Vẽ vùng chọn") {
                    val enabled = !editorState.pro.hasRegionMask
                    updateEditorState(editorState.copy(pro = editorState.pro.copy(hasRegionMask = enabled)), render = false)
                    maskCanvas.isEnabled = enabled
                    maskCanvas.visibility = if (enabled) View.VISIBLE else View.GONE
                    if (!enabled) maskCanvas.clearMask()
                    setStatus(if (enabled) "Vẽ vùng cần xử lý trên ảnh." else "Đã tắt vùng chọn.")
                }
                addEditorButton(container, "Xóa vùng") {
                    maskCanvas.clearMask()
                    updateEditorState(editorState.copy(pro = editorState.pro.copy(hasRegionMask = false)), render = false)
                    maskCanvas.visibility = View.GONE
                }
            }
        }
    }

    private fun showEffectsDialog() {
        val effects = EffectCatalog.all20Effects
        val selectedIds = editorState.pro.effectLayers.mapTo(mutableSetOf()) { it.id }
        val checked = BooleanArray(effects.size) { index ->
            effects[index].first in selectedIds
        }
        AlertDialog.Builder(this)
            .setTitle("Hiệu ứng (tối đa 4 lớp)")
            .setMultiChoiceItems(effects.map { it.second }.toTypedArray(), checked) { dialog, index, isChecked ->
                val (layers, error) = EffectCatalog.toggleEffect(
                    editorState.pro.effectLayers,
                    effects[index].first,
                    effects[index].second
                )
                if (error != null) {
                    (dialog as? AlertDialog)?.listView?.setItemChecked(index, false)
                    setStatus(error)
                } else {
                    if (isChecked) selectedIds.add(effects[index].first)
                    else selectedIds.remove(effects[index].first)
                    updateEditorState(editorState.copy(pro = editorState.pro.copy(effectLayers = layers)), render = false)
                }
            }
            .setPositiveButton("Xong") { _, _ ->
                setStatus("Đã lưu ${editorState.pro.effectLayers.size} lớp hiệu ứng.")
            }
            .setNeutralButton("Đổi vị trí ngẫu nhiên") { _, _ ->
                val target = editorState.pro.effectLayers.firstOrNull { it.id in selectedIds }
                    ?: editorState.pro.effectLayers.firstOrNull()
                if (target == null) {
                    setStatus("Chọn ít nhất một hiệu ứng trước.")
                } else {
                    val randomized = EffectCatalog.randomizeEffectPosition(editorState.pro.effectLayers, target.id)
                    updateEditorState(editorState.copy(pro = editorState.pro.copy(effectLayers = randomized)), render = false)
                    setStatus("Đã đổi seed/vị trí gợi ý cho ${target.name}.")
                }
            }
            .show()
    }

    private fun runBatchCopy() {
        if (editorState.photoId == NO_PHOTO_ID) {
            setStatus("Chọn ảnh nguồn trước khi chạy batch.")
            return
        }
        val targetIds = recentPhotos.map { it.uri.toString() }
            .distinct()
            .filterNot { it == editorState.photoId }
        if (targetIds.isEmpty()) {
            setStatus("Chưa có ảnh gần đây khác để nhận thiết lập.")
            return
        }
        val targets = targetIds.map { id ->
            photoStates[id] ?: PhotoEditorState(photoId = id).also { photoStates[id] = it }
        }
        val summary = BatchEditorEngine.runBatch(
            source = editorState,
            targets = targets,
            options = BatchCopyOptions()
        ) { pasted -> Result.success(pasted) }

        summary.results.forEach { result ->
            result.outputState?.let { output -> photoStates[result.photoId] = output }
        }
        if (summary.isCompleteAndValid) {
            setStatus("Đã sao chép thiết lập vào ${summary.completed} hồ sơ ảnh (chưa xuất ảnh).")
        } else {
            val failures = summary.results.filterNot { it.success }
            setStatus("Batch chưa hoàn tất hợp lệ (${summary.completed}/${summary.total}); lỗi: ${
                failures.joinToString { it.error ?: "kết quả không hợp lệ" }
            }")
        }
    }

    private fun showCameraTetherGuide() {
        AlertDialog.Builder(this)
            .setTitle("Canon Camera Connect")
            .setMessage(CameraTetherGuide.guideForModel("canon_connect").joinToString("\n\n"))
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun configureEditorActions() {
        findViewById<Button>(R.id.btnPickImage).setOnClickListener {
            pickImageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        findViewById<Button>(R.id.btnRotate).setOnClickListener {
            currentPhoto?.let {
                replaceCurrentPhoto(ImageAdjustments.rotate(it, 90f))
            } ?: setStatus("Chọn ảnh trước khi xoay.")
        }
        findViewById<Button>(R.id.btnCrop).setOnClickListener {
            currentPhoto?.let {
                replaceCurrentPhoto(ImageAdjustments.cropSquare(it))
            } ?: setStatus("Chọn ảnh trước khi cắt.")
        }
        findViewById<Button>(R.id.btnAutoEnhance).setOnClickListener {
            currentPhoto?.let {
                autoColorSwitch.isChecked = true
                updateEditorState(editorState.copy(autoNormalized = true), render = false)
                renderCurrentPhoto()
            } ?: setStatus("Chọn ảnh trước khi tự chỉnh.")
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener { saveCurrentImage() }
    }

    private fun configureAutoColor() {
        autoColorSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                currentPhoto?.let { renderCurrentPhoto() }
                setStatus("AutoColor đã bật cho ảnh đang chọn.")
            } else {
                currentPhoto?.let { renderCurrentPhoto() }
                setStatus("AutoColor đã tắt.")
            }
        }
    }

    private fun configureWatchNewPhotos() {
        watchNewPhotosSwitch.setOnCheckedChangeListener { _, watching ->
            manualPhotoLocked = !watching && currentPhoto != null
            if (watching) {
                if (!hasMediaReadPermission()) requestMediaReadPermission()
                startWatcher()
            } else {
                if (::watcher.isInitialized) watcher.stop()
                setStatus("Theo dõi ảnh mới đã tắt; ảnh đang chọn được giữ nguyên.")
            }
        }
    }

    private fun configureWindowInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val root = findViewById<View>(R.id.studioRoot)
        val left = root.paddingLeft
        val right = root.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(left, systemBars.top, right, systemBars.bottom)
            windowInsets
        }
    }

    private fun requestMediaReadPermission() {
        if (hasMediaReadPermission()) return
        readPermissionLauncher.launch(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
        )
    }

    private fun hasMediaReadPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun startWatcher() {
        if (!::watcher.isInitialized || !watchNewPhotosSwitch.isChecked) return
        watcher.startAutoColorLoop(selectedFolderUri)
        if (!hasMediaReadPermission() && selectedFolderUri == null) {
            setStatus("Cấp quyền đọc ảnh hoặc chọn thư mục SAF để quét Camera Connect.")
        } else {
            setStatus("Đang theo dõi ảnh mới; ảnh đã chọn sẽ chỉ đổi khi có ảnh mới.")
        }
    }

    private fun restartWatcherIfEnabled() {
        if (watchNewPhotosSwitch.isChecked && ::watcher.isInitialized) {
            watcher.stop()
            startWatcher()
        }
    }

    private fun loadPhoto(uri: Uri, fromWatcher: Boolean = false) {
        val generation = ++photoLoadGeneration
        lifecycleScope.launch {
            setStatus("Đang mở ảnh...")
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeBitmap(uri, 2048) }
                    ?: throw IOException("Không giải mã được ảnh.")
                if (generation != photoLoadGeneration) return@launch
                if (fromWatcher && (!watchNewPhotosSwitch.isChecked || manualPhotoLocked)) return@launch
                currentPhoto = bitmap
                imagePreview.beforeBitmap = bitmap
                imagePreview.afterBitmap = bitmap
                val photoId = uri.toString()
                editorState = photoStates[photoId] ?: PhotoEditorState(
                    photoId = photoId,
                    mode = editorState.mode
                ).also { photoStates[photoId] = it }
                activeLook = Look.entries.firstOrNull { it.name == editorState.presetId } ?: Look.Original
                selectedAiPreset = aiPresets.firstOrNull { it.id == editorState.presetId }
                aiStrength = selectedAiPreset?.strengthDefault?.coerceIn(0f, 1f) ?: 0.5f
                maskCanvas.setImageSize(bitmap.width, bitmap.height)
                maskCanvas.clearMask()
                emptyPreview.visibility = View.GONE
                renderEditorPanels()
                val maskEnabled = selectedAiPreset?.needsMask == true || editorState.pro.hasRegionMask
                maskCanvas.isEnabled = maskEnabled
                maskCanvas.visibility = if (maskEnabled) View.VISIBLE else View.GONE
                selectedAiPreset?.let { aiPresetBar.selectPresetById(it.id) } ?: aiPresetBar.clearSelection()
                renderCurrentPhoto()
            } catch (error: Exception) {
                setStatus("Không thể mở ảnh: ${error.localizedMessage ?: "lỗi không xác định"}")
            }
        }
    }

    private fun decodeBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun loadRecentPhoto(photo: DetectedPhoto) {
        manualPhotoLocked = !watchNewPhotosSwitch.isChecked
        loadPhoto(photo.uri)
        setStatus("Đang mở ${photo.displayName} · ${photo.sourceFolder}")
    }

    private fun addRecentPhoto(photo: DetectedPhoto) {
        recentPhotos.removeAll { it.uri == photo.uri }
        recentPhotos.add(0, photo)
        while (recentPhotos.size > MAX_RECENT_PHOTOS) recentPhotos.removeAt(recentPhotos.lastIndex)
        if (::recentAdapter.isInitialized) recentAdapter.submitList(recentPhotos.toList())
    }

    private fun renderCurrentPhoto() {
        val source = currentPhoto ?: return
        val autoColor = autoColorSwitch.isChecked && editorState.autoNormalized
        val look = activeLook
        val preset = selectedAiPreset
        val strength = aiStrength
        lifecycleScope.launch {
            try {
                val (base, preview) = withContext(Dispatchers.Default) {
                    val enhanced = if (autoColor) ImageAdjustments.autoEnhance(source) else source
                    val adjusted = ImageAdjustments.render(enhanced, look)
                    val matrixPreset = preset?.matrixPreset
                    val output = if (matrixPreset == null) adjusted
                    else ColorFilterEngine.applyMatrixPreset(adjusted, matrixPreset, strength)
                    adjusted to output
                }
                currentBaseBitmap = base
                currentPreview = preview
                imagePreview.beforeBitmap = source
                imagePreview.afterBitmap = preview
                emptyPreview.visibility = View.GONE
            } catch (error: Exception) {
                setStatus("Không thể xử lý ảnh: ${error.localizedMessage ?: "lỗi không xác định"}")
            }
        }
    }

    private fun replaceCurrentPhoto(bitmap: Bitmap) {
        currentPhoto = bitmap
        maskCanvas.setImageSize(bitmap.width, bitmap.height)
        maskCanvas.clearMask()
        renderCurrentPhoto()
    }

    private fun applyAiPreset(preset: AiPreset, strength: Float) {
        val source = currentBaseBitmap
        if (source == null) {
            setStatus("Chọn ảnh trước khi áp dụng preset.")
            return
        }
        lifecycleScope.launch {
            try {
                val mask = if (preset.needsMask) {
                    maskCanvas.exportMaskBitmap(source.width, source.height)
                } else null
                if (preset.needsMask && mask == null) {
                    setStatus("Hãy bật chế độ mask và vẽ vùng cần chỉnh trước.")
                    return@launch
                }
                when (val result = aiService.applyPreset(AiEditRequest(preset, source, mask, strength))) {
                    is AiEditResult.Success -> {
                        selectedAiPreset = null
                        updateEditorState(editorState.copy(presetId = null), render = false)
                        aiPresetBar.clearSelection()
                        replaceCurrentPhoto(result.outputBitmap)
                        setStatus("Đã áp dụng ${preset.title}.")
                    }
                    is AiEditResult.Error -> setStatus("${result.message} Bản xem trước màu vẫn được giữ.")
                }
            } catch (error: Exception) {
                setStatus("Không thể áp dụng preset: ${error.localizedMessage ?: "lỗi không xác định"}")
            }
        }
    }

    private fun saveCurrentImage() {
        ExportSheetDialog(
            context = this,
            totalPhotos = recentPhotos.distinctBy { it.uri }.size
        ) { config ->
            exportImages(config)
        }.show()
    }

    private fun exportImages(config: ExportConfig) {
        if (config.format != ExportFormatOption.JPEG) {
            setStatus(
                "${config.format.label} chỉ được lưu làm cấu hình; cần native/backend để xuất 16-bit. " +
                    "Chưa tạo tệp."
            )
            return
        }
        if (config.exportAll) {
            exportAllRecentPhotos(config)
            return
        }
        val bitmap = currentPreview ?: run {
            setStatus("Chọn ảnh trước khi xuất.")
            return
        }
        lifecycleScope.launch {
            try {
                val prepared = withContext(Dispatchers.Default) {
                    applyExportOptions(bitmap, config)
                }
                writeJpeg(prepared, config.quality)
                setStatus("Đã xuất JPEG vào Pictures/AnhNhanh. EXIF/GPS chưa được sao chép.")
            } catch (error: Exception) {
                setStatus("Xuất ảnh thất bại: ${error.localizedMessage ?: "lỗi không xác định"}")
            }
        }
    }

    private fun exportAllRecentPhotos(config: ExportConfig) {
        val photos = recentPhotos.distinctBy { it.uri }
        if (photos.isEmpty()) {
            setStatus("Không có ảnh gần đây để xuất.")
            return
        }
        val selectedPhotoId = editorState.photoId
        val selectedPreview = currentPreview
        val autoColorEnabled = autoColorSwitch.isChecked
        val stateSnapshot = photoStates.toMap()
        lifecycleScope.launch {
            var completed = 0
            for (photo in photos) {
                try {
                    val isCurrentPhoto = photo.uri.toString() == selectedPhotoId
                    val output = if (isCurrentPhoto) {
                        selectedPreview ?: throw IOException("Ảnh đang chọn chưa sẵn sàng.")
                    } else {
                        val source = withContext(Dispatchers.IO) { decodeBitmap(photo.uri, 2048) }
                            ?: throw IOException("Không giải mã được ${photo.displayName}.")
                        val state = stateSnapshot[photo.uri.toString()]
                            ?: PhotoEditorState(photo.uri.toString())
                        val autoNormalize = autoColorEnabled && state.autoNormalized
                        withContext(Dispatchers.Default) { renderForExport(source, state, autoNormalize) }
                    }
                    val prepared = withContext(Dispatchers.Default) { applyExportOptions(output, config) }
                    writeJpeg(prepared, config.quality)
                    completed++
                } catch (error: Exception) {
                    setStatus(
                        "Xuất hàng loạt dừng sau $completed/${photos.size} ảnh: " +
                            (error.localizedMessage ?: "lỗi không xác định")
                    )
                    return@launch
                }
            }
            setStatus("Đã xuất $completed/${photos.size} ảnh JPEG. EXIF/GPS chưa được sao chép.")
        }
    }

    private fun renderForExport(source: Bitmap, state: PhotoEditorState, autoNormalize: Boolean): Bitmap {
        val enhanced = if (autoNormalize) {
            ImageAdjustments.autoEnhance(source)
        } else {
            source
        }
        val look = Look.entries.firstOrNull { it.name == state.presetId } ?: Look.Original
        val adjusted = ImageAdjustments.render(enhanced, look)
        val preset = aiPresets.firstOrNull { it.id == state.presetId }
        val matrixPreset = preset?.matrixPreset ?: return adjusted
        return ColorFilterEngine.applyMatrixPreset(
            adjusted,
            matrixPreset,
            preset.strengthDefault.coerceIn(0f, 1f)
        )
    }

    private fun applyExportOptions(bitmap: Bitmap, config: ExportConfig): Bitmap {
        val maxEdge = config.longEdgePx
        val scaled = if (maxEdge != null && maxOf(bitmap.width, bitmap.height) > maxEdge) {
            val scale = maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        return ImageAdjustments.sharpen(scaled, config.sharpen)
    }

    private suspend fun writeJpeg(bitmap: Bitmap, quality: Int) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(
                MediaStore.Images.Media.DISPLAY_NAME,
                "AnhNhanh_${System.currentTimeMillis()}_${java.util.UUID.randomUUID()}.jpg"
            )
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AnhNhanh")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Không tạo được tệp ảnh.")
        try {
            contentResolver.openOutputStream(uri)?.use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(0, 100), output)) {
                    throw IOException("Không mã hóa được ảnh.")
                }
            } ?: throw IOException("Không ghi được tệp ảnh.")
        } catch (error: Exception) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun loadPoseGuides(): List<PoseGuide> {
        val json = assets.open("poses_lowpoly.json").bufferedReader().use { it.readText() }
        val array = JSONArray(json)
        return List(array.length()) { index ->
            val item = array.getJSONObject(index)
            PoseGuide(
                id = item.getString("id"),
                title = item.getString("title"),
                group = item.getString("group"),
                framing = item.getString("framing"),
                lowPolyHint = item.getString("lowPolyHint")
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun setStatus(message: String) {
        if (::statusView.isInitialized) statusView.text = message
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private data class PoseGuide(
        val id: String,
        val title: String,
        val group: String,
        val framing: String,
        val lowPolyHint: String
    )

    private enum class Look(val title: String) {
        Original("Gốc"), Warm("Ấm"), Cool("Mát"), Mono("Đen trắng"), Vivid("Rực")
    }

    private object ImageAdjustments {
        fun render(source: Bitmap, look: Look): Bitmap {
            val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(source.width * source.height)
            source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            pixels.indices.forEach { index ->
                val color = pixels[index]
                var red = color shr 16 and 0xff
                var green = color shr 8 and 0xff
                var blue = color and 0xff
                val luminance = red * 0.299f + green * 0.587f + blue * 0.114f
                when (look) {
                    Look.Warm -> {
                        red = (red * 1.06f).toInt().coerceAtMost(255)
                        blue = (blue * 0.92f).toInt()
                    }
                    Look.Cool -> {
                        blue = (blue * 1.08f).toInt().coerceAtMost(255)
                        red = (red * 0.94f).toInt()
                    }
                    Look.Mono -> {
                        red = luminance.toInt()
                        green = luminance.toInt()
                        blue = luminance.toInt()
                    }
                    Look.Vivid -> {
                        red = ((red - luminance) * 1.18f + luminance).toInt()
                        green = ((green - luminance) * 1.18f + luminance).toInt()
                        blue = ((blue - luminance) * 1.18f + luminance).toInt()
                    }
                    Look.Original -> Unit
                }
                pixels[index] = (color and -0x1000000) or
                    (red.coerceIn(0, 255) shl 16) or
                    (green.coerceIn(0, 255) shl 8) or
                    blue.coerceIn(0, 255)
            }
            output.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            return output
        }

        fun autoEnhance(source: Bitmap): Bitmap {
            val sampleStep = maxOf(1, source.width * source.height / 40_000)
            var totalLuminance = 0L
            var sampleCount = 0
            var index = 0
            while (index < source.width * source.height) {
                val pixel = source.getPixel(index % source.width, index / source.width)
                totalLuminance += (pixel shr 16 and 255) * 299L +
                    (pixel shr 8 and 255) * 587L +
                    (pixel and 255) * 114L
                sampleCount++
                index += sampleStep
            }
            val average = if (sampleCount == 0) 128f else totalLuminance.toFloat() / sampleCount / 1000f
            val brightness = ((128f - average) / 255f).coerceIn(-0.18f, 0.22f)
            val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(source.width * source.height)
            source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            pixels.indices.forEach { i ->
                val pixel = pixels[i]
                fun adjust(value: Int): Int =
                    ((value - 128) * 1.08f + 128 + brightness * 255).toInt().coerceIn(0, 255)
                pixels[i] = (pixel and -0x1000000) or
                    (adjust(pixel shr 16 and 255) shl 16) or
                    (adjust(pixel shr 8 and 255) shl 8) or
                    adjust(pixel and 255)
            }
            output.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            return output
        }

        fun rotate(source: Bitmap, degrees: Float): Bitmap {
            val matrix = Matrix().apply { postRotate(degrees) }
            return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }

        fun cropSquare(source: Bitmap): Bitmap {
            val side = minOf(source.width, source.height)
            return Bitmap.createBitmap(
                source,
                (source.width - side) / 2,
                (source.height - side) / 2,
                side,
                side
            )
        }

        fun sharpen(source: Bitmap, level: SharpenLevel): Bitmap {
            val amount = when (level) {
                SharpenLevel.OFF -> return source
                SharpenLevel.LIGHT -> 0.12f
                SharpenLevel.MEDIUM -> 0.24f
                SharpenLevel.STRONG -> 0.4f
            }
            if (source.width < 3 || source.height < 3) return source

            val width = source.width
            val height = source.height
            val input = IntArray(width * height)
            source.getPixels(input, 0, width, 0, 0, width, height)
            val output = input.copyOf()

            fun channel(pixel: Int, shift: Int): Int = pixel shr shift and 0xff
            fun sharpenChannel(center: Int, neighbors: Int): Int =
                (center * (1f + 4f * amount) - neighbors * amount).toInt().coerceIn(0, 255)

            for (y in 1 until height - 1) {
                for (x in 1 until width - 1) {
                    val index = y * width + x
                    val center = input[index]
                    val top = input[index - width]
                    val bottom = input[index + width]
                    val left = input[index - 1]
                    val right = input[index + 1]
                    val red = sharpenChannel(
                        channel(center, 16),
                        channel(top, 16) + channel(bottom, 16) + channel(left, 16) + channel(right, 16)
                    )
                    val green = sharpenChannel(
                        channel(center, 8),
                        channel(top, 8) + channel(bottom, 8) + channel(left, 8) + channel(right, 8)
                    )
                    val blue = sharpenChannel(
                        channel(center, 0),
                        channel(top, 0) + channel(bottom, 0) + channel(left, 0) + channel(right, 0)
                    )
                    output[index] = (center and -0x1000000) or (red shl 16) or (green shl 8) or blue
                }
            }
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(output, 0, width, 0, 0, width, height)
            }
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "photo_editor"
        private const val KEY_FOLDER_URI = "watch_folder"
        private const val KEY_FAVORITE_PRESETS = "favorite_preset_ids"
        private const val MAX_RECENT_PHOTOS = 30
        private const val NO_PHOTO_ID = "no-photo-selected"
    }
}

private class RecentPhotoAdapter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onClick: (DetectedPhoto) -> Unit
) : RecyclerView.Adapter<RecentPhotoAdapter.PhotoHolder>() {
    private val items = mutableListOf<DetectedPhoto>()

    class PhotoHolder(val root: LinearLayout, val image: ImageView, val label: TextView) :
        RecyclerView.ViewHolder(root) {
        var imageLoadJob: Job? = null
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): PhotoHolder {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = RecyclerView.LayoutParams(dp(76), RecyclerView.LayoutParams.MATCH_PARENT)
            setPadding(dp(3), dp(2), dp(3), dp(2))
        }
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(48))
        }
        val label = TextView(context).apply {
            setTextColor(android.graphics.Color.WHITE)
            textSize = 10f
            maxLines = 1
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(70), dp(18))
        }
        root.addView(image)
        root.addView(label)
        return PhotoHolder(root, image, label)
    }

    override fun onBindViewHolder(holder: PhotoHolder, position: Int) {
        val item = items[position]
        holder.label.text = item.displayName
        holder.image.tag = item.uri
        holder.image.setImageResource(android.R.drawable.ic_menu_gallery)
        holder.imageLoadJob?.cancel()
        holder.imageLoadJob = scope.launch {
            val thumbnail = withContext(Dispatchers.IO) {
                decodeThumbnail(context, item.uri)
            }
            if (holder.image.tag == item.uri && thumbnail != null) holder.image.setImageBitmap(thumbnail)
        }
        holder.root.setOnClickListener {
            val currentPosition = holder.bindingAdapterPosition
            if (currentPosition != RecyclerView.NO_POSITION) onClick(items[currentPosition])
        }
    }

    override fun onViewRecycled(holder: PhotoHolder) {
        holder.imageLoadJob?.cancel()
        holder.image.tag = null
        holder.image.setImageDrawable(null)
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = items.size

    fun submitList(photos: List<DetectedPhoto>) {
        items.clear()
        items.addAll(photos)
        notifyDataSetChanged()
    }

    private fun decodeThumbnail(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 160 || bounds.outHeight / sample > 160) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}
