package com.example.camera.engine

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.camera.model.AiProcessingMode
import com.example.camera.model.AspectRatioOption
import com.example.camera.model.CaptureFormat
import com.example.camera.model.ColorProfile
import com.example.camera.model.GridOverlay
import com.example.camera.model.NoiseReductionQuality
import com.example.camera.model.PeakingColor
import com.example.camera.model.PeakingSensitivity
import com.example.camera.model.ShootingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.cameraDataStore: DataStore<Preferences> by preferencesDataStore(name = "arcam_prefs")

data class StoredCameraPreferences(
    val shootingMode: ShootingMode = ShootingMode.AUTO,
    val captureFormat: CaptureFormat = CaptureFormat.JPEG_100,
    val colorProfile: ColorProfile = ColorProfile.HNCS_NATURAL,
    val aiProcessingMode: AiProcessingMode = AiProcessingMode.HYBRID_AUTO,
    val aiShutterAssistEnabled: Boolean = true,
    val liveColorPreviewEnabled: Boolean = true,
    val gridOverlay: GridOverlay = GridOverlay.RULE_OF_THIRDS,
    val peakingColor: PeakingColor = PeakingColor.CYAN,
    val peakingSensitivity: PeakingSensitivity = PeakingSensitivity.MEDIUM,
    val showHistogram: Boolean = true,
    val showFocusPeaking: Boolean = false,
    val showZebras: Boolean = false,
    val showHorizonLevel: Boolean = true,
    val noiseReduction: NoiseReductionQuality = NoiseReductionQuality.NATURAL_MINIMAL,
    val sharpenAmount: Float = 0.35f,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3
)

class CameraPreferencesRepository(private val context: Context) {

    private object Keys {
        val SHOOTING_MODE = stringPreferencesKey("shooting_mode")
        val CAPTURE_FORMAT = stringPreferencesKey("capture_format")
        val COLOR_PROFILE = stringPreferencesKey("color_profile")
        val AI_PROCESSING_MODE = stringPreferencesKey("ai_processing_mode")
        val AI_SHUTTER_ASSIST = booleanPreferencesKey("ai_shutter_assist")
        val LIVE_COLOR_PREVIEW = booleanPreferencesKey("live_color_preview")
        val GRID_OVERLAY = stringPreferencesKey("grid_overlay")
        val PEAKING_COLOR = stringPreferencesKey("peaking_color")
        val PEAKING_SENSITIVITY = stringPreferencesKey("peaking_sensitivity")
        val SHOW_HISTOGRAM = booleanPreferencesKey("show_histogram")
        val SHOW_PEAKING = booleanPreferencesKey("show_peaking")
        val SHOW_ZEBRAS = booleanPreferencesKey("show_zebras")
        val SHOW_LEVEL = booleanPreferencesKey("show_level")
        val NOISE_REDUCTION = stringPreferencesKey("noise_reduction")
        val SHARPEN_AMOUNT = floatPreferencesKey("sharpen_amount")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
    }

    val preferencesFlow: Flow<StoredCameraPreferences> = context.cameraDataStore.data.map { prefs ->
        StoredCameraPreferences(
            shootingMode = enumValueOrDefault(prefs[Keys.SHOOTING_MODE], ShootingMode.AUTO),
            captureFormat = enumValueOrDefault(prefs[Keys.CAPTURE_FORMAT], CaptureFormat.JPEG_100),
            colorProfile = enumValueOrDefault(prefs[Keys.COLOR_PROFILE], ColorProfile.HNCS_NATURAL),
            aiProcessingMode = enumValueOrDefault(prefs[Keys.AI_PROCESSING_MODE], AiProcessingMode.HYBRID_AUTO),
            aiShutterAssistEnabled = prefs[Keys.AI_SHUTTER_ASSIST] ?: true,
            liveColorPreviewEnabled = prefs[Keys.LIVE_COLOR_PREVIEW] ?: true,
            gridOverlay = enumValueOrDefault(prefs[Keys.GRID_OVERLAY], GridOverlay.RULE_OF_THIRDS),
            peakingColor = enumValueOrDefault(prefs[Keys.PEAKING_COLOR], PeakingColor.CYAN),
            peakingSensitivity = enumValueOrDefault(prefs[Keys.PEAKING_SENSITIVITY], PeakingSensitivity.MEDIUM),
            showHistogram = prefs[Keys.SHOW_HISTOGRAM] ?: true,
            showFocusPeaking = prefs[Keys.SHOW_PEAKING] ?: false,
            showZebras = prefs[Keys.SHOW_ZEBRAS] ?: false,
            showHorizonLevel = prefs[Keys.SHOW_LEVEL] ?: true,
            noiseReduction = enumValueOrDefault(prefs[Keys.NOISE_REDUCTION], NoiseReductionQuality.NATURAL_MINIMAL),
            sharpenAmount = prefs[Keys.SHARPEN_AMOUNT] ?: 0.35f,
            aspectRatio = enumValueOrDefault(prefs[Keys.ASPECT_RATIO], AspectRatioOption.RATIO_4_3)
        )
    }

