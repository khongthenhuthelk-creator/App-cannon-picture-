package vn.anhnhanh.editor

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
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
import vn.anhnhanh.editor.camera.DetectedPhoto
import java.io.IOException

class MainActivity : ComponentActivity() {
    private lateinit var imagePreview: ImageView
    private lateinit var emptyPreview: TextView
    private lateinit var statusView: TextView
    private lateinit var autoColorSwitch: Switch
    private lateinit var folderButton: Button
    private lateinit var recentAdapter: RecentPhotoAdapter
    private lateinit var maskCanvas: MaskCanvasView
    private lateinit var lowPolyOverlay: LowPolyGuideOverlayView
    private lateinit var poseHintView: TextView
    private lateinit var aiPresetBar: AiPresetBarView
    private lateinit var watcher: CanonConnectWatcher
    private lateinit var pickImageLauncher: ActivityResultLauncher<String>
    private lateinit var pickFolderLauncher: ActivityResultLauncher<Uri?>
    private lateinit var readPermissionLauncher: ActivityResultLauncher<String>

    private var selectedFolderUri: Uri? = null
    private var currentPhoto: Bitmap? = null
    private var currentBaseBitmap: Bitmap? = null
    private var currentPreview: Bitmap? = null
    private var selectedAiPreset: AiPreset? = null
    private var aiStrength = 0.5f
    private var activeLook = Look.Original
    private val aiService = StubAiEditService()
    private val recentPhotos = mutableListOf<DetectedPhoto>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_studio_layout)
        bindViews()
        registerLaunchers()
        loadSavedFolder()
        configureRecentPhotos()
        configureAiPresets()
        configurePoses()
        configureLocalFilters()
        configureEditorActions()
        configureAutoColor()

        watcher = CanonConnectWatcher(
            context = this,
            scope = lifecycleScope,
            onNewPhotoDetected = { photo ->
                setStatus("Ảnh Canon mới: ${photo.displayName}")
                addRecentPhoto(photo)
                loadPhoto(photo.uri)
            },
            onScanError = ::setStatus
        )

        if (autoColorSwitch.isChecked && !hasMediaReadPermission()) {
            requestMediaReadPermission()
        }
    }

    override fun onStart() {
        super.onStart()
        if (::watcher.isInitialized && autoColorSwitch.isChecked) startWatcher()
    }

    override fun onStop() {
        if (::watcher.isInitialized) watcher.stop()
        super.onStop()
    }

    private fun bindViews() {
        imagePreview = findViewById(R.id.ivMainPreview)
        emptyPreview = findViewById(R.id.tvEmptyPreview)
        statusView = findViewById(R.id.tvCanonStatus)
        autoColorSwitch = findViewById(R.id.switchAutoColor)
        folderButton = findViewById(R.id.btnPickCanonFolder)
        maskCanvas = findViewById(R.id.maskCanvas)
        lowPolyOverlay = findViewById(R.id.lowPolyOverlay)
        poseHintView = findViewById(R.id.tvPoseHint)
        aiPresetBar = findViewById(R.id.aiPresetBar)
    }

    private fun registerLaunchers() {
        pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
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
            if (autoColorSwitch.isChecked) startWatcher()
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
        aiPresetBar.setPresets(AiPresetRepository(this).loadAllPresets())
        aiPresetBar.listener = object : AiPresetBarView.Listener {
            override fun onPresetSelected(preset: AiPreset) {
                selectedAiPreset = preset
                aiStrength = preset.strengthDefault.coerceIn(0f, 1f)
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
                setOnClickListener {
                    activeLook = look
                    renderCurrentPhoto()
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(40)
            ))
        }
    }

    private fun configureEditorActions() {
        findViewById<Button>(R.id.btnPickImage).setOnClickListener {
            pickImageLauncher.launch("image/*")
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
                renderCurrentPhoto()
            } ?: setStatus("Chọn ảnh trước khi tự chỉnh.")
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener { saveCurrentImage() }
    }

    private fun configureAutoColor() {
        autoColorSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (!hasMediaReadPermission()) requestMediaReadPermission()
                startWatcher()
                currentPhoto?.let { renderCurrentPhoto() }
            } else {
                watcher.stop()
                setStatus("AutoColor đã tắt.")
            }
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
        if (!::watcher.isInitialized || !autoColorSwitch.isChecked) return
        watcher.startAutoColorLoop(selectedFolderUri)
        if (!hasMediaReadPermission() && selectedFolderUri == null) {
            setStatus("Cấp quyền đọc ảnh hoặc chọn thư mục SAF để quét Camera Connect.")
        } else {
            setStatus("AutoColor đang quét ảnh Canon mỗi giây.")
        }
    }

    private fun restartWatcherIfEnabled() {
        if (autoColorSwitch.isChecked && ::watcher.isInitialized) {
            watcher.stop()
            startWatcher()
        }
    }

    private fun loadPhoto(uri: Uri) {
        lifecycleScope.launch {
            setStatus("Đang mở ảnh...")
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeBitmap(uri, 2048) }
                    ?: throw IOException("Không giải mã được ảnh.")
                currentPhoto = bitmap
                maskCanvas.setImageSize(bitmap.width, bitmap.height)
                maskCanvas.clearMask()
                emptyPreview.visibility = View.GONE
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
        val autoColor = autoColorSwitch.isChecked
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
                imagePreview.setImageBitmap(preview)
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
        val bitmap = currentPreview ?: run {
            setStatus("Chọn ảnh trước khi lưu.")
            return
        }
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "AnhNhanh_${System.currentTimeMillis()}.jpg")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AnhNhanh")
                    }
                    val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("Không tạo được tệp ảnh.")
                    try {
                        contentResolver.openOutputStream(uri)?.use {
                            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) {
                                throw IOException("Không mã hóa được ảnh.")
                            }
                        } ?: throw IOException("Không ghi được tệp ảnh.")
                    } catch (error: Exception) {
                        contentResolver.delete(uri, null, null)
                        throw error
                    }
                }
                setStatus("Đã lưu ảnh vào Pictures/AnhNhanh.")
            } catch (error: Exception) {
                setStatus("Lưu ảnh thất bại: ${error.localizedMessage ?: "lỗi không xác định"}")
            }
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
    }

    companion object {
        private const val PREFERENCES_NAME = "photo_editor"
        private const val KEY_FOLDER_URI = "watch_folder"
        private const val MAX_RECENT_PHOTOS = 30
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
