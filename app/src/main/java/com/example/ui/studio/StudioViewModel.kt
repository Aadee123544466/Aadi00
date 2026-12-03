package com.example.ui.studio

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.camera.model.CapturedMediaItem
import com.example.camera.model.ColorProfile
import com.example.camera.model.ExifMetadataInfo
import com.example.camera.model.LiveHistogramData
import com.example.camera.model.PostProcessParams
import com.example.camera.processing.AiGradeOutcome
import com.example.camera.processing.HybridAiColorCoordinator
import com.example.camera.processing.ImageProcessor
import com.example.camera.processing.MediaStoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudioUiState(
    val mediaItems: List<CapturedMediaItem> = emptyList(),
    val isLoadingList: Boolean = false,
    val selectedItem: CapturedMediaItem? = null,
    val originalPreview: Bitmap? = null,
    val editedPreview: Bitmap? = null,
    val histogram: LiveHistogramData = LiveHistogramData(),
    val exifInfo: ExifMetadataInfo? = null,
    val editParams: PostProcessParams = PostProcessParams(),
    val isProcessingEdit: Boolean = false,
    val isSavingExport: Boolean = false,
    val statusMessage: String? = null,
    val aiErrorMessage: String? = null,
    val showExifDialog: Boolean = false
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val mediaRepo = MediaStoreRepository(application)
    private val aiCoordinator = HybridAiColorCoordinator(application)
    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var editJob: Job? = null

    fun refreshGallery() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingList = true) }
            val items = mediaRepo.loadAppMedia()
            _uiState.update { it.copy(mediaItems = items, isLoadingList = false) }
        }
    }

    fun selectMediaItem(item: CapturedMediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val exif = mediaRepo.readExifMetadata(item)
            val bmp = mediaRepo.loadBitmapForEditing(item.uri, maxEdgePx = 1280)
            val hist = bmp?.let { ImageProcessor.computeHistogram(it) } ?: LiveHistogramData()
            _uiState.update {
                it.copy(
                    selectedItem = item,
                    originalPreview = bmp,
                    editedPreview = bmp,
                    histogram = hist,
                    exifInfo = exif,
                    editParams = PostProcessParams(),
                    statusMessage = null,
                    aiErrorMessage = null
                )
            }
        }
    }

    fun openExternalUri(uri: Uri) {
        val item = CapturedMediaItem(
            uri = uri,
            displayName = "Imported Photo",
            mimeType = "image/*",
            isRawDng = false,
            dateTakenMs = System.currentTimeMillis(),
            sizeBytes = 0L,
            width = 0,
            height = 0
        )
        selectMediaItem(item)
    }

    fun closeDetail() {
        editJob?.cancel()
        _uiState.update {
            it.copy(
                selectedItem = null,
                originalPreview = null,
                editedPreview = null,
                exifInfo = null,
                aiErrorMessage = null,
                showExifDialog = false
            )
        }
    }

    fun dismissAiError() {
        _uiState.update { it.copy(aiErrorMessage = null) }
    }

    fun updateParams(transform: (PostProcessParams) -> PostProcessParams) {
        val next = transform(_uiState.value.editParams)
        _uiState.update { it.copy(editParams = next, aiErrorMessage = null) }
        schedulePreviewReprocess(next)
    }

    fun resetParams() {
        val reset = PostProcessParams(
            profile = ColorProfile.HNCS_NATURAL,
            clarity = 0f,
            sharpen = 0f,
            denoise = 0f
        )
        _uiState.update { it.copy(editParams = reset, statusMessage = null, aiErrorMessage = null) }
        schedulePreviewReprocess(reset)
    }

    fun applyOfflineAiGrade() {
        val src = _uiState.value.originalPreview ?: return
        val currentProfile = _uiState.value.editParams.profile
        val currentSharpen = _uiState.value.editParams.sharpen
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update {
                it.copy(
                    isProcessingEdit = true,
                    aiErrorMessage = null,
                    statusMessage = "Offline Neural Engine calibrating Zone tone..."
                )
            }
            val outcome = aiCoordinator.offlineOnlyMaster(
                bitmap = src,
                baseProfile = currentProfile,
                baseSharpen = currentSharpen
            )
            val graded = ImageProcessor.applyProStudioEdits(src, outcome.params)
            val hist = ImageProcessor.computeHistogram(graded)
            _uiState.update {
                it.copy(
                    editParams = outcome.params,
                    editedPreview = graded,
                    histogram = hist,
                    isProcessingEdit = false,
                    aiErrorMessage = null,
                    statusMessage = "${outcome.summary} · ${outcome.modelUsed}"
                )
            }
        }
    }

    fun applyCloudAiGrade() {
        val src = _uiState.value.originalPreview ?: return
        val currentProfile = _uiState.value.editParams.profile
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update {
                it.copy(
                    isProcessingEdit = true,
                    aiErrorMessage = null,
                    statusMessage = "Gemini Vision analyzing light & natural tone..."
                )
            }
            when (
                val outcome = aiCoordinator.cloudOnlyMaster(
                    bitmap = src,
                    baseProfile = currentProfile,
                    baseSharpen = _uiState.value.editParams.sharpen
                )
            ) {
                is AiGradeOutcome.Success -> {
                    val graded = ImageProcessor.applyProStudioEdits(src, outcome.params)
                    val hist = ImageProcessor.computeHistogram(graded)
                    _uiState.update {
                        it.copy(
                            editParams = outcome.params,
                            editedPreview = graded,
                            histogram = hist,
                            isProcessingEdit = false,
                            aiErrorMessage = null,
                            statusMessage = "${outcome.summary} · ${outcome.modelUsed}"
                        )
                    }
                }
                is AiGradeOutcome.Error -> {
                    _uiState.update {
                        it.copy(
                            isProcessingEdit = false,
                            statusMessage = null,
                            aiErrorMessage = outcome.message
                        )
                    }
                }
            }
        }
    }

    private fun schedulePreviewReprocess(params: PostProcessParams) {
        editJob?.cancel()
        editJob = viewModelScope.launch(Dispatchers.Default) {
            delay(50L)
            val src = _uiState.value.originalPreview ?: return@launch
            _uiState.update { it.copy(isProcessingEdit = true) }
            val processed = if (params.isIdentity) src else ImageProcessor.applyProStudioEdits(src, params)
            val hist = ImageProcessor.computeHistogram(processed)
            _uiState.update {
                it.copy(
                    editedPreview = processed,
                    histogram = hist,
                    isProcessingEdit = false
                )
            }
        }
    }

    fun exportFullResolution() {
        val item = _uiState.value.selectedItem ?: return
        val params = _uiState.value.editParams
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isSavingExport = true, statusMessage = "Rendering 100% Quality JPEG...") }
            val fullRes = mediaRepo.loadBitmapForEditing(item.uri, maxEdgePx = 4096)
            if (fullRes == null) {
                _uiState.update { it.copy(isSavingExport = false, statusMessage = "Unable to decode full resolution") }
                return@launch
            }
            val graded = ImageProcessor.applyProStudioEdits(fullRes, params)
            if (graded !== fullRes) fullRes.recycle()
            val outName = "${item.displayName.substringBeforeLast('.')}_EDIT"
            val saved = mediaRepo.saveBitmap100Percent(graded, outName, null)
            graded.recycle()
            val refreshed = mediaRepo.loadAppMedia()
            _uiState.update {
                it.copy(
                    isSavingExport = false,
                    mediaItems = refreshed,
                    statusMessage = if (saved != null) "Exported ${saved.displayName}" else "Export failed"
                )
            }
        }
    }

    fun deleteSelectedItem() {
        val item = _uiState.value.selectedItem ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = mediaRepo.deleteMedia(item.uri)
            val refreshed = mediaRepo.loadAppMedia()
            _uiState.update {
                it.copy(
                    mediaItems = refreshed,
                    selectedItem = if (ok) null else it.selectedItem,
                    originalPreview = if (ok) null else it.originalPreview,
                    editedPreview = if (ok) null else it.editedPreview,
                    statusMessage = if (ok) "Deleted ${item.displayName}" else "Could not delete external photo"
                )
            }
        }
    }

    fun setShowExifDialog(show: Boolean) {
        _uiState.update { it.copy(showExifDialog = show) }
    }
}
