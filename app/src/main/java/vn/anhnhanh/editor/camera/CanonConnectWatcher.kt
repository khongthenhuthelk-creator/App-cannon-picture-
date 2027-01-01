package vn.anhnhanh.editor.camera

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DetectedPhoto(
    val uri: Uri,
    val displayName: String,
    val dateModifiedSec: Long,
    val sourceFolder: String
)

class CanonConnectWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onNewPhotoDetected: (DetectedPhoto) -> Unit,
    private val onScanError: (String) -> Unit = {}
) {
    private var pollJob: Job? = null
    private var lastSeenKey: String? = null

    private val candidateFolders = listOf(
        "DCIM/Camera Connect",
        "Pictures/Camera Connect",
        "Android/data/jp.co.canon.ic.cameraconnect/files",
        "DCIM/CANON"
    )

    fun startAutoColorLoop(customTreeUri: Uri? = null) {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                try {
                    val latest = withContext(Dispatchers.IO) {
                        findLatestPhoto(customTreeUri)
                    }
                    if (latest != null) {
                        val key = "${latest.uri}_${latest.dateModifiedSec}"
                        if (key != lastSeenKey) {
                            lastSeenKey = key
                            onNewPhotoDetected(latest)
                        }
                    }
                } catch (error: SecurityException) {
                    onScanError("Thiếu quyền đọc ảnh. Hãy cấp quyền hoặc chọn thư mục Camera Connect.")
                } catch (error: Exception) {
                    onScanError("Lỗi quét ảnh Canon: ${error.localizedMessage ?: "không xác định"}")
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun findLatestPhoto(customTreeUri: Uri?): DetectedPhoto? {
        val fromMediaStore = if (hasMediaReadPermission()) findLatestMediaStorePhoto() else null
        val fromTree = customTreeUri?.let(::findLatestTreePhoto)
        return listOfNotNull(fromMediaStore, fromTree).maxByOrNull { it.dateModifiedSec }
    }

    private fun hasMediaReadPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun findLatestMediaStorePhoto(): DetectedPhoto? {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.RELATIVE_PATH
        )
        val selection = candidateFolders.joinToString(" OR ") {
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        }
        val selectionArgs = candidateFolders.map { "%$it%" }.toTypedArray()

        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
            val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME))
                ?: "canon.jpg"
            val modified = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED))
            val folder = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH))
                ?: "Camera Connect"
            val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
            return DetectedPhoto(uri, name, modified, folder)
        }
        return null
    }

    private fun findLatestTreePhoto(treeUri: Uri): DetectedPhoto? {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val pending = ArrayDeque<Pair<DocumentFile, Int>>()
        pending.add(root to 0)
        var latest: DetectedPhoto? = null
        var visited = 0

        while (pending.isNotEmpty() && visited < MAX_TREE_ENTRIES) {
            val (directory, depth) = pending.removeFirst()
            for (file in directory.listFiles()) {
                visited++
                if (visited >= MAX_TREE_ENTRIES) break
                if (file.isFile && isImage(file)) {
                    val photo = DetectedPhoto(
                        uri = file.uri,
                        displayName = file.name ?: "canon.jpg",
                        dateModifiedSec = file.lastModified() / 1000L,
                        sourceFolder = directory.uri.toString()
                    )
                    if (latest == null || photo.dateModifiedSec > latest.dateModifiedSec) latest = photo
                } else if (file.isDirectory && depth < MAX_TREE_DEPTH) {
                    pending.add(file to depth + 1)
                }
            }
        }
        return latest
    }

    private fun isImage(file: DocumentFile): Boolean {
        val mime = file.type
        return mime?.startsWith("image/") == true ||
            file.name?.matches(Regex("(?i).*\\.(jpe?g|png|webp|heic)$")) == true
    }

    companion object {
        private const val POLL_INTERVAL_MS = 1_000L
        private const val MAX_TREE_ENTRIES = 2_000
        private const val MAX_TREE_DEPTH = 3
    }
}
