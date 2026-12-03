package com.example.camera.model

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.util.Range
import android.util.Size

enum class ShootingMode(val code: String, val label: String, val description: String) {
    AUTO("AUTO", "Auto", "ARcam intelligent metering, focus & natural mastering"),
    PROGRAM("P", "Program", "Auto exposure with EV bias, aperture & WB"),
    APERTURE_PRIORITY("A", "Aperture", "Optical aperture & depth priority"),
    SHUTTER_PRIORITY("S", "Shutter", "Lock shutter speed, auto ISO"),
    MANUAL("M", "Manual", "Full manual shutter, ISO, aperture, WB & focus")
}

enum class CaptureFormat(val shortLabel: String, val fullLabel: String, val subtitle: String) {
    JPEG_100("JPG 100%", "JPEG 100% Quality", "Zero-compression full-res sensor output"),
    RAW_DNG("RAW DNG", "14-bit RAW DNG", "Uncompressed Bayer sensor negative"),
    RAW_PLUS_JPEG("RAW+JPG", "RAW DNG + JPEG 100%", "Simultaneous DNG negative & finished JPEG"),
    MFNR_BURST("MFNR", "Multi-Frame NR Stack", "4-frame aligned burst for maximum SNR"),
    HDR_FUSION("HDR+", "3-EV Bracket Fusion", "Mertens dynamic range fusion (-2/0/+2 EV)")
}

enum class ColorProfile(val label: String, val shortLabel: String, val subtitle: String) {
    HNCS_NATURAL("HNCS Natural", "HNCS", "Medium-format true-to-life natural color"),
    X2D_MEDIUM("X2D Medium", "X2D", "Deep tonal separation & silky highlights"),
    BLACKMAGIC_FILM("BMD Film", "BMD", "Cinema latitude with gentle shadow roll-off"),
    LEICA_CHROME("Leica Chrome", "CHR", "Crisp editorial micro-contrast & rich blacks"),
    PORTRA_400("Portra 400", "POR", "Warm analog film skin tones & golden light"),
    LEICA_MONOCHROME("Monochrom", "B&W", "High-acutance panchromatic black & white")
}

enum class GridOverlay(val label: String) {
    NONE("Off"),
    RULE_OF_THIRDS("3x3 Thirds"),
    GOLDEN_RATIO("Phi Golden"),
    DIAGONAL("Diagonal"),
    CROSSHAIR("Crosshair")
}

enum class PeakingColor(val label: String, val argb: Int) {
    CYAN("Cyan", 0xFF00E5FF.toInt()),
    RED("Red", 0xFFFF3B30.toInt()),
    AMBER("Amber", 0xFFFFB74D.toInt()),
    GREEN("Green", 0xFF00E676.toInt())
}

enum class PeakingSensitivity(val label: String, val threshold: Int) {
    LOW("Low", 190),
    MEDIUM("Med", 135),
    HIGH("High", 90)
}

enum class WhiteBalancePreset(val label: String, val shortLabel: String, val awbMode: Int, val kelvin: Int) {
    AUTO("Auto WB", "AWB", CaptureRequest.CONTROL_AWB_MODE_AUTO, 5500),
    DAYLIGHT("Daylight", "5500K", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT, 5500),
    CLOUDY("Cloudy", "6500K", CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, 6500),
    TUNGSTEN("Tungsten", "3200K", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT, 3200),
    FLUORESCENT("Fluorescent", "4200K", CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT, 4200),
    SHADE("Shade", "7500K", CaptureRequest.CONTROL_AWB_MODE_SHADE, 7500),
    CUSTOM_KELVIN("Custom K", "K", CaptureRequest.CONTROL_AWB_MODE_OFF, 5200)
}

enum class FlashOption(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On"),
    TORCH("Torch")
}

enum class NoiseReductionQuality(val label: String, val mode: Int) {
    NATURAL_MINIMAL("Minimal (Pure Detail)", CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL),
    HIGH_QUALITY("High Quality", CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY),
    FAST("Fast", CaptureRequest.NOISE_REDUCTION_MODE_FAST),
    OFF("Off (Zero Smoothing)", CaptureRequest.NOISE_REDUCTION_MODE_OFF)
}

