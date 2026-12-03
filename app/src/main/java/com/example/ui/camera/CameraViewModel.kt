package com.example.ui.camera

import android.app.Application
import android.view.Surface
import android.view.TextureView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.camera.engine.Camera2Controller
import com.example.camera.engine.CameraPreferencesRepository
import com.example.camera.engine.OrientationSensorManager
import com.example.camera.model.AiProcessingMode
import com.example.camera.model.AspectRatioOption
import com.example.camera.model.CameraUiState
import com.example.camera.model.CaptureFormat
import com.example.camera.model.ColorProfile
import com.example.camera.model.ExposureCalculator
import com.example.camera.model.FlashOption
import com.example.camera.model.FocusReticleState
import com.example.camera.model.GridOverlay
import com.example.camera.model.NoiseReductionQuality
import com.example.camera.model.PeakingColor
import com.example.camera.model.PeakingSensitivity
import com.example.camera.model.ProDialCategory
import com.example.camera.model.ShootingMode
import com.example.camera.model.WhiteBalancePreset
import com.example.camera.processing.MediaStoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val mediaRepo = MediaStoreRepository(application)
    private val prefsRepo = CameraPreferencesRepository(application)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var boundTextureView: TextureView? = null
    private var boundDisplayRotation: Int = Surface.ROTATION_0
    private var reticleHideJob: Job? = null
    private var statusClearJob: Job? = null
    private var countdownJob: Job? = null

    private val cameraController: Camera2Controller = Camera2Controller(
        context = application,
        mediaStoreRepository = mediaRepo,
        onTelemetryUpdate = { telemetry ->
            _uiState.update { state ->
                state.copy(
                    telemetry = telemetry,
                    focusReticle = if (state.focusReticle.isVisible) {
                        state.focusReticle.copy(
                            isLocked = telemetry.isFocusLocked,
                            isAeLocked = telemetry.isExposureLocked
                        )
                    } else state.focusReticle
                )
            }
        },
        onAnalysisUpdate = { out ->
            val online = com.example.camera.processing.HybridAiColorCoordinator.isDeviceOnline(getApplication())
            _uiState.update { state ->
                state.copy(
                    histogram = out.histogram,
                    sceneGuidance = out.sceneGuidance,
                    isOnlineAvailable = online,
                    peakingBitmap = if (state.showFocusPeaking) out.peakingBitmap else null,
                    zebraBitmap = if (state.showZebras) out.zebraBitmap else null
                )
            }
        },
        onCapabilitiesLoaded = { lenses, caps ->
            _uiState.update { state ->
                val clampedIso = state.manualIso.coerceIn(caps.isoRange.lower, caps.isoRange.upper)
                val clampedExp = state.manualExposureNs.coerceIn(
                    caps.exposureTimeRangeNs.lower,
                    caps.exposureTimeRangeNs.upper
                )
                val defaultAperture = caps.availableApertures.firstOrNull() ?: state.selectedAperture
                val fallbackFormat = if (
                    !caps.supportsRawDng &&
                    (state.captureFormat == CaptureFormat.RAW_DNG || state.captureFormat == CaptureFormat.RAW_PLUS_JPEG)
                ) {
                    CaptureFormat.JPEG_100
                } else state.captureFormat

                state.copy(
                    lenses = lenses,
                    activeLensId = caps.cameraId,
                    capabilities = caps,
                    manualIso = clampedIso,
                    manualExposureNs = clampedExp,
                    selectedAperture = defaultAperture,
                    captureFormat = fallbackFormat,
                    zoomRatio = state.zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
                )
            }
        },
        onCameraReadyChanged = { ready, error ->
            _uiState.update { it.copy(isCameraReady = ready, cameraError = error) }
        }
    )

    private val sensorManager = OrientationSensorManager(
        context = application,
        onLevelChanged = { pitch, roll ->
            _uiState.update { it.copy(pitchDegrees = pitch, rollDegrees = roll) }
        },
        onDiscreteOrientationChanged = { deg ->
            _uiState.update { it.copy(deviceOrientationDegrees = deg) }
        }
    )

    init {
        viewModelScope.launch {
            val saved = prefsRepo.preferencesFlow.first()
            _uiState.update { state ->
                state.copy(
                    shootingMode = saved.shootingMode,
                    captureFormat = saved.captureFormat,
                    colorProfile = saved.colorProfile,
                    aiProcessingMode = saved.aiProcessingMode,
                    aiShutterAssistEnabled = saved.aiShutterAssistEnabled,
                    liveColorPreviewEnabled = saved.liveColorPreviewEnabled,
                    isOnlineAvailable = cameraController.isNetworkOnline(),
                    gridOverlay = saved.gridOverlay,
                    peakingColor = saved.peakingColor,
                    peakingSensitivity = saved.peakingSensitivity,
                    showHistogram = saved.showHistogram,
                    showFocusPeaking = saved.showFocusPeaking,
                    showZebras = saved.showZebras,
                    showHorizonLevel = saved.showHorizonLevel,
                    noiseReduction = saved.noiseReduction,
                    sharpenAmount = saved.sharpenAmount,
                    aspectRatio = saved.aspectRatio,
                    isAutoIso = saved.shootingMode != ShootingMode.MANUAL,
                    isAutoShutter = saved.shootingMode != ShootingMode.MANUAL &&
                        saved.shootingMode != ShootingMode.SHUTTER_PRIORITY,
                    activeDial = if (saved.shootingMode == ShootingMode.AUTO) null else state.activeDial
                )
            }
            if (_uiState.value.isCameraReady) {
                pushPreviewSettings()
            }
            refreshLatestMediaThumbnail()
        }
    }

    fun onPermissionChanged(granted: Boolean) {
        _uiState.update { it.copy(hasCameraPermission = granted) }
        if (granted) {
            boundTextureView?.let { tv ->
                if (tv.isAvailable) {
                    openCameraInternal(tv, boundDisplayRotation)
                }
            }
        }
    }

    fun onSurfaceAvailable(textureView: TextureView, displayRotation: Int) {
        boundTextureView = textureView
        boundDisplayRotation = displayRotation
        _uiState.update { it.copy(cameraError = null) }
        if (_uiState.value.hasCameraPermission) {
            openCameraInternal(textureView, displayRotation)
        }
    }

    fun onSurfaceSizeChanged(textureView: TextureView, displayRotation: Int) {
        boundTextureView = textureView
        boundDisplayRotation = displayRotation
        cameraController.configureTextureViewTransform(
            textureView,
            cameraController.currentPreviewSize(),
            displayRotation
        )
    }

    fun onSurfaceDestroyed() {
        cameraController.closeCamera()
        boundTextureView = null
    }

    fun retryCamera() {
        _uiState.update { it.copy(cameraError = null) }
        boundTextureView?.let { tv ->
            if (tv.isAvailable && _uiState.value.hasCameraPermission) {
                openCameraInternal(tv, boundDisplayRotation)
            }
        }
    }

    fun onLifecycleResume() {
        sensorManager.start()
        if (_uiState.value.hasCameraPermission) {
            boundTextureView?.let { tv ->
                if (tv.isAvailable) {
                    openCameraInternal(tv, boundDisplayRotation)
                }
            }
        }
        refreshLatestMediaThumbnail()
    }

    fun onLifecyclePause() {
        sensorManager.stop()
        countdownJob?.cancel()
        cameraController.closeCamera()
        cameraController.stopThreads()
    }

    private fun openCameraInternal(textureView: TextureView, displayRotation: Int) {
        val state = _uiState.value
        cameraController.openCamera(state.activeLensId, textureView, displayRotation, state)
    }

    private fun reopenCameraForStreamChange() {
        val tv = boundTextureView ?: return
        if (tv.isAvailable && _uiState.value.hasCameraPermission) {
            openCameraInternal(tv, boundDisplayRotation)
        }
    }

    fun refreshLatestMediaThumbnail() {
        viewModelScope.launch(Dispatchers.IO) {
            val latest = mediaRepo.loadAppMedia().firstOrNull()
            _uiState.update { it.copy(lastCapturedItem = latest) }
        }
    }

    fun selectProDial(dial: ProDialCategory?) {
        _uiState.update { current ->
            val next = if (current.activeDial == dial) null else dial
            current.copy(activeDial = next)
        }
    }

    fun setShootingMode(mode: ShootingMode) {
        _uiState.update { state ->
            val autoIso = mode != ShootingMode.MANUAL
            val autoShutter = mode != ShootingMode.MANUAL && mode != ShootingMode.SHUTTER_PRIORITY
            val nextDial = when (mode) {
                ShootingMode.MANUAL -> ProDialCategory.SHUTTER
                ShootingMode.SHUTTER_PRIORITY -> ProDialCategory.SHUTTER
                ShootingMode.APERTURE_PRIORITY -> ProDialCategory.APERTURE
                ShootingMode.PROGRAM -> ProDialCategory.EV
                ShootingMode.AUTO -> null
            }
            state.copy(
                shootingMode = mode,
                isAutoIso = autoIso,
                isAutoShutter = autoShutter,
                activeDial = nextDial
            )
        }
        pushPreviewSettings()
        persistPrefs { it.copy(shootingMode = mode) }
    }

    fun setCaptureFormat(format: CaptureFormat) {
        val prev = _uiState.value.captureFormat
        if (format == CaptureFormat.RAW_DNG || format == CaptureFormat.RAW_PLUS_JPEG) {
            if (!_uiState.value.capabilities.supportsRawDng) {
                showStatus("RAW DNG unavailable on this lens sensor")
                return
            }
        }
        _uiState.update { it.copy(captureFormat = format, showFormatSheet = false) }
        persistPrefs { it.copy(captureFormat = format) }
        val needsRawBefore = prev == CaptureFormat.RAW_DNG || prev == CaptureFormat.RAW_PLUS_JPEG
        val needsRawNow = format == CaptureFormat.RAW_DNG || format == CaptureFormat.RAW_PLUS_JPEG
        if (needsRawBefore != needsRawNow) {
            reopenCameraForStreamChange()
        }
    }

    fun setManualIso(iso: Int) {
        _uiState.update { state ->
            val clamped = iso.coerceIn(state.capabilities.isoRange.lower, state.capabilities.isoRange.upper)
            state.copy(
                isAutoIso = false,
                shootingMode = ShootingMode.MANUAL,
                manualIso = clamped
            )
        }
        pushPreviewSettings()
    }

    fun toggleAutoIso() {
        _uiState.update { it.copy(isAutoIso = !it.isAutoIso) }
        pushPreviewSettings()
    }

    fun setManualShutter(nanos: Long) {
        _uiState.update { state ->
            val clamped = nanos.coerceIn(
                state.capabilities.exposureTimeRangeNs.lower,
                state.capabilities.exposureTimeRangeNs.upper
            )
            val mode = if (state.shootingMode == ShootingMode.SHUTTER_PRIORITY) {
                ShootingMode.SHUTTER_PRIORITY
            } else ShootingMode.MANUAL
            state.copy(
                isAutoShutter = false,
                shootingMode = mode,
                manualExposureNs = clamped
            )
        }
        pushPreviewSettings()
    }

    fun toggleAutoShutter() {
        _uiState.update { it.copy(isAutoShutter = !it.isAutoShutter) }
        pushPreviewSettings()
    }

    fun setAperture(fStop: Float) {
        _uiState.update { it.copy(selectedAperture = fStop) }
        pushPreviewSettings()
    }

    fun setEvCompensation(steps: Int) {
        _uiState.update { state ->
            val clamped = steps.coerceIn(state.capabilities.evRange.lower, state.capabilities.evRange.upper)
            state.copy(evCompensationSteps = clamped)
        }
        pushPreviewSettings()
    }

    fun setManualFocus(normalized: Float) {
        _uiState.update { it.copy(isAutoFocus = false, manualFocusNormalized = normalized.coerceIn(0f, 1f)) }
        pushPreviewSettings()
    }

    fun toggleAutoFocus() {
        _uiState.update { it.copy(isAutoFocus = !it.isAutoFocus) }
        pushPreviewSettings()
    }

    fun setWhiteBalancePreset(preset: WhiteBalancePreset) {
        _uiState.update { it.copy(wbPreset = preset) }
        pushPreviewSettings()
    }

    fun setCustomKelvin(kelvin: Int) {
        _uiState.update {
            it.copy(wbPreset = WhiteBalancePreset.CUSTOM_KELVIN, customKelvin = kelvin.coerceIn(2200, 9500))
        }
        pushPreviewSettings()
    }

    fun setWbTint(tint: Float) {
        _uiState.update {
            it.copy(wbPreset = WhiteBalancePreset.CUSTOM_KELVIN, wbTint = tint.coerceIn(-0.5f, 0.5f))
        }
        pushPreviewSettings()
    }

    fun setColorProfile(profile: ColorProfile) {
        _uiState.update { it.copy(colorProfile = profile) }
        persistPrefs { it.copy(colorProfile = profile) }
    }

    fun cycleAiProcessingMode() {
        val values = AiProcessingMode.entries
        val next = values[(_uiState.value.aiProcessingMode.ordinal + 1) % values.size]
        setAiProcessingMode(next)
    }

    fun setAiProcessingMode(mode: AiProcessingMode) {
        val online = cameraController.isNetworkOnline()
        _uiState.update { it.copy(aiProcessingMode = mode, isOnlineAvailable = online) }
        persistPrefs { it.copy(aiProcessingMode = mode) }
        val status = when (mode) {
            AiProcessingMode.HYBRID_AUTO -> if (online) {
                "AI Hybrid: Cloud Gemini + Offline Neural Ready"
            } else {
                "AI Hybrid: Offline Neural Engine Active"
            }
            AiProcessingMode.OFFLINE_PRO -> "AI Offline: On-Device Zone & Color Science"
            AiProcessingMode.PURE_OPTICAL -> "Pure Optical LUT (AI Processing Off)"
        }
        showStatus(status)
    }

    fun toggleAiShutterAssist() {
        val next = !_uiState.value.aiShutterAssistEnabled
        _uiState.update { it.copy(aiShutterAssistEnabled = next) }
        persistPrefs { it.copy(aiShutterAssistEnabled = next) }
        pushPreviewSettings()
        showStatus(if (next) "AI Light & Shutter Assist ON" else "AI Light & Shutter Assist OFF")
    }

    fun toggleLiveColorPreview() {
        val next = !_uiState.value.liveColorPreviewEnabled
        _uiState.update { it.copy(liveColorPreviewEnabled = next) }
        persistPrefs { it.copy(liveColorPreviewEnabled = next) }
    }

    fun toggleAeAfLock() {
        val next = !_uiState.value.isAeAfLocked
        _uiState.update { it.copy(isAeAfLocked = next) }
        pushPreviewSettings()
        showStatus(if (next) "AE / AF Exposure & Focus Locked" else "AE / AF Unlocked")
    }

    fun applyAiSceneRecommendation() {
        val guidance = _uiState.value.sceneGuidance
        val recFormat = guidance.recommendedFormat
        if (recFormat != null && recFormat != _uiState.value.captureFormat) {
            setCaptureFormat(recFormat)
            showStatus("Applied ${recFormat.shortLabel} for ${guidance.sceneLabel}")
        } else {
            val shutterLabel = ExposureCalculator.formatShutterNs(guidance.recommendedShutterNs)
            _uiState.update {
                it.copy(
                    manualExposureNs = guidance.recommendedShutterNs,
                    manualIso = guidance.recommendedIso,
                    evCompensationSteps = guidance.recommendedEvSteps
                )
            }
            pushPreviewSettings()
            showStatus("AI Light: $shutterLabel · ISO ${guidance.recommendedIso}")
        }
    }

    fun setZoomRatio(ratio: Float) {
        _uiState.update { state ->
            val clamped = ratio.coerceIn(state.capabilities.minZoomRatio, state.capabilities.maxZoomRatio)
            state.copy(zoomRatio = clamped)
        }
        pushPreviewSettings()
    }

    fun selectLens(cameraId: String) {
        if (cameraId == _uiState.value.activeLensId) return
        _uiState.update { it.copy(activeLensId = cameraId, zoomRatio = 1.0f, isCameraReady = false) }
        reopenCameraForStreamChange()
    }

    fun flipFrontBack() {
        val lenses = _uiState.value.lenses
        val currentIsFront = lenses.firstOrNull { it.cameraId == _uiState.value.activeLensId }?.isFront == true
        val target = lenses.firstOrNull { it.isFront != currentIsFront } ?: return
        selectLens(target.cameraId)
    }

    fun onTapToFocus(normX: Float, normY: Float) {
        _uiState.update {
            it.copy(
                focusReticle = FocusReticleState(
                    normalizedX = normX,
                    normalizedY = normY,
                    isVisible = true,
                    isLocked = false,
                    isAeLocked = false
                )
            )
        }
        cameraController.triggerTapToFocus(normX, normY, _uiState.value)
        reticleHideJob?.cancel()
        reticleHideJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(focusReticle = it.focusReticle.copy(isVisible = false)) }
        }
    }

    fun triggerShutter() {
        val state = _uiState.value
        if (state.isCapturing || !state.isCameraReady) return
        if (state.countdownRemaining > 0) {
            countdownJob?.cancel()
            _uiState.update { it.copy(countdownRemaining = 0) }
            return
        }

        if (state.timerSeconds > 0) {
            countdownJob = viewModelScope.launch {
                for (t in state.timerSeconds downTo 1) {
                    _uiState.update { it.copy(countdownRemaining = t) }
                    delay(1000L)
                }
                _uiState.update { it.copy(countdownRemaining = 0) }
                executeCapture()
            }
        } else {
            executeCapture()
        }
    }

    private fun executeCapture() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCapturing = true,
                    shutterFlashTrigger = System.currentTimeMillis(),
                    captureStatusMessage = when (it.captureFormat) {
                        CaptureFormat.MFNR_BURST -> "Aligning 4-Frame Burst..."
                        CaptureFormat.HDR_FUSION -> "Fusing -2 / 0 / +2 EV Brackets..."
                        CaptureFormat.RAW_DNG, CaptureFormat.RAW_PLUS_JPEG -> "Writing 14-bit Sensor RAW..."
                        CaptureFormat.JPEG_100 -> if (it.aiNaturalGradeEnabled) "Capturing ARcam Natural Grade..." else "Capturing 100% Full Sensor..."
                    }
                )
            }
            when (val outcome = cameraController.capturePhoto(_uiState.value)) {
                is Camera2Controller.CaptureOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isCapturing = false,
                            lastCapturedItem = outcome.item
                        )
                    }
                    showStatus(outcome.message)
                }
                is Camera2Controller.CaptureOutcome.Error -> {
                    _uiState.update { it.copy(isCapturing = false) }
                    showStatus(outcome.reason)
                }
            }
        }
    }

    fun cycleFlash() {
        val next = when (_uiState.value.flashOption) {
            FlashOption.OFF -> FlashOption.AUTO
            FlashOption.AUTO -> FlashOption.ON
            FlashOption.ON -> FlashOption.TORCH
            FlashOption.TORCH -> FlashOption.OFF
        }
        _uiState.update { it.copy(flashOption = next) }
        pushPreviewSettings()
    }

    fun cycleTimer() {
        val next = when (_uiState.value.timerSeconds) {
            0 -> 2
            2 -> 5
            5 -> 10
            else -> 0
        }
        _uiState.update { it.copy(timerSeconds = next) }
        showStatus(if (next == 0) "Self-Timer Off" else "Self-Timer ${next}s")
    }

    fun cycleGrid() {
        val values = GridOverlay.entries
        val next = values[(_uiState.value.gridOverlay.ordinal + 1) % values.size]
        _uiState.update { it.copy(gridOverlay = next) }
        persistPrefs { it.copy(gridOverlay = next) }
    }

    fun toggleHistogram() {
        val next = !_uiState.value.showHistogram
        _uiState.update { it.copy(showHistogram = next) }
        persistPrefs { it.copy(showHistogram = next) }
    }

    fun toggleFocusPeaking() {
        val next = !_uiState.value.showFocusPeaking
        _uiState.update { it.copy(showFocusPeaking = next, peakingBitmap = if (next) it.peakingBitmap else null) }
        cameraController.updateStateSnapshot(_uiState.value)
        persistPrefs { it.copy(showFocusPeaking = next) }
    }

    fun setPeakingColor(color: PeakingColor) {
        _uiState.update { it.copy(peakingColor = color) }
        cameraController.updateStateSnapshot(_uiState.value)
        persistPrefs { it.copy(peakingColor = color) }
    }

    fun setPeakingSensitivity(sens: PeakingSensitivity) {
        _uiState.update { it.copy(peakingSensitivity = sens) }
        cameraController.updateStateSnapshot(_uiState.value)
        persistPrefs { it.copy(peakingSensitivity = sens) }
    }

    fun toggleZebras() {
        val next = !_uiState.value.showZebras
        _uiState.update { it.copy(showZebras = next, zebraBitmap = if (next) it.zebraBitmap else null) }
        cameraController.updateStateSnapshot(_uiState.value)
        persistPrefs { it.copy(showZebras = next) }
    }

    fun toggleHorizonLevel() {
        val next = !_uiState.value.showHorizonLevel
        _uiState.update { it.copy(showHorizonLevel = next) }
        persistPrefs { it.copy(showHorizonLevel = next) }
    }

    fun setNoiseReduction(nr: NoiseReductionQuality) {
        _uiState.update { it.copy(noiseReduction = nr) }
        pushPreviewSettings()
        persistPrefs { it.copy(noiseReduction = nr) }
    }

    fun setSharpenAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        _uiState.update { it.copy(sharpenAmount = clamped) }
        persistPrefs { it.copy(sharpenAmount = clamped) }
    }

    fun setAspectRatio(ratio: AspectRatioOption) {
        _uiState.update { it.copy(aspectRatio = ratio) }
        persistPrefs { it.copy(aspectRatio = ratio) }
        reopenCameraForStreamChange()
    }

    fun setShowHardwareSheet(show: Boolean) {
        _uiState.update { it.copy(showHardwareSheet = show) }
    }

    fun setShowFormatSheet(show: Boolean) {
        _uiState.update { it.copy(showFormatSheet = show) }
    }

    private fun pushPreviewSettings() {
        cameraController.updateRepeatingPreview(_uiState.value)
    }

    private fun showStatus(msg: String) {
        _uiState.update { it.copy(captureStatusMessage = msg) }
        statusClearJob?.cancel()
        statusClearJob = viewModelScope.launch {
            delay(2400L)
            _uiState.update { it.copy(captureStatusMessage = null) }
        }
    }

    private fun persistPrefs(
        transform: (com.example.camera.engine.StoredCameraPreferences) -> com.example.camera.engine.StoredCameraPreferences
    ) {
        viewModelScope.launch {
            prefsRepo.savePreferences(transform)
        }
    }

    override fun onCleared() {
        super.onCleared()
        sensorManager.stop()
        cameraController.closeCamera()
        cameraController.stopThreads()
    }
}
