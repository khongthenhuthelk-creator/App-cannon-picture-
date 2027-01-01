package vn.anhnhanh.editor

import android.content.ContentValues
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import vn.anhnhanh.editor.ai.AiEditRequest
import vn.anhnhanh.editor.ai.AiPreset
import vn.anhnhanh.editor.ai.AiPresetRepository
import vn.anhnhanh.editor.ai.AiEditResult
import vn.anhnhanh.editor.ai.StubAiEditService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PhotoEditorApp() }
    }
}

private enum class Look(val title: String) {
    Original("Gốc"), Warm("Ấm"), Cool("Mát"), Mono("Đen trắng"), Vivid("Rực rỡ")
}

@Composable
private fun PhotoEditorApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var original by remember { mutableStateOf<Bitmap?>(null) }
    var edited by remember { mutableStateOf<Bitmap?>(null) }
    var look by remember { mutableStateOf(Look.Original) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var folderUri by remember {
        mutableStateOf(
            context.getSharedPreferences("photo_editor", Context.MODE_PRIVATE)
                .getString("watch_folder", null)?.let(Uri::parse)
        )
    }
    var knownFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scanInitialized by remember(folderUri) { mutableStateOf(false) }
    var newPhoto by remember { mutableStateOf<Uri?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Chọn ảnh để bắt đầu chỉnh sửa.") }
    var busy by remember { mutableStateOf(false) }
    val aiPresets = remember { AiPresetRepository(context).loadPresets() }
    val aiService = remember { StubAiEditService() }
    var selectedPreset by remember { mutableStateOf<AiPreset?>(null) }
    var aiStrength by remember { mutableFloatStateOf(0.5f) }
    var maskMode by remember { mutableStateOf(false) }
    var maskStrokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
    var maskViewSize by remember { mutableStateOf(Size.Zero) }
    var maskBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            busy = true
            message = "Đang mở ảnh…"
            // The picker callback cannot suspend; decode is moved to the composition effect below.
            newPhoto = uri
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(uri, flags)
                context.getSharedPreferences("photo_editor", Context.MODE_PRIVATE)
                    .edit().putString("watch_folder", uri.toString()).apply()
                folderUri = uri
                knownFiles = emptySet()
                message = "Đã chọn thư mục. Đang theo dõi ảnh mới khi app mở."
            } catch (error: SecurityException) {
                message = "Không lưu được quyền truy cập thư mục: ${error.localizedMessage ?: "bị từ chối"}"
            }
        }
    }

    LaunchedEffect(newPhoto) {
        val uri = newPhoto ?: return@LaunchedEffect
        try {
            val bitmap = withContext(Dispatchers.IO) {
                decodeBitmap(context.contentResolver, uri)
            } ?: throw IOException("Không đọc được ảnh.")
            original = bitmap
            edited = bitmap
            look = Look.Original
            brightness = 0f
            contrast = 1f
            selectedPreset = null
            maskMode = false
            maskStrokes = emptyList()
            maskBitmap = null
            message = "Đã mở ảnh."
        } catch (error: Exception) {
            message = "Không thể mở ảnh: ${error.localizedMessage ?: "lỗi không xác định"}"
        } finally {
            busy = false
            newPhoto = null
        }
    }

    LaunchedEffect(folderUri) {
        val folder = folderUri ?: return@LaunchedEffect
        while (isActive) {
            try {
                val files = withContext(Dispatchers.IO) {
                    DocumentFile.fromTreeUri(context, folder)?.listFiles()
                        ?.filter { it.isFile && (it.type?.startsWith("image/") == true || it.name?.matches(Regex("(?i).*\\.(jpe?g|png|webp|heic)$")) == true) }
                        .orEmpty()
                }
                val current = files.map { it.uri.toString() }.toSet()
                val added = current - knownFiles
                if (scanInitialized && added.isNotEmpty()) {
                    val latest = files.filter { it.uri.toString() in added }.maxByOrNull { it.lastModified() }
                    if (latest != null) {
                        newPhoto = latest.uri
                        message = "Đã phát hiện ảnh mới: ${latest.name ?: "ảnh mới"}"
                    }
                }
                knownFiles = current
                scanInitialized = true
                scanning = true
            } catch (error: Exception) {
                scanning = false
                message = "Không quét được thư mục: ${error.localizedMessage ?: "lỗi truy cập"}"
            }
            delay(1_000)
        }
    }

    LaunchedEffect(original, look, brightness, contrast) {
        val source = original ?: return@LaunchedEffect
        busy = true
        edited = withContext(Dispatchers.Default) {
            ImageAdjustments.render(source, look, brightness, contrast)
        }
        busy = false
    }

    val saveImage: () -> Unit = {
        val bitmap = edited
        if (bitmap == null) {
            message = "Hãy chọn ảnh trước khi lưu."
        } else {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "AnhNhanh_${System.currentTimeMillis()}.jpg")
                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AnhNhanh")
                        }
                        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            ?: throw IOException("Không tạo được tệp ảnh.")
                        try {
                            context.contentResolver.openOutputStream(uri)?.use {
                                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) {
                                    throw IOException("Không mã hóa được ảnh.")
                                }
                            } ?: throw IOException("Không ghi được tệp ảnh.")
                        } catch (error: Exception) {
                            context.contentResolver.delete(uri, null, null)
                            throw error
                        }
                    }
                    message = "Đã lưu vào Pictures/AnhNhanh."
                } catch (error: Exception) {
                    message = "Lưu ảnh thất bại: ${error.localizedMessage ?: "lỗi không xác định"}"
                } finally {
                    busy = false
                }
            }
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ảnh Nhanh", style = MaterialTheme.typography.headlineSmall)
                        Text("Chỉnh ảnh gọn nhẹ, lưu trực tiếp vào máy", style = MaterialTheme.typography.bodySmall)
                    }
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }

                Card(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val bitmap = edited
                        if (bitmap == null) {
                            Text("Ảnh của bạn sẽ hiện ở đây", modifier = Modifier.padding(24.dp))
                        } else {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Ảnh đang chỉnh sửa",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        }
                        if (maskMode && bitmap != null) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(bitmap) {
                                        detectDragGestures(
                                            onDragStart = { point ->
                                                maskStrokes = maskStrokes + listOf(listOf(point))
                                            },
                                            onDrag = { _, drag ->
                                                val lastStroke = maskStrokes.lastOrNull().orEmpty()
                                                if (lastStroke.isNotEmpty()) {
                                                    val last = lastStroke.last()
                                                    val updated = lastStroke + (last + drag)
                                                    maskStrokes = maskStrokes.dropLast(1) + listOf(updated)
                                                }
                                            }
                                        )
                                    }
                            ) {
                                maskViewSize = size
                                maskStrokes.forEach { stroke ->
                                    if (stroke.size == 1) {
                                        drawCircle(
                                            color = Color(1f, 0f, 0f, 0.42f),
                                            radius = 24f,
                                            center = stroke.first()
                                        )
                                    } else {
                                        for (index in 1 until stroke.size) {
                                            drawLine(
                                                color = Color(1f, 0f, 0f, 0.42f),
                                                start = stroke[index - 1],
                                                end = stroke[index],
                                                strokeWidth = 48f
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { pickImage.launch("image/*") }, modifier = Modifier.weight(1f)) {
                        Text("Chọn ảnh")
                    }
                    OutlinedButton(onClick = {
                        original?.let {
                            val rotated = ImageAdjustments.rotate(it, 90f)
                            original = rotated
                            edited = rotated
                        }
                    }) {
                        Text("Xoay")
                    }
                    OutlinedButton(onClick = {
                        original?.let {
                            edited = ImageAdjustments.crop(it, 1, 1)
                            original = edited
                            message = "Đã cắt vuông ở giữa ảnh."
                        }
                    }) { Text("Cắt vuông") }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Look.entries.forEach { option ->
                        if (look == option) Button(onClick = { look = option }) { Text(option.title) }
                        else OutlinedButton(onClick = { look = option }) { Text(option.title) }
                    }
                    OutlinedButton(onClick = {
                        val source = original
                        if (source != null) {
                            busy = true
                            scope.launch {
                                try {
                                    val adjusted = withContext(Dispatchers.Default) {
                                        ImageAdjustments.autoEnhance(source)
                                    }
                                    original = adjusted
                                    edited = adjusted
                                    look = Look.Original
                                    brightness = 0f
                                    contrast = 1f
                                    message = "Đã tự cân sáng và tương phản."
                                } catch (error: Exception) {
                                    message = "Tự chỉnh thất bại: ${error.localizedMessage ?: "lỗi xử lý ảnh"}"
                                } finally {
                                    busy = false
                                }
                            }
                        } else message = "Hãy chọn ảnh trước."
                    }) { Text("Tự chỉnh") }
                }

                Text("Hiệu ứng AI", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    aiPresets.forEach { preset ->
                        if (selectedPreset?.id == preset.id) {
                            Button(onClick = {
                                selectedPreset = preset
                                aiStrength = preset.strengthDefault
                                maskMode = preset.needsMask
                                maskStrokes = emptyList()
                                maskBitmap = null
                            }) { Text(preset.title) }
                        } else {
                            OutlinedButton(onClick = {
                                selectedPreset = preset
                                aiStrength = preset.strengthDefault
                                maskMode = preset.needsMask
                                maskStrokes = emptyList()
                                maskBitmap = null
                            }) { Text(preset.title) }
                        }
                    }
                }

                if (selectedPreset != null) {
                    Text(
                        "Cường độ AI: ${((aiStrength * 100).toInt())}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = aiStrength,
                        onValueChange = { aiStrength = it.coerceIn(0f, 1f) },
                        valueRange = 0f..1f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (maskMode) {
                            OutlinedButton(onClick = {
                                maskStrokes = emptyList()
                                maskBitmap = null
                            }) { Text("Xóa mask") }
                        }
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            onClick = {
                                val preset = selectedPreset
                                val source = edited
                                if (preset == null || source == null) {
                                    message = "Hãy chọn ảnh và hiệu ứng trước."
                                } else {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val generatedMask = if (preset.needsMask && maskStrokes.isNotEmpty()) {
                                                createMaskBitmap(source, maskViewSize, maskStrokes)
                                            } else {
                                                maskBitmap
                                            }
                                            val result = aiService.applyPreset(
                                                AiEditRequest(
                                                    preset = preset,
                                                    sourceBitmap = source,
                                                    maskBitmap = generatedMask,
                                                    strength = aiStrength
                                                )
                                            )
                                            when (result) {
                                                is AiEditResult.Success -> {
                                                    original = result.outputBitmap
                                                    edited = result.outputBitmap
                                                    message = "Đã áp dụng '${preset.title}'."
                                                }
                                                is AiEditResult.Error -> message = result.message
                                            }
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }
                        ) { Text(if (maskMode) "Chạy AI sau khi khoanh" else "Chạy AI") }
                    }
                }

                Text("Độ sáng", style = MaterialTheme.typography.labelLarge)
                Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -0.35f..0.35f)
                Text("Tương phản", style = MaterialTheme.typography.labelLarge)
                Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.6f..1.6f)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { pickFolder.launch(null) }, modifier = Modifier.weight(1f)) {
                        Text(if (folderUri == null) "Theo dõi thư mục" else "Đổi thư mục")
                    }
                    Button(onClick = saveImage, modifier = Modifier.weight(1f)) { Text("Lưu ảnh") }
                }
                Text(
                    text = if (folderUri != null && scanning) "Đang quét thư mục mỗi giây khi app mở. Ảnh mới sẽ được mở tự động." else message,
                    style = MaterialTheme.typography.bodySmall
                )
                if (folderUri != null) {
                    Text(
                        "Kết nối Canon qua USB/PTP chưa được bật trong bản này; hiện có thể theo dõi thư mục ảnh do Camera Connect đồng bộ.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

private fun createMaskBitmap(
    source: Bitmap,
    viewSize: Size,
    strokes: List<List<Offset>>
): Bitmap? {
    if (viewSize.width <= 0f || viewSize.height <= 0f || strokes.isEmpty()) return null

    val mask = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(mask)
    canvas.drawColor(android.graphics.Color.BLACK)
    val paint = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    val scaleX = source.width.toFloat() / viewSize.width
    val scaleY = source.height.toFloat() / viewSize.height
    val scale = (scaleX + scaleY) / 2f

    strokes.forEach { stroke ->
        if (stroke.size == 1) {
            val point = stroke.first()
            canvas.drawCircle(
                point.x * scaleX,
                point.y * scaleY,
                24f * scale,
                paint
            )
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 48f * scale
            for (index in 1 until stroke.size) {
                val previous = stroke[index - 1]
                val current = stroke[index]
                canvas.drawLine(
                    previous.x * scaleX,
                    previous.y * scaleY,
                    current.x * scaleX,
                    current.y * scaleY,
                    paint
                )
            }
            paint.style = Paint.Style.FILL
        }
    }
    return mask
}

private fun decodeBitmap(resolver: ContentResolver, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 3072 || bounds.outHeight / sampleSize > 3072) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}

private object ImageAdjustments {
    fun render(source: Bitmap, look: Look, brightness: Float, contrast: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (index in pixels.indices) {
            val color = pixels[index]
            var red = (color shr 16) and 0xff
            var green = (color shr 8) and 0xff
            var blue = color and 0xff
            val lum = (red * 0.299f + green * 0.587f + blue * 0.114f)
            when (look) {
                Look.Warm -> { red = (red * 1.06f).toInt().coerceAtMost(255); blue = (blue * 0.92f).toInt() }
                Look.Cool -> { blue = (blue * 1.08f).toInt().coerceAtMost(255); red = (red * 0.94f).toInt() }
                Look.Mono -> { red = lum.toInt(); green = lum.toInt(); blue = lum.toInt() }
                Look.Vivid -> {
                    red = ((red - lum) * 1.18f + lum).toInt()
                    green = ((green - lum) * 1.18f + lum).toInt()
                    blue = ((blue - lum) * 1.18f + lum).toInt()
                }
                Look.Original -> Unit
            }
            fun adjust(value: Int): Int =
                (((value - 128) * contrast) + 128 + brightness * 255).toInt().coerceIn(0, 255)
            pixels[index] = (color and -0x1000000) or (adjust(red) shl 16) or (adjust(green) shl 8) or adjust(blue)
        }
        output.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        return output
    }

    fun autoEnhance(source: Bitmap): Bitmap {
        val sampleStep = maxOf(1, source.width * source.height / 40_000)
        val samples = IntArray((source.width * source.height + sampleStep - 1) / sampleStep)
        var count = 0
        var index = 0
        while (index < source.width * source.height) {
            val x = index % source.width
            val y = index / source.width
            val pixel = source.getPixel(x, y)
            samples[count++] = (pixel shr 16 and 255) * 299 + (pixel shr 8 and 255) * 587 + (pixel and 255) * 114
            index += sampleStep
        }
        val average = if (count == 0) 128f else samples.take(count).average().toFloat() / 1000f
        val brightness = ((128f - average) / 255f).coerceIn(-0.18f, 0.22f)
        return render(source, Look.Original, brightness, 1.08f)
    }

    fun rotate(source: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun crop(source: Bitmap, aspectWidth: Int, aspectHeight: Int): Bitmap {
        val targetRatio = aspectWidth.toFloat() / aspectHeight
        val sourceRatio = source.width.toFloat() / source.height
        val width: Int
        val height: Int
        if (sourceRatio > targetRatio) {
            height = source.height
            width = (height * targetRatio).toInt()
        } else {
            width = source.width
            height = (width / targetRatio).toInt()
        }
        return Bitmap.createBitmap(source, (source.width - width) / 2, (source.height - height) / 2, width, height)
    }
}