enum class ProDialCategory(val label: String) {
    SHUTTER("S"),
    ISO("ISO"),
    APERTURE("f/"),
    EV("EV"),
    FOCUS("FOCUS"),
    WB("WB"),
    PROFILE("GRADE")
}

enum class AspectRatioOption(val label: String, val ratio: Float) {
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_2("3:2", 3f / 2f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_1_1("1:1", 1f)
}

enum class AiProcessingMode(
    val shortLabel: String,
    val fullLabel: String,
    val subtitle: String
) {
    HYBRID_AUTO(
        "AI HYB",
        "Hybrid AI (Online + Offline)",
        "Gemini Vision when online, ARcam Neural Engine offline"
    ),
    OFFLINE_PRO(
        "AI LOC",
        "Offline AI Engine",
        "100% on-device zone, light & natural color mastering"
    ),
    PURE_OPTICAL(
        "RAW LUT",
        "Pure Optical LUT",
        "Zero AI adjustment — direct optical profile & sensor response"
    )
}

data class AiSceneGuidance(
    val sceneLabel: String = "Balanced Light",
    val meanLuma: Float = 0.5f,
    val dynamicRangeSpread: Float = 0.5f,
    val recommendedShutterNs: Long = 8_000_000L,
    val recommendedIso: Int = 100,
    val recommendedEvSteps: Int = 0,
    val recommendedFormat: CaptureFormat? = null,
    val suggestionText: String? = null
)

data class CameraLensInfo(
    val cameraId: String,
    val isFront: Boolean,
    val focalLengthMm: Float,
    val equivalent35mm: Int,
    val aperture: Float,
    val label: String,
    val zoomBadge: String
)

data class HardwareCapabilitiesInfo(
    val cameraId: String = "0",
    val hardwareLevelLabel: String = "UNKNOWN",
    val supportsRawDng: Boolean = false,
    val supportsManualSensor: Boolean = false,
    val supportsBurstCapture: Boolean = false,
    val supportsManualFocus: Boolean = false,
    val supportsOpticalStabilization: Boolean = false,
    val isoRange: Range<Int> = Range(100, 3200),
    val exposureTimeRangeNs: Range<Long> = Range(100_000L, 1_000_000_000L),
    val evRange: Range<Int> = Range(-12, 12),
    val evStep: Float = 0.333f,
    val minFocusDistanceDiopters: Float = 0f,
    val focalLengthMm: Float = 4.7f,
    val equivalent35mm: Int = 24,
    val availableApertures: List<Float> = listOf(1.8f),
    val maxZoomRatio: Float = 8f,
    val minZoomRatio: Float = 1f,
    val sensorOrientation: Int = 90,
    val maxJpegSize: Size = Size(4000, 3000),
    val maxRawSize: Size? = null,
    val sensorSizeMm: String = "N/A",
    val megapixelLabel: String = "12.0 MP"
)

data class LiveHistogramData(
    val luma: FloatArray = FloatArray(64),
    val red: FloatArray = FloatArray(64),
    val green: FloatArray = FloatArray(64),
    val blue: FloatArray = FloatArray(64),
    val clippedHighlightPct: Float = 0f,
    val crushedShadowPct: Float = 0f,
    val focusSharpnessScore: Int = 0
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

data class ViewfinderTelemetry(
    val liveIso: Int = 100,
    val liveExposureNs: Long = 8_333_333L,
    val liveAperture: Float = 1.8f,
    val liveFocalLengthMm: Float = 24f,
    val liveFocusDistanceDiopters: Float = 0f,
    val afState: Int = 0,
    val aeState: Int = 0,
    val meteredEvOffset: Float = 0f,
    val isFocusLocked: Boolean = false,
    val isExposureLocked: Boolean = false
)

data class FocusReticleState(
    val normalizedX: Float,
    val normalizedY: Float,
    val isVisible: Boolean = false,
    val isLocked: Boolean = false,
    val isAeLocked: Boolean = false
)

data class CapturedMediaItem(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val isRawDng: Boolean,
    val dateTakenMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int
)

data class ExifMetadataInfo(
    val fileName: String = "",
    val fileSizeFormatted: String = "",
    val dimensions: String = "",
    val megapixels: String = "",
    val formatLabel: String = "",
    val cameraMakeModel: String = "",
    val focalLength: String = "",
    val aperture: String = "",
    val shutterSpeed: String = "",
    val iso: String = "",
    val exposureBias: String = "",
    val whiteBalance: String = "",
    val colorSpace: String = "",
    val dateCaptured: String = ""
)

data class PostProcessParams(
    val profile: ColorProfile = ColorProfile.HNCS_NATURAL,
    val exposureEv: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val clarity: Float = 0.08f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val sharpen: Float = 0.28f,
    val denoise: Float = 0.12f
) {
    val isIdentity: Boolean
        get() = profile == ColorProfile.HNCS_NATURAL &&
            exposureEv == 0f &&
            contrast == 0f &&
            highlights == 0f &&
            shadows == 0f &&
            clarity == 0f &&
            temperature == 0f &&
            tint == 0f &&
            vibrance == 0f &&
            sharpen == 0f &&
            denoise == 0f
}

data class CameraUiState(
    val hasCameraPermission: Boolean = false,
    val isCameraReady: Boolean = false,
    val cameraError: String? = null,
    val lenses: List<CameraLensInfo> = emptyList(),
    val activeLensId: String = "0",
    val capabilities: HardwareCapabilitiesInfo = HardwareCapabilitiesInfo(),
    val shootingMode: ShootingMode = ShootingMode.AUTO,
    val captureFormat: CaptureFormat = CaptureFormat.JPEG_100,
    val colorProfile: ColorProfile = ColorProfile.HNCS_NATURAL,
    val aiProcessingMode: AiProcessingMode = AiProcessingMode.HYBRID_AUTO,
    val aiShutterAssistEnabled: Boolean = true,
    val liveColorPreviewEnabled: Boolean = true,
    val isOnlineAvailable: Boolean = false,
    val sceneGuidance: AiSceneGuidance = AiSceneGuidance(),
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val flashOption: FlashOption = FlashOption.OFF,
    val timerSeconds: Int = 0,
    val countdownRemaining: Int = 0,
    val gridOverlay: GridOverlay = GridOverlay.RULE_OF_THIRDS,
    val showHistogram: Boolean = true,
    val showFocusPeaking: Boolean = false,
    val peakingColor: PeakingColor = PeakingColor.CYAN,
    val peakingSensitivity: PeakingSensitivity = PeakingSensitivity.MEDIUM,
    val showZebras: Boolean = false,
    val showHorizonLevel: Boolean = true,
    val noiseReduction: NoiseReductionQuality = NoiseReductionQuality.NATURAL_MINIMAL,
    val sharpenAmount: Float = 0.35f,
    val activeDial: ProDialCategory? = null,
    val isAutoIso: Boolean = true,
    val manualIso: Int = 200,
    val isAutoShutter: Boolean = true,
    val manualExposureNs: Long = 8_333_333L,
    val selectedAperture: Float = 1.8f,
    val evCompensationSteps: Int = 0,
    val isAutoFocus: Boolean = true,
    val manualFocusNormalized: Float = 0.5f,
    val isAeAfLocked: Boolean = false,
    val wbPreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val customKelvin: Int = 5500,
    val wbTint: Float = 0f,
    val zoomRatio: Float = 1.0f,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val deviceOrientationDegrees: Int = 0,
    val telemetry: ViewfinderTelemetry = ViewfinderTelemetry(),
    val histogram: LiveHistogramData = LiveHistogramData(),
    val focusReticle: FocusReticleState = FocusReticleState(0.5f, 0.5f, false),
    val peakingBitmap: Bitmap? = null,
    val zebraBitmap: Bitmap? = null,
    val isCapturing: Boolean = false,
    val captureStatusMessage: String? = null,
    val shutterFlashTrigger: Long = 0L,
    val lastCapturedItem: CapturedMediaItem? = null,
    val showHardwareSheet: Boolean = false,
    val showFormatSheet: Boolean = false
) {
    val aiNaturalGradeEnabled: Boolean
        get() = aiProcessingMode != AiProcessingMode.PURE_OPTICAL
}

fun hardwareLevelName(level: Int?): String = when (level) {
    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3 (Full Pro + RAW)"
    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL (Manual Sensor)"
    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
    else -> "STANDARD"
}
