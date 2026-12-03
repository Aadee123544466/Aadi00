package com.example.camera.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.ExifInterface
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.example.camera.model.AspectRatioOption
import com.example.camera.model.CameraLensInfo
import com.example.camera.model.CameraUiState
import com.example.camera.model.CaptureFormat
import com.example.camera.model.ColorProfile
import com.example.camera.model.ExposureCalculator
import com.example.camera.model.FlashOption
import com.example.camera.model.HardwareCapabilitiesInfo
import com.example.camera.model.ShootingMode
import com.example.camera.model.ViewfinderTelemetry
import com.example.camera.model.WhiteBalancePreset
import com.example.camera.model.hardwareLevelName
import com.example.camera.processing.AnalysisOutput
import com.example.camera.processing.CaptureExifSpecs
import com.example.camera.processing.HybridAiColorCoordinator
import com.example.camera.processing.ImageProcessor
import com.example.camera.processing.MediaStoreRepository
import com.example.camera.processing.ViewfinderAnalyzer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class Camera2Controller(
    private val context: Context,
    private val mediaStoreRepository: MediaStoreRepository,
    private val onTelemetryUpdate: (ViewfinderTelemetry) -> Unit,
    private val onAnalysisUpdate: (AnalysisOutput) -> Unit,
    private val onCapabilitiesLoaded: (List<CameraLensInfo>, HardwareCapabilitiesInfo) -> Unit,
    private val onCameraReadyChanged: (Boolean, String?) -> Unit
) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val analyzer = ViewfinderAnalyzer()
    private val aiColorCoordinator = HybridAiColorCoordinator(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun isNetworkOnline(): Boolean = aiColorCoordinator.isOnline()

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null
    private val sessionExecutor = Executors.newSingleThreadExecutor()

    private val cameraOpenCloseLock = Semaphore(1)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var activeCharacteristics: CameraCharacteristics? = null
    private var activeCapabilities: HardwareCapabilitiesInfo = HardwareCapabilitiesInfo()

    private var previewSize: Size = Size(1920, 1440)
    private var textureView: TextureView? = null
    private var previewSurface: Surface? = null
    private var yuvReader: ImageReader? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null

    @Volatile
    private var latestState: CameraUiState = CameraUiState()

    @Volatile
    private var isFrontCamera: Boolean = false

    @Volatile
    private var currentDisplayRotation: Int = Surface.ROTATION_0

    // Pending capture coordinators
    private val jpegQueue = ConcurrentHashMap<Long, CompletableDeferred<ByteArray>>()
    private var pendingJpegCapture: CompletableDeferred<ByteArray>? = null
    private var pendingBurstJpegs: MutableList<ByteArray>? = null
    private var expectedBurstCount: Int = 0
    private var pendingBurstDeferred: CompletableDeferred<List<ByteArray>>? = null

    private var pendingRawImageDeferred: CompletableDeferred<Image>? = null
    private var pendingCaptureResultDeferred: CompletableDeferred<TotalCaptureResult>? = null

    private var afLockDeferred: CompletableDeferred<Boolean>? = null

    fun startThreads() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("ARcamCamera").apply { start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
        if (imageThread == null) {
            imageThread = HandlerThread("ARcamImages").apply { start() }
            imageHandler = Handler(imageThread!!.looper)
        }
    }

    fun stopThreads() {
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        imageThread?.quitSafely()
        imageThread = null
        imageHandler = null
    }

    fun updateStateSnapshot(state: CameraUiState) {
        latestState = state
    }

    fun currentPreviewSize(): Size = previewSize

    fun discoverLenses(): List<CameraLensInfo> {
        val discovered = mutableListOf<CameraLensInfo>()
        try {
            val ids = cameraManager.cameraIdList
            for (id in ids) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
                val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT
                val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val focalMm = focals?.firstOrNull() ?: 4.5f
                val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val eq35 = ExposureCalculator.computeEquivalent35mm(
                    focalMm = focalMm,
                    sensorWidthMm = sensorSize?.width ?: 6.4f,
                    sensorHeightMm = sensorSize?.height ?: 4.8f
                )
                val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 1.8f

                val badge = if (isFront) {
                    "SELFIE"
                } else {
                    when {
                        eq35 <= 18 -> "0.6x"
                        eq35 in 19..34 -> "1x"
                        eq35 in 35..60 -> "2x"
                        else -> "${(eq35 / 24f).roundToInt()}x"
                    }
                }
                val label = if (isFront) "Front ${eq35}mm" else "${eq35}mm f/${String.format(Locale.US, "%.1f", aperture)}"
                discovered.add(
                    CameraLensInfo(
                        cameraId = id,
                        isFront = isFront,
                        focalLengthMm = focalMm,
                        equivalent35mm = eq35,
                        aperture = aperture,
                        label = label,
                        zoomBadge = badge
                    )
                )
            }
        } catch (_: Exception) {
        }

        // Keep unique back focal lengths + first front camera for clean lens bar
        val backLenses = discovered.filter { !it.isFront }.distinctBy { it.zoomBadge }
        val frontLenses = discovered.filter { it.isFront }.take(1)
        return (backLenses + frontLenses).ifEmpty {
            listOf(
                CameraLensInfo(
                    cameraId = "0",
                    isFront = false,
                    focalLengthMm = 4.7f,
                    equivalent35mm = 24,
                    aperture = 1.8f,
                    label = "24mm f/1.8",
                    zoomBadge = "1x"
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        cameraId: String,
        targetTextureView: TextureView,
        displayRotation: Int,
        state: CameraUiState
    ) {
        startThreads()
        latestState = state
        textureView = targetTextureView
        currentDisplayRotation = displayRotation

        val availableIds = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
        if (availableIds.isEmpty()) {
            onCameraReadyChanged(false, "No camera hardware detected on this device or emulator.")
            return
        }

        val lenses = discoverLenses()
        val chosenId = when {
            availableIds.contains(cameraId) -> cameraId
            lenses.any { availableIds.contains(it.cameraId) } -> lenses.first { availableIds.contains(it.cameraId) }.cameraId
            else -> availableIds.first()
        }

        try {
            if (!cameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) {
                onCameraReadyChanged(false, "Camera hardware busy. Retrying...")
                return
            }

            closeSessionAndDeviceLocked()

            val chars = cameraManager.getCameraCharacteristics(chosenId)
            activeCharacteristics = chars
            isFrontCamera = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT

            val caps = buildCapabilitiesInfo(chosenId, chars)
            activeCapabilities = caps
            onCapabilitiesLoaded(lenses, caps)

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            if (map == null) {
                if (cameraOpenCloseLock.availablePermits() == 0) cameraOpenCloseLock.release()
                onCameraReadyChanged(false, "Camera stream map unavailable.")
                return
            }

            previewSize = chooseOptimalPreviewSize(
                map = map,
                targetRatio = state.aspectRatio.ratio,
                viewWidth = targetTextureView.width.coerceAtLeast(1080),
                viewHeight = targetTextureView.height.coerceAtLeast(1440)
            )

            configureTextureViewTransform(targetTextureView, previewSize, displayRotation)

            cameraManager.openCamera(
                chosenId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        cameraDevice = device
                        if (cameraOpenCloseLock.availablePermits() == 0) {
                            cameraOpenCloseLock.release()
                        }
                        createCaptureSession(device, chars, map)
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        if (cameraOpenCloseLock.availablePermits() == 0) {
                            cameraOpenCloseLock.release()
                        }
                        runCatching { device.close() }
                        if (cameraDevice === device) cameraDevice = null
                        onCameraReadyChanged(false, "Camera disconnected")
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        if (cameraOpenCloseLock.availablePermits() == 0) {
                            cameraOpenCloseLock.release()
                        }
                        runCatching { device.close() }
                        if (cameraDevice === device) cameraDevice = null
                        onCameraReadyChanged(false, "Camera hardware error ($error)")
                    }
                },
                cameraHandler
            )
        } catch (e: SecurityException) {
            if (cameraOpenCloseLock.availablePermits() == 0) cameraOpenCloseLock.release()
            onCameraReadyChanged(false, "Camera permission denied")
        } catch (e: CameraAccessException) {
            if (cameraOpenCloseLock.availablePermits() == 0) cameraOpenCloseLock.release()
            onCameraReadyChanged(false, "Unable to access camera hardware: ${e.message}")
        } catch (e: Exception) {
            if (cameraOpenCloseLock.availablePermits() == 0) {
                cameraOpenCloseLock.release()
            }
            onCameraReadyChanged(false, e.localizedMessage ?: "Camera init error")
        }
    }

    fun closeCamera() {
        var acquired = false
        try {
            acquired = cameraOpenCloseLock.tryAcquire(1500, TimeUnit.MILLISECONDS)
            closeSessionAndDeviceLocked()
        } catch (_: InterruptedException) {
        } finally {
            if (acquired && cameraOpenCloseLock.availablePermits() == 0) {
                cameraOpenCloseLock.release()
            }
        }
        onCameraReadyChanged(false, null)
    }

    private fun closeSessionAndDeviceLocked() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null

        previewSurface?.release()
        previewSurface = null

        yuvReader?.close()
        yuvReader = null

        jpegReader?.close()
        jpegReader = null

        rawReader?.close()
        rawReader = null
    }

    private fun createCaptureSession(
        device: CameraDevice,
        chars: CameraCharacteristics,
        map: StreamConfigurationMap
    ) {
        try {
            val tv = textureView ?: run {
                onCameraReadyChanged(false, "Viewfinder surface not attached yet")
                return
            }
            val surfaceTexture = tv.surfaceTexture ?: run {
                onCameraReadyChanged(false, "Viewfinder surface initializing...")
                return
            }
            surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            val pSurface = Surface(surfaceTexture)
            if (!pSurface.isValid) {
                pSurface.release()
                onCameraReadyChanged(false, "Viewfinder surface not ready")
                return
            }
            previewSurface = pSurface

            // 1. Live YUV analysis surface (640x480 or matching ratio)
            val yuvSize = chooseOptimalYuvSize(map, previewSize.width.toFloat() / previewSize.height.toFloat())
            yuvReader = runCatching {
                ImageReader.newInstance(yuvSize.width, yuvSize.height, ImageFormat.YUV_420_888, 3).apply {
                    setOnImageAvailableListener({ reader ->
                        val img = runCatching { reader.acquireLatestImage() }.getOrNull()
                            ?: return@setOnImageAvailableListener
                        try {
                            val s = latestState
                            val sensorRot = getSensorToDisplayRotation(chars, currentDisplayRotation)
                            val out = analyzer.analyze(
                                image = img,
                                sensorToDisplayRotation = sensorRot,
                                isFrontCamera = isFrontCamera,
                                capabilities = activeCapabilities,
                                computePeaking = s.showFocusPeaking,
                                peakingColor = s.peakingColor,
                                peakingSensitivity = s.peakingSensitivity,
                                computeZebra = s.showZebras
                            )
                            if (out != null) {
                                onAnalysisUpdate(out)
                            }
                        } finally {
                            img.close()
                        }
                    }, imageHandler)
                }
            }.getOrNull()

            // 2. Max-resolution JPEG ImageReader (fall back to fewer buffers if emulator HAL constrains memory)
            val jpegSize = activeCapabilities.maxJpegSize
            jpegReader = (runCatching {
                ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 6)
            }.getOrNull() ?: runCatching {
                ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2)
            }.getOrNull())?.apply {
                setOnImageAvailableListener({ reader ->
                    val img = runCatching { reader.acquireNextImage() }.getOrNull()
                        ?: return@setOnImageAvailableListener
                    try {
                        val buffer = img.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)

                        val burstList = pendingBurstJpegs
                        if (burstList != null) {
                            synchronized(burstList) {
                                burstList.add(bytes)
                                if (burstList.size >= expectedBurstCount) {
                                    val done = burstList.toList()
                                    pendingBurstJpegs = null
                                    pendingBurstDeferred?.complete(done)
                                }
                            }
                        } else {
                            pendingJpegCapture?.complete(bytes)
                            pendingJpegCapture = null
                        }
                    } finally {
                        img.close()
                    }
                }, imageHandler)
            }

            // 3. Optional RAW_SENSOR ImageReader when device supports RAW and format requires RAW
            val rawSize = activeCapabilities.maxRawSize
            val useRawStream = activeCapabilities.supportsRawDng && rawSize != null &&
                (latestState.captureFormat == CaptureFormat.RAW_DNG ||
                    latestState.captureFormat == CaptureFormat.RAW_PLUS_JPEG)

            if (useRawStream && rawSize != null) {
                rawReader = runCatching {
                    ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2).apply {
                        setOnImageAvailableListener({ reader ->
                            val img = runCatching { reader.acquireNextImage() }.getOrNull()
                                ?: return@setOnImageAvailableListener
                            val deferred = pendingRawImageDeferred
                            if (deferred != null && !deferred.isCompleted) {
                                deferred.complete(img)
                            } else {
                                img.close()
                            }
                        }, imageHandler)
                    }
                }.getOrNull()
            }

            val surfaces = buildList {
                add(pSurface)
                yuvReader?.surface?.takeIf { it.isValid }?.let { add(it) }
                jpegReader?.surface?.takeIf { it.isValid }?.let { add(it) }
                rawReader?.surface?.takeIf { it.isValid }?.let { add(it) }
            }

            val previewOnlyFallback: () -> Unit = {
                yuvReader?.close()
                yuvReader = null
                rawReader?.close()
                rawReader = null
                jpegReader?.close()
                jpegReader = null
                if (pSurface.isValid && cameraDevice === device) {
                    safeCreateSession(
                        device = device,
                        surfaces = listOf(pSurface),
                        callback = object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(previewOnly: CameraCaptureSession) {
                                if (cameraDevice !== device) return
                                captureSession = previewOnly
                                textureView?.let { tv ->
                                    configureTextureViewTransform(tv, previewSize, currentDisplayRotation)
                                }
                                updateRepeatingPreview(latestState)
                                onCameraReadyChanged(true, null)
                            }

                            override fun onConfigureFailed(previewOnly: CameraCaptureSession) {
                                onCameraReadyChanged(false, "Failed to configure camera session")
                            }
                        },
                        onSyncError = { err ->
                            onCameraReadyChanged(false, err)
                        }
                    )
                }
            }

            val jpegFallback: () -> Unit = {
                yuvReader?.close()
                yuvReader = null
                rawReader?.close()
                rawReader = null
                val fallbackSurfaces = buildList {
                    if (pSurface.isValid) add(pSurface)
                    jpegReader?.surface?.takeIf { it.isValid }?.let { add(it) }
                }
                if (fallbackSurfaces.size > 1 && cameraDevice === device) {
                    safeCreateSession(
                        device = device,
                        surfaces = fallbackSurfaces,
                        callback = object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                if (cameraDevice !== device) return
                                captureSession = s
                                textureView?.let { tv ->
                                    configureTextureViewTransform(tv, previewSize, currentDisplayRotation)
                                }
                                updateRepeatingPreview(latestState)
                                onCameraReadyChanged(true, null)
                            }

                            override fun onConfigureFailed(s: CameraCaptureSession) {
                                previewOnlyFallback()
                            }
                        },
                        onSyncError = { previewOnlyFallback() }
                    )
                } else {
                    previewOnlyFallback()
                }
            }

            val stateCallback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice !== device) return
                    captureSession = session
                    textureView?.let { tv ->
                        configureTextureViewTransform(tv, previewSize, currentDisplayRotation)
                    }
                    updateRepeatingPreview(latestState)
                    onCameraReadyChanged(true, null)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    if (yuvReader != null || rawReader != null) {
                        jpegFallback()
                    } else if (jpegReader != null) {
                        previewOnlyFallback()
                    } else {
                        onCameraReadyChanged(false, "Failed to configure camera session")
                    }
                }
            }

            safeCreateSession(
                device = device,
                surfaces = surfaces,
                callback = stateCallback,
                onSyncError = {
                    if (yuvReader != null || rawReader != null) jpegFallback()
                    else previewOnlyFallback()
                }
            )
        } catch (e: Exception) {
            onCameraReadyChanged(false, "Preview setup error: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun safeCreateSession(
        device: CameraDevice,
        surfaces: List<Surface>,
        callback: CameraCaptureSession.StateCallback,
        onSyncError: (String) -> Unit
    ) {
        val validSurfaces = surfaces.filter { it.isValid }
        if (validSurfaces.isEmpty()) {
            onSyncError("Viewfinder surface unavailable")
            return
        }
        try {
            createSessionCompat(device, validSurfaces, callback)
        } catch (e: Exception) {
            onSyncError(e.localizedMessage ?: "Failed to create camera session")
        }
    }

    @Suppress("DEPRECATION")
    private fun createSessionCompat(
        device: CameraDevice,
        surfaces: List<Surface>,
        callback: CameraCaptureSession.StateCallback
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val configs = surfaces.map { OutputConfiguration(it) }
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                configs,
                sessionExecutor,
                callback
            )
            device.createCaptureSession(sessionConfig)
        } else {
            device.createCaptureSession(surfaces, callback, cameraHandler)
        }
    }

    fun updateRepeatingPreview(state: CameraUiState) {
        latestState = state
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val pSurface = previewSurface?.takeIf { it.isValid } ?: return
        val handler = cameraHandler ?: return
        if (cameraThread?.isAlive != true) return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(pSurface)
            yuvReader?.surface?.takeIf { it.isValid }?.let { builder.addTarget(it) }
            applyProRequestSettings(builder, state, isStillCapture = false)
            session.setRepeatingRequest(builder.build(), repeatingCaptureCallback, handler)
        } catch (e: Exception) {
            onCameraReadyChanged(false, "Preview stream error: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private val repeatingCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: latestState.manualIso
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: latestState.manualExposureNs
            val aperture = result.get(CaptureResult.LENS_APERTURE)
                ?: activeCapabilities.availableApertures.firstOrNull() ?: 1.8f
            val focal = result.get(CaptureResult.LENS_FOCAL_LENGTH) ?: activeCapabilities.focalLengthMm
            val focusDist = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val afState = result.get(CaptureResult.CONTROL_AF_STATE) ?: CaptureResult.CONTROL_AF_STATE_INACTIVE
            val aeState = result.get(CaptureResult.CONTROL_AE_STATE) ?: CaptureResult.CONTROL_AE_STATE_INACTIVE

            val afLocked = afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
            val aeLocked = aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                aeState == CaptureResult.CONTROL_AE_STATE_LOCKED

            if (afLockDeferred != null && (
                    afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                        afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
                        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
                    )
            ) {
                afLockDeferred?.complete(afState != CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED)
                afLockDeferred = null
            }

            val evOffset = if (latestState.shootingMode == ShootingMode.MANUAL) {
                ExposureCalculator.computeEvDifference(
                    manualIso = latestState.manualIso,
                    manualShutterNs = latestState.manualExposureNs,
                    meteredIso = iso,
                    meteredShutterNs = exp
                )
            } else {
                latestState.evCompensationSteps * activeCapabilities.evStep
            }

            onTelemetryUpdate(
                ViewfinderTelemetry(
                    liveIso = iso,
                    liveExposureNs = exp,
                    liveAperture = aperture,
                    liveFocalLengthMm = focal,
                    liveFocusDistanceDiopters = focusDist,
                    afState = afState,
                    aeState = aeState,
                    meteredEvOffset = evOffset,
                    isFocusLocked = afLocked,
                    isExposureLocked = aeLocked
                )
            )
        }
    }

    fun triggerTapToFocus(normX: Float, normY: Float, state: CameraUiState) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val chars = activeCharacteristics ?: return
        val pSurface = previewSurface ?: return

        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val sensorRot = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val meteringRect = calculateMeteringRect(
            normX = normX,
            normY = normY,
            activeArray = activeArray,
            sensorOrientation = sensorRot,
            isFront = isFrontCamera,
            zoomRatio = state.zoomRatio
        )

        try {
            val triggerBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            triggerBuilder.addTarget(pSurface)
            yuvReader?.surface?.let { triggerBuilder.addTarget(it) }
            applyProRequestSettings(triggerBuilder, state, isStillCapture = false)

            val maxAfRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
            val maxAeRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
            if (maxAfRegions > 0) {
                triggerBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
            }
            if (maxAeRegions > 0) {
                triggerBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
            }
            if (state.isAutoFocus) {
                triggerBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                triggerBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            }
            session.capture(triggerBuilder.build(), repeatingCaptureCallback, cameraHandler)
            updateRepeatingPreview(state)
        } catch (_: Exception) {
        }
    }

    suspend fun capturePhoto(state: CameraUiState): CaptureOutcome = withContext(Dispatchers.IO) {
        val device = cameraDevice ?: return@withContext CaptureOutcome.Error("Camera not ready")
        val session = captureSession ?: return@withContext CaptureOutcome.Error("Session not ready")
        val chars = activeCharacteristics ?: return@withContext CaptureOutcome.Error("Hardware info unavailable")
        val jpegSurface = jpegReader?.surface ?: return@withContext CaptureOutcome.Error("Capture surface unavailable")

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseName = "ARCAM_$timestamp"
        val jpegOrientation = getJpegOrientation(chars, state.deviceOrientationDegrees, isFrontCamera)
        val exifOrientation = MediaStoreRepository.degreesToExifOrientation(
            state.deviceOrientationDegrees,
            isFrontCamera
        )

        val specs = CaptureExifSpecs(
            iso = if (state.isAutoIso || state.shootingMode != ShootingMode.MANUAL) {
                state.telemetry.liveIso
            } else state.manualIso,
            exposureTimeNs = if (state.isAutoShutter || (state.shootingMode != ShootingMode.MANUAL && state.shootingMode != ShootingMode.SHUTTER_PRIORITY)) {
                state.telemetry.liveExposureNs
            } else state.manualExposureNs,
            aperture = state.selectedAperture,
            focalLengthMm = activeCapabilities.focalLengthMm,
            orientationDegrees = jpegOrientation,
            whiteBalanceAuto = state.wbPreset == WhiteBalancePreset.AUTO,
            evBias = state.evCompensationSteps * activeCapabilities.evStep,
            processingTag = "ARcam (${state.captureFormat.shortLabel})"
        )

        // Optional quick AF lock check before firing shutter (skip if AE/AF lock is active)
        if (state.isAutoFocus && !state.isAeAfLocked && state.captureFormat != CaptureFormat.MFNR_BURST) {
            runCatching {
                val pSurface = previewSurface
                if (pSurface != null) {
                    val afLock = CompletableDeferred<Boolean>()
                    afLockDeferred = afLock
                    val afBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(pSurface)
                        applyProRequestSettings(this, state, isStillCapture = false)
                        set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                    }
                    session.capture(afBuilder.build(), repeatingCaptureCallback, cameraHandler)
                    withTimeoutOrNull(450L) { afLock.await() }
                    afLockDeferred = null
                }
            }
        }

        return@withContext when (state.captureFormat) {
            CaptureFormat.JPEG_100 -> {
                val jpegDef = CompletableDeferred<ByteArray>()
                pendingJpegCapture = jpegDef

                val stillReq = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(jpegSurface)
                    applyProRequestSettings(this, state, isStillCapture = true)
                    set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                }
                session.capture(stillReq.build(), null, cameraHandler)

                val bytes = withTimeoutOrNull(8000L) { jpegDef.await() }
                    ?: return@withContext CaptureOutcome.Error("Capture timed out")

                var aiStatusNote: String? = null
                val saved = if (!state.aiNaturalGradeEnabled && state.colorProfile == ColorProfile.HNCS_NATURAL && state.sharpenAmount <= 0.1f) {
                    mediaStoreRepository.saveJpegBytes(bytes, baseName, specs)
                } else {
                    val decoded = ImageProcessor.decodeOrientedBitmap(bytes, 0, maxEdgePx = 4096)
                    if (decoded != null) {
                        val aiResult = aiColorCoordinator.masterFrame(
                            bitmap = decoded,
                            mode = state.aiProcessingMode,
                            baseProfile = state.colorProfile,
                            baseSharpen = state.sharpenAmount
                        )
                        aiStatusNote = "${state.aiProcessingMode.shortLabel}: ${aiResult.summary}"
                        val processed = ImageProcessor.applyProStudioEdits(decoded, aiResult.params)
                        if (processed !== decoded) decoded.recycle()
                        val item = mediaStoreRepository.saveBitmap100Percent(processed, baseName, specs)
                        processed.recycle()
                        item
                    } else {
                        mediaStoreRepository.saveJpegBytes(bytes, baseName, specs)
                    }
                }
                if (saved != null) CaptureOutcome.Success(
                    saved,
                    aiStatusNote ?: "Saved ARcam 100% JPEG"
                )
                else CaptureOutcome.Error("Failed saving JPEG to MediaStore")
            }

            CaptureFormat.RAW_DNG, CaptureFormat.RAW_PLUS_JPEG -> {
                val rSurface = rawReader?.surface
                if (!activeCapabilities.supportsRawDng || rSurface == null) {
                    return@withContext CaptureOutcome.Error("RAW DNG is not supported on this lens. Switch to JPG 100% or MFNR.")
                }

                val rawImgDef = CompletableDeferred<Image>()
                val resDef = CompletableDeferred<TotalCaptureResult>()
                val jpegDef = if (state.captureFormat == CaptureFormat.RAW_PLUS_JPEG) CompletableDeferred<ByteArray>() else null

                pendingRawImageDeferred = rawImgDef
                pendingCaptureResultDeferred = resDef
                pendingJpegCapture = jpegDef

                val stillReq = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(rSurface)
                    if (jpegDef != null) {
                        addTarget(jpegSurface)
                        set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    }
                    applyProRequestSettings(this, state, isStillCapture = true)
                }

                session.capture(
                    stillReq.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            s: CameraCaptureSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult
                        ) {
                            resDef.complete(result)
                        }
                    },
                    cameraHandler
                )

                val rawImg = withTimeoutOrNull(9000L) { rawImgDef.await() }
                val capResult = withTimeoutOrNull(9000L) { resDef.await() }
                val jpegBytes = jpegDef?.let { withTimeoutOrNull(9000L) { it.await() } }

                if (rawImg == null || capResult == null) {
                    rawImg?.close()
                    return@withContext CaptureOutcome.Error("RAW sensor capture timed out")
                }

                val savedRaw = try {
                    mediaStoreRepository.saveRawDng(
                        characteristics = chars,
                        captureResult = capResult,
                        rawImage = rawImg,
                        exifOrientation = exifOrientation,
                        baseName = baseName
                    )
                } finally {
                    rawImg.close()
                }

                var rawNote: String? = null
                val savedJpg = if (jpegBytes != null) {
                    if (!state.aiNaturalGradeEnabled && state.colorProfile == ColorProfile.HNCS_NATURAL && state.sharpenAmount <= 0.1f) {
                        mediaStoreRepository.saveJpegBytes(jpegBytes, baseName, specs)
                    } else {
                        val decoded = ImageProcessor.decodeOrientedBitmap(jpegBytes, 0, maxEdgePx = 4096)
                        if (decoded != null) {
                            val aiResult = aiColorCoordinator.masterFrame(
                                bitmap = decoded,
                                mode = state.aiProcessingMode,
                                baseProfile = state.colorProfile,
                                baseSharpen = state.sharpenAmount
                            )
                            rawNote = "Saved RAW + ${aiResult.summary}"
                            val processed = ImageProcessor.applyProStudioEdits(decoded, aiResult.params)
                            if (processed !== decoded) decoded.recycle()
                            val item = mediaStoreRepository.saveBitmap100Percent(processed, baseName, specs)
                            processed.recycle()
                            item
                        } else {
                            mediaStoreRepository.saveJpegBytes(jpegBytes, baseName, specs)
                        }
                    }
                } else null

                val primaryItem = savedJpg ?: savedRaw
                if (primaryItem != null) {
                    val msg = rawNote ?: if (savedJpg != null && savedRaw != null) "Saved RAW DNG + JPEG 100%"
                    else "Saved 14-bit RAW DNG"
                    CaptureOutcome.Success(primaryItem, msg)
                } else {
                    CaptureOutcome.Error("Failed saving RAW DNG")
                }
            }

            CaptureFormat.MFNR_BURST -> {
                val burstCount = 4
                val burstDeferred = CompletableDeferred<List<ByteArray>>()
                expectedBurstCount = burstCount
                pendingBurstJpegs = mutableListOf()
                pendingBurstDeferred = burstDeferred

                val requests = List(burstCount) {
                    device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(jpegSurface)
                        applyProRequestSettings(this, state, isStillCapture = true)
                        // Disable heavy ISP noise reduction so MFNR temporal stacking keeps crisp optical texture
                        set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL)
                        set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    }.build()
                }

                session.captureBurst(requests, null, cameraHandler)
                val framesBytes = withTimeoutOrNull(12_000L) { burstDeferred.await() }
                pendingBurstJpegs = null
                pendingBurstDeferred = null

                if (framesBytes.isNullOrEmpty()) {
                    return@withContext CaptureOutcome.Error("MFNR burst timed out")
                }

                val bitmaps = framesBytes.mapNotNull { bytes ->
                    ImageProcessor.decodeOrientedBitmap(bytes, 0, maxEdgePx = 3200)
                }
                if (bitmaps.isEmpty()) {
                    return@withContext CaptureOutcome.Error("Failed decoding burst frames")
                }

                val stacked = ImageProcessor.fuseMultiFrameMfnr(
                    frames = bitmaps,
                    profile = state.colorProfile,
                    sharpenAmount = state.sharpenAmount
                )
                bitmaps.forEach { it.recycle() }

                var mfnrNote = "Stacked ${framesBytes.size} frames (MFNR)"
                val finalMfnr = if (state.aiNaturalGradeEnabled) {
                    val aiResult = aiColorCoordinator.masterFrame(
                        bitmap = stacked,
                        mode = state.aiProcessingMode,
                        baseProfile = state.colorProfile,
                        baseSharpen = state.sharpenAmount
                    )
                    mfnrNote = "MFNR + ${aiResult.summary}"
                    val graded = ImageProcessor.applyProStudioEdits(stacked, aiResult.params)
                    if (graded !== stacked) stacked.recycle()
                    graded
                } else stacked

                val saved = mediaStoreRepository.saveBitmap100Percent(finalMfnr, "${baseName}_MFNR", specs)
                finalMfnr.recycle()
                if (saved != null) CaptureOutcome.Success(saved, mfnrNote)
                else CaptureOutcome.Error("Failed saving MFNR output")
            }

            CaptureFormat.HDR_FUSION -> {
                val burstDeferred = CompletableDeferred<List<ByteArray>>()
                expectedBurstCount = 3
                pendingBurstJpegs = mutableListOf()
                pendingBurstDeferred = burstDeferred

                val evRange = activeCapabilities.evRange
                val step = activeCapabilities.evStep.coerceAtLeast(0.1f)
                val twoEvSteps = (2f / step).roundToInt()

                val underReq = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(jpegSurface)
                    applyProRequestSettings(this, state, isStillCapture = true)
                    if (!state.isAutoShutter && state.shootingMode == ShootingMode.MANUAL) {
                        val underExp = (state.manualExposureNs / 4L).coerceIn(
                            activeCapabilities.exposureTimeRangeNs.lower,
                            activeCapabilities.exposureTimeRangeNs.upper
                        )
                        set(CaptureRequest.SENSOR_EXPOSURE_TIME, underExp)
                    } else {
                        val comp = (state.evCompensationSteps - twoEvSteps).coerceIn(evRange.lower, evRange.upper)
                        set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, comp)
                    }
                    set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                }.build()

                val normReq = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(jpegSurface)
                    applyProRequestSettings(this, state, isStillCapture = true)
                    set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                }.build()

                val overReq = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(jpegSurface)
                    applyProRequestSettings(this, state, isStillCapture = true)
                    if (!state.isAutoShutter && state.shootingMode == ShootingMode.MANUAL) {
                        val overExp = (state.manualExposureNs * 4L).coerceIn(
                            activeCapabilities.exposureTimeRangeNs.lower,
                            minOf(activeCapabilities.exposureTimeRangeNs.upper, 500_000_000L)
                        )
                        set(CaptureRequest.SENSOR_EXPOSURE_TIME, overExp)
                    } else {
                        val comp = (state.evCompensationSteps + twoEvSteps).coerceIn(evRange.lower, evRange.upper)
                        set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, comp)
                    }
                    set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                }.build()

                session.captureBurst(listOf(underReq, normReq, overReq), null, cameraHandler)
                val framesBytes = withTimeoutOrNull(12_000L) { burstDeferred.await() }
                pendingBurstJpegs = null
                pendingBurstDeferred = null

                if (framesBytes == null || framesBytes.size < 3) {
                    return@withContext CaptureOutcome.Error("HDR bracket burst incomplete")
                }

                val b0 = ImageProcessor.decodeOrientedBitmap(framesBytes[0], 0, maxEdgePx = 3000)
                val b1 = ImageProcessor.decodeOrientedBitmap(framesBytes[1], 0, maxEdgePx = 3000)
                val b2 = ImageProcessor.decodeOrientedBitmap(framesBytes[2], 0, maxEdgePx = 3000)
                if (b0 == null || b1 == null || b2 == null) {
                    b0?.recycle(); b1?.recycle(); b2?.recycle()
                    return@withContext CaptureOutcome.Error("Failed decoding HDR brackets")
                }

                val hdrBmp = ImageProcessor.fuseExposureBracketHdr(
                    under = b0,
                    normal = b1,
                    over = b2,
                    profile = state.colorProfile,
                    sharpenAmount = state.sharpenAmount
                )
                b0.recycle(); b1.recycle(); b2.recycle()

                var hdrNote = "Fused 3-EV HDR+ Frame"
                val finalHdr = if (state.aiNaturalGradeEnabled) {
                    val aiResult = aiColorCoordinator.masterFrame(
                        bitmap = hdrBmp,
                        mode = state.aiProcessingMode,
                        baseProfile = state.colorProfile,
                        baseSharpen = state.sharpenAmount
                    )
                    hdrNote = "HDR+ + ${aiResult.summary}"
                    val graded = ImageProcessor.applyProStudioEdits(hdrBmp, aiResult.params)
                    if (graded !== hdrBmp) hdrBmp.recycle()
                    graded
                } else hdrBmp

                val saved = mediaStoreRepository.saveBitmap100Percent(finalHdr, "${baseName}_HDR", specs)
                finalHdr.recycle()
                if (saved != null) CaptureOutcome.Success(saved, hdrNote)
                else CaptureOutcome.Error("Failed saving HDR+ output")
            }
        }
    }

    private fun applyProRequestSettings(
        builder: CaptureRequest.Builder,
        state: CameraUiState,
        isStillCapture: Boolean
    ) {
        val caps = activeCapabilities
        val chars = activeCharacteristics

        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)

        // 1. Exposure Mode & Exposure Triangle
        val useManualAe = caps.supportsManualSensor && (
            (state.shootingMode == ShootingMode.MANUAL && !state.isAutoIso && !state.isAutoShutter) ||
                (state.shootingMode == ShootingMode.SHUTTER_PRIORITY && !state.isAutoShutter)
            )

        if (useManualAe) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val clampedIso = if (state.isAutoIso || state.shootingMode == ShootingMode.SHUTTER_PRIORITY) {
                state.telemetry.liveIso.coerceIn(caps.isoRange.lower, caps.isoRange.upper)
            } else {
                state.manualIso.coerceIn(caps.isoRange.lower, caps.isoRange.upper)
            }
            val clampedExp = state.manualExposureNs.coerceIn(
                caps.exposureTimeRangeNs.lower,
                caps.exposureTimeRangeNs.upper
            )
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, clampedIso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, clampedExp)
        } else {
            val availAe = chars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: intArrayOf(CaptureRequest.CONTROL_AE_MODE_ON)
            val desiredAe = when (state.flashOption) {
                FlashOption.ON -> CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                FlashOption.AUTO -> CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                else -> CaptureRequest.CONTROL_AE_MODE_ON
            }
            val aeMode = if (availAe.contains(desiredAe)) desiredAe else CaptureRequest.CONTROL_AE_MODE_ON
            builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, state.isAeAfLocked)
            val effectiveEv = if (state.isAeAfLocked) {
                state.evCompensationSteps
            } else if (state.aiShutterAssistEnabled && state.shootingMode == ShootingMode.AUTO && state.evCompensationSteps == 0) {
                state.sceneGuidance.recommendedEvSteps
            } else {
                state.evCompensationSteps
            }
            if (caps.evRange.lower < caps.evRange.upper) {
                val clampedEv = effectiveEv.coerceIn(caps.evRange.lower, caps.evRange.upper)
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
            }
        }

        // Hardware multi-aperture support when available
        if (caps.availableApertures.size > 1) {
            val closestAperture = caps.availableApertures.minByOrNull { abs(it - state.selectedAperture) }
            if (closestAperture != null) {
                builder.set(CaptureRequest.LENS_APERTURE, closestAperture)
            }
        }

        // Flash Torch / Single (only when flash unit exists on sensor)
        val hasFlash = chars?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        if (hasFlash) {
            when (state.flashOption) {
                FlashOption.TORCH -> builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                FlashOption.ON -> if (isStillCapture) {
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_SINGLE)
                } else {
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                }
                else -> builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
        }

        // 2. Focus Mode (Auto vs Manual Diopters) safely guarded against HAL capabilities
        val availAf = chars?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        if (state.isAutoFocus || !caps.supportsManualFocus) {
            val afMode = when {
                state.isAeAfLocked && availAf.contains(CaptureRequest.CONTROL_AF_MODE_AUTO) ->
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                availAf.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ->
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                availAf.contains(CaptureRequest.CONTROL_AF_MODE_AUTO) ->
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                else -> CaptureRequest.CONTROL_AF_MODE_OFF
            }
            builder.set(CaptureRequest.CONTROL_AF_MODE, afMode)
        } else {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val dist = state.manualFocusNormalized.coerceIn(0f, 1f) * caps.minFocusDistanceDiopters
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, dist)
        }

        // 3. White Balance & Custom Kelvin + Tint safely guarded
        val availAwb = chars?.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: intArrayOf(CaptureRequest.CONTROL_AWB_MODE_AUTO)
        if (state.wbPreset == WhiteBalancePreset.CUSTOM_KELVIN && availAwb.contains(CaptureRequest.CONTROL_AWB_MODE_OFF)) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                ExposureCalculator.kelvinToRggbGains(state.customKelvin, state.wbTint)
            )
        } else {
            val desiredAwb = state.wbPreset.awbMode
            val awbMode = if (availAwb.contains(desiredAwb)) desiredAwb else CaptureRequest.CONTROL_AWB_MODE_AUTO
            builder.set(CaptureRequest.CONTROL_AWB_MODE, awbMode)
        }

        // 4. Optical / Digital Zoom (verify CONTROL_ZOOM_RATIO_RANGE is advertised on API 30+)
        val clampedZoom = state.zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
        val hasZoomRange = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            chars?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null
        if (hasZoomRange) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
        } else if (clampedZoom > 1.01f) {
            chars?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.let { rect ->
                val cropW = (rect.width() / clampedZoom).roundToInt()
                val cropH = (rect.height() / clampedZoom).roundToInt()
                val left = (rect.width() - cropW) / 2
                val top = (rect.height() - cropH) / 2
                builder.set(
                    CaptureRequest.SCALER_CROP_REGION,
                    Rect(rect.left + left, rect.top + top, rect.left + left + cropW, rect.top + top + cropH)
                )
            }
        }

        // 5. High-Quality ISP Optical Pipeline Flags (guarded by hardware availability)
        if (isStillCapture) {
            val availEdge = chars?.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
            if (availEdge?.contains(CaptureRequest.EDGE_MODE_HIGH_QUALITY) == true) {
                builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
            }
            val availNr = chars?.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
            if (availNr != null && availNr.contains(state.noiseReduction.mode)) {
                builder.set(CaptureRequest.NOISE_REDUCTION_MODE, state.noiseReduction.mode)
            }
            val availAb = chars?.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES)
            if (availAb?.contains(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY) == true) {
                builder.set(
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                )
            }
            val availHot = chars?.get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES)
            if (availHot?.contains(CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY) == true) {
                builder.set(CaptureRequest.HOT_PIXEL_MODE, CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY)
            }
            val availShading = chars?.get(CameraCharacteristics.SHADING_AVAILABLE_MODES)
            if (availShading?.contains(CaptureRequest.SHADING_MODE_HIGH_QUALITY) == true) {
                builder.set(CaptureRequest.SHADING_MODE, CaptureRequest.SHADING_MODE_HIGH_QUALITY)
            }
            val availTonemap = chars?.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)
            if (availTonemap?.contains(CaptureRequest.TONEMAP_MODE_HIGH_QUALITY) == true) {
                builder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_HIGH_QUALITY)
            }
        }
        if (caps.supportsOpticalStabilization) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            )
        }
    }

    private fun buildCapabilitiesInfo(cameraId: String, chars: CameraCharacteristics): HardwareCapabilitiesInfo {
        val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
        val availCaps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()

        val supportsRaw = availCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsManual = availCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val supportsBurst = availCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE)

        val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val supportsManualFocus = minFocus > 0f &&
            (chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CaptureRequest.CONTROL_AF_MODE_OFF) == true)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: intArrayOf()
        val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: Range(100, 3200)
        val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            ?: Range(100_000L, 1_000_000_000L)
        val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(-12, 12)
        val evStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f

        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.7f
        val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: listOf(1.8f)
        val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val eq35 = ExposureCalculator.computeEquivalent35mm(
            focal,
            sensorSize?.width ?: 6.4f,
            sensorSize?.height ?: 4.8f
        )

        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        val minZoom = zoomRange?.lower ?: 1.0f
        val maxZoom = zoomRange?.upper
            ?: (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4.0f).coerceAtLeast(1f)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val maxJpeg = map?.getOutputSizes(ImageFormat.JPEG)
            ?.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(4000, 3000)
        val maxRaw = if (supportsRaw) {
            map?.getOutputSizes(ImageFormat.RAW_SENSOR)
                ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
        } else null

        val mp = (maxJpeg.width.toLong() * maxJpeg.height.toLong()) / 1_000_000.0
        val sensorDimStr = if (sensorSize != null) {
            String.format(Locale.US, "%.2f × %.2f mm", sensorSize.width, sensorSize.height)
        } else "N/A"

        return HardwareCapabilitiesInfo(
            cameraId = cameraId,
            hardwareLevelLabel = hardwareLevelName(hwLevel),
            supportsRawDng = supportsRaw && maxRaw != null,
            supportsManualSensor = supportsManual,
            supportsBurstCapture = supportsBurst,
            supportsManualFocus = supportsManualFocus,
            supportsOpticalStabilization = supportsOis,
            isoRange = isoRange,
            exposureTimeRangeNs = expRange,
            evRange = evRange,
            evStep = evStep,
            minFocusDistanceDiopters = minFocus,
            focalLengthMm = focal,
            equivalent35mm = eq35,
            availableApertures = apertures,
            maxZoomRatio = maxZoom,
            minZoomRatio = minZoom,
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            maxJpegSize = maxJpeg,
            maxRawSize = maxRaw,
            sensorSizeMm = sensorDimStr,
            megapixelLabel = String.format(Locale.US, "%.1f MP", mp)
        )
    }

    private fun chooseOptimalPreviewSize(
        map: StreamConfigurationMap,
        targetRatio: Float,
        viewWidth: Int,
        viewHeight: Int
    ): Size {
        val choices = map.getOutputSizes(SurfaceTexture::class.java) ?: return Size(1920, 1440)
        val maxW = 1920
        val maxH = 1440
        val matching = choices.filter { size ->
            size.width <= maxW && size.height <= maxH &&
                abs((size.width.toFloat() / size.height.toFloat()) - targetRatio) < 0.2f
        }
        return matching.maxByOrNull { it.width * it.height }
            ?: choices.filter { it.width <= 1920 && it.height <= 1440 }.maxByOrNull { it.width * it.height }
            ?: choices.first()
    }

    private fun chooseOptimalYuvSize(map: StreamConfigurationMap, ratio: Float): Size {
        val sizes = map.getOutputSizes(ImageFormat.YUV_420_888) ?: return Size(640, 480)
        return sizes
            .filter { it.width in 320..720 && it.height in 240..720 }
            .minByOrNull { abs((it.width.toFloat() / it.height.toFloat()) - ratio) }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(640, 480)
    }

    fun configureTextureViewTransform(view: TextureView, bufferSize: Size, displayRotation: Int) {
        val viewWidth = view.width.toFloat()
        val viewHeight = view.height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f || bufferSize.width <= 0 || bufferSize.height <= 0) return

        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth, viewHeight)
        val bufferRect = RectF(0f, 0f, bufferSize.height.toFloat(), bufferSize.width.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()

        if (displayRotation == Surface.ROTATION_90 || displayRotation == Surface.ROTATION_270) {
            bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
            val scale = maxOf(
                viewHeight / bufferSize.height.toFloat(),
                viewWidth / bufferSize.width.toFloat()
            )
            matrix.postScale(scale, scale, centerX, centerY)
            matrix.postRotate((90 * (displayRotation - 2)).toFloat(), centerX, centerY)
        } else {
            if (displayRotation == Surface.ROTATION_180) {
                matrix.postRotate(180f, centerX, centerY)
            }
            val bw = bufferSize.width.toFloat()
            val bh = bufferSize.height.toFloat()
            val bufRatio = if (viewWidth <= viewHeight) {
                minOf(bw, bh) / maxOf(bw, bh)
            } else {
                maxOf(bw, bh) / minOf(bw, bh)
            }
            val viewRatio = viewWidth / viewHeight
            val scaleX: Float
            val scaleY: Float
            if (viewRatio > bufRatio) {
                scaleX = 1f
                scaleY = viewRatio / bufRatio
            } else {
                scaleX = bufRatio / viewRatio
                scaleY = 1f
            }
            matrix.postScale(scaleX, scaleY, centerX, centerY)
        }
        view.post { view.setTransform(matrix) }
    }

    private fun getSensorToDisplayRotation(chars: CameraCharacteristics, displayRotation: Int): Int {
        val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val deviceDeg = when (displayRotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (isFrontCamera) {
            (sensorOrientation + deviceDeg) % 360
        } else {
            (sensorOrientation - deviceDeg + 360) % 360
        }
    }

    private fun getJpegOrientation(
        chars: CameraCharacteristics,
        deviceOrientationDeg: Int,
        isFront: Boolean
    ): Int {
        val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        return if (isFront) {
            (sensorOrientation - deviceOrientationDeg + 360) % 360
        } else {
            (sensorOrientation + deviceOrientationDeg) % 360
        }
    }

    private fun calculateMeteringRect(
        normX: Float,
        normY: Float,
        activeArray: Rect,
        sensorOrientation: Int,
        isFront: Boolean,
        zoomRatio: Float
    ): MeteringRectangle {
        val nx = normX.coerceIn(0f, 1f)
        val ny = normY.coerceIn(0f, 1f)

        val sx: Float
        val sy: Float
        when (sensorOrientation) {
            90 -> {
                sx = ny
                sy = if (isFront) nx else 1f - nx
            }
            270 -> {
                sx = 1f - ny
                sy = if (isFront) 1f - nx else nx
            }
            180 -> {
                sx = if (isFront) nx else 1f - nx
                sy = 1f - ny
            }
            else -> {
                sx = if (isFront) 1f - nx else nx
                sy = ny
            }
        }

        val effZoom = zoomRatio.coerceAtLeast(1f)
        val cropW = activeArray.width() / effZoom
        val cropH = activeArray.height() / effZoom
        val cropLeft = activeArray.left + (activeArray.width() - cropW) / 2f
        val cropTop = activeArray.top + (activeArray.height() - cropH) / 2f

        val cx = (cropLeft + sx * cropW).roundToInt()
        val cy = (cropTop + sy * cropH).roundToInt()
        val boxSize = (minOf(cropW, cropH) * 0.14f).roundToInt().coerceAtLeast(40)

        val left = (cx - boxSize / 2).coerceIn(activeArray.left, activeArray.right - boxSize)
        val top = (cy - boxSize / 2).coerceIn(activeArray.top, activeArray.bottom - boxSize)

        return MeteringRectangle(left, top, boxSize, boxSize, MeteringRectangle.METERING_WEIGHT_MAX - 1)
    }

    sealed class CaptureOutcome {
        data class Success(val item: com.example.camera.model.CapturedMediaItem, val message: String) : CaptureOutcome()
        data class Error(val reason: String) : CaptureOutcome()
    }
}
