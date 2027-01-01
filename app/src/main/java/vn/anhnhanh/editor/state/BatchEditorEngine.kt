package vn.anhnhanh.editor.state

data class BatchItemResult(
    val photoId: String,
    val success: Boolean,
    val outputState: PhotoEditorState? = null,
    val error: String? = null
)

data class BatchRunSummary(
    val total: Int,
    val completed: Int,
    val results: List<BatchItemResult>
) {
    val isCompleteAndValid: Boolean
        get() = total > 0 &&
            results.size == total &&
            completed == total &&
            results.all { it.success && it.outputState?.photoId == it.photoId && it.error == null } &&
            results.map { it.photoId }.distinct().size == total
}

object BatchEditorEngine {
    fun pasteState(
        source: PhotoEditorState,
        target: PhotoEditorState,
        options: BatchCopyOptions
    ): PhotoEditorState {
        val normalizedFlag =
            if (options.keepPerPhotoNormalization) target.autoNormalized else source.autoNormalized
        val mergedPortrait = if (options.copyPortrait) {
            source.portrait.copy(
                keepMoles = target.portrait.keepMoles,
                ignoredBlemishIds = target.portrait.ignoredBlemishIds
            )
        } else {
            target.portrait
        }
        val mergedEffects = if (options.copyEffects) source.pro.effectLayers.take(MAX_EFFECT_LAYERS)
        else target.pro.effectLayers
        val mergedCurves = if (options.copyProCurves) source.pro.curvePoints else target.pro.curvePoints

        return target.copy(
            autoNormalized = normalizedFlag,
            presetId = if (options.copyColorPreset) source.presetId else target.presetId,
            portrait = mergedPortrait,
            pro = target.pro.copy(curvePoints = mergedCurves, effectLayers = mergedEffects)
        )
    }

    fun runBatch(
        source: PhotoEditorState,
        targets: List<PhotoEditorState>,
        options: BatchCopyOptions,
        processor: (PhotoEditorState) -> Result<PhotoEditorState>
    ): BatchRunSummary {
        val results = ArrayList<BatchItemResult>(targets.size)
        val seenPhotoIds = mutableSetOf(source.photoId)
        var completed = 0

        for (target in targets) {
            if (!seenPhotoIds.add(target.photoId)) {
                results.add(
                    BatchItemResult(
                        photoId = target.photoId,
                        success = false,
                        error = "Ảnh bị lặp hoặc trùng với ảnh nguồn."
                    )
                )
                continue
            }

            val pasted = pasteState(source, target, options)
            val outcome = try {
                processor(pasted)
            } catch (error: Exception) {
                Result.failure(error)
            }
            val output = outcome.getOrNull()
            if (output != null && output.photoId == target.photoId) {
                completed++
                results.add(
                    BatchItemResult(photoId = target.photoId, success = true, outputState = output)
                )
            } else {
                val reason = outcome.exceptionOrNull()?.message
                    ?: "Xử lý thất bại hoặc photoId đầu ra không khớp."
                results.add(BatchItemResult(photoId = target.photoId, success = false, error = reason))
            }
        }

        return BatchRunSummary(total = targets.size, completed = completed, results = results)
    }

    private const val MAX_EFFECT_LAYERS = 4
}