    suspend fun savePreferences(update: (StoredCameraPreferences) -> StoredCameraPreferences) {
        context.cameraDataStore.edit { prefs ->
            val current = StoredCameraPreferences(
                shootingMode = enumValueOrDefault(prefs[Keys.SHOOTING_MODE], ShootingMode.AUTO),
                captureFormat = enumValueOrDefault(prefs[Keys.CAPTURE_FORMAT], CaptureFormat.JPEG_100),
                colorProfile = enumValueOrDefault(prefs[Keys.COLOR_PROFILE], ColorProfile.HNCS_NATURAL),
                aiProcessingMode = enumValueOrDefault(prefs[Keys.AI_PROCESSING_MODE], AiProcessingMode.HYBRID_AUTO),
                aiShutterAssistEnabled = prefs[Keys.AI_SHUTTER_ASSIST] ?: true,
                liveColorPreviewEnabled = prefs[Keys.LIVE_COLOR_PREVIEW] ?: true,
                gridOverlay = enumValueOrDefault(prefs[Keys.GRID_OVERLAY], GridOverlay.RULE_OF_THIRDS),
                peakingColor = enumValueOrDefault(prefs[Keys.PEAKING_COLOR], PeakingColor.CYAN),
                peakingSensitivity = enumValueOrDefault(prefs[Keys.PEAKING_SENSITIVITY], PeakingSensitivity.MEDIUM),
                showHistogram = prefs[Keys.SHOW_HISTOGRAM] ?: true,
                showFocusPeaking = prefs[Keys.SHOW_PEAKING] ?: false,
                showZebras = prefs[Keys.SHOW_ZEBRAS] ?: false,
                showHorizonLevel = prefs[Keys.SHOW_LEVEL] ?: true,
                noiseReduction = enumValueOrDefault(prefs[Keys.NOISE_REDUCTION], NoiseReductionQuality.NATURAL_MINIMAL),
                sharpenAmount = prefs[Keys.SHARPEN_AMOUNT] ?: 0.35f,
                aspectRatio = enumValueOrDefault(prefs[Keys.ASPECT_RATIO], AspectRatioOption.RATIO_4_3)
            )
            val next = update(current)
            prefs[Keys.SHOOTING_MODE] = next.shootingMode.name
            prefs[Keys.CAPTURE_FORMAT] = next.captureFormat.name
            prefs[Keys.COLOR_PROFILE] = next.colorProfile.name
            prefs[Keys.AI_PROCESSING_MODE] = next.aiProcessingMode.name
            prefs[Keys.AI_SHUTTER_ASSIST] = next.aiShutterAssistEnabled
            prefs[Keys.LIVE_COLOR_PREVIEW] = next.liveColorPreviewEnabled
            prefs[Keys.GRID_OVERLAY] = next.gridOverlay.name
            prefs[Keys.PEAKING_COLOR] = next.peakingColor.name
            prefs[Keys.PEAKING_SENSITIVITY] = next.peakingSensitivity.name
            prefs[Keys.SHOW_HISTOGRAM] = next.showHistogram
            prefs[Keys.SHOW_PEAKING] = next.showFocusPeaking
            prefs[Keys.SHOW_ZEBRAS] = next.showZebras
            prefs[Keys.SHOW_LEVEL] = next.showHorizonLevel
            prefs[Keys.NOISE_REDUCTION] = next.noiseReduction.name
            prefs[Keys.SHARPEN_AMOUNT] = next.sharpenAmount
            prefs[Keys.ASPECT_RATIO] = next.aspectRatio.name
        }
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
