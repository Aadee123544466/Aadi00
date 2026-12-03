package com.example.camera.processing

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.camera.model.AiProcessingMode
import com.example.camera.model.ColorProfile
import com.example.camera.model.PostProcessParams
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "ARcamAiColor"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

sealed interface AiGradeOutcome {
    data class Success(
        val params: PostProcessParams,
        val summary: String,
        val modelUsed: String
    ) : AiGradeOutcome

    data class Error(val message: String) : AiGradeOutcome
}

interface AiColorGradingRepository {
    suspend fun computeSubtleNaturalGrade(
        bitmap: Bitmap,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome
}

class HybridAiColorCoordinator(
    private val context: Context,
    private val cloudEngine: ARcamGeminiColorEngine = ARcamGeminiColorEngine()
) {
    fun isOnline(): Boolean = isDeviceOnline(context)

    companion object {
        fun isDeviceOnline(context: Context): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }

    suspend fun masterFrame(
        bitmap: Bitmap,
        mode: AiProcessingMode,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome.Success {
        return when (mode) {
            AiProcessingMode.PURE_OPTICAL -> AiGradeOutcome.Success(
                params = PostProcessParams(
                    profile = baseProfile,
                    clarity = 0.04f,
                    sharpen = baseSharpen,
                    denoise = 0.05f
                ),
                summary = "Pure Optical LUT",
                modelUsed = "Optical Pipeline"
            )
            AiProcessingMode.OFFLINE_PRO -> {
                OfflineAiMasterEngine.computeOfflineNaturalGrade(bitmap, baseProfile, baseSharpen)
            }
            AiProcessingMode.HYBRID_AUTO -> {
                if (isOnline()) {
                    when (val cloud = cloudEngine.computeSubtleNaturalGrade(bitmap, baseProfile, baseSharpen)) {
                        is AiGradeOutcome.Success -> cloud
                        is AiGradeOutcome.Error -> {
                            Log.w(TAG, "Cloud AI unavailable (${cloud.message}); using Offline Neural Engine")
                            val local = OfflineAiMasterEngine.computeOfflineNaturalGrade(
                                bitmap,
                                baseProfile,
                                baseSharpen
                            )
                            local.copy(summary = "${local.summary} (Auto Offline)")
                        }
                    }
                } else {
                    OfflineAiMasterEngine.computeOfflineNaturalGrade(bitmap, baseProfile, baseSharpen)
                }
            }
        }
    }

    suspend fun cloudOnlyMaster(
        bitmap: Bitmap,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome = cloudEngine.computeSubtleNaturalGrade(bitmap, baseProfile, baseSharpen)

    fun offlineOnlyMaster(
        bitmap: Bitmap,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome.Success =
        OfflineAiMasterEngine.computeOfflineNaturalGrade(bitmap, baseProfile, baseSharpen)
}

/**
 * Gemini Vision Natural Color Mastering engine powered by Firebase AI Logic.
 * Analyzes scene exposure, highlight roll-off, shadow depth, white balance, and skin tones
 * to generate subtle, strictly clamped optical mastering parameters that preserve true-to-life
 * medium-format photographic realism without artificial AI artifacts.
 */
class ARcamGeminiColorEngine : AiColorGradingRepository {

    private val colorGradeSchema = Schema.obj(
        properties = mapOf(
            "exposureEv" to Schema.double(
                description = "Subtle exposure offset in EV between -0.35 and 0.35"
            ),
            "contrast" to Schema.double(
                description = "Micro-contrast adjustment between -0.06 and 0.16"
            ),
            "highlights" to Schema.double(
                description = "Highlight roll-off recovery between -0.50 and 0.12 (negative recovers bright skies)"
            ),
            "shadows" to Schema.double(
                description = "Shadow detail lift between -0.08 and 0.30"
            ),
            "temperature" to Schema.double(
                description = "Subtle white balance warmth shift between -0.16 (cooler) and 0.16 (warmer)"
            ),
            "tint" to Schema.double(
                description = "Subtle green-magenta tint correction between -0.08 and 0.08"
            ),
            "vibrance" to Schema.double(
                description = "Gentle natural vibrance between 0.0 and 0.14 (never oversaturate)"
            ),
            "sharpen" to Schema.double(
                description = "Optical acutance sharpening between 0.20 and 0.44"
            ),
            "sceneNote" to Schema.string(
                description = "Concise 4 to 7 word optical grading note, e.g. 'Silky highlight roll-off & true skin'"
            )
        )
    )

    private val masterSystemInstruction: Content = content {
        text(
            """
            You are a master medium-format colorist calibrating ARcam (Hasselblad HNCS & cinema natural color science).
            Analyze the photograph's light, dynamic range, white balance cast, skin tones, foliage, and highlights.
            Your goal is strictly subtle, optically natural mastering — the image MUST look like an authentic, unedited
            DSLR/medium-format photograph, never synthetic or "AI-edited".
            Rules:
            - Protect highlights with gentle negative highlight recovery when sky, clouds, or speculars are bright.
            - Keep shadows clean with rich depth (never muddy, never over-lifted HDR).
            - Neutralize harsh artificial color casts gently while preserving golden-hour warmth and natural skin tones.
            - Keep vibrance subtle (0.02 to 0.12) and contrast refined (0.03 to 0.14).
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = colorGradeSchema
        maxOutputTokens = 4096
        temperature = 0.2f
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = masterSystemInstruction
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = masterSystemInstruction
        )
    }

    override suspend fun computeSubtleNaturalGrade(
        bitmap: Bitmap,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome {
        val analysisBitmap = downscaleForVision(bitmap, maxEdgePx = 640)
        return try {
            val prompt = content {
                image(analysisBitmap)
                text(
                    "Master this frame for profile '${baseProfile.label}' (${baseProfile.subtitle}) " +
                        "with baseline sharpen ${String.format(java.util.Locale.US, "%.2f", baseSharpen)}. " +
                        "Return subtle natural optical grading parameters in JSON."
                )
            }

            val (jsonText, modelUsed) = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return AiGradeOutcome.Error("Gemini returned an empty color profile response.")
            }

            val json = JSONObject(jsonText)
            val params = PostProcessParams(
                profile = baseProfile,
                exposureEv = json.optDouble("exposureEv", 0.04).toFloat().coerceIn(-0.35f, 0.35f),
                contrast = json.optDouble("contrast", 0.08).toFloat().coerceIn(-0.06f, 0.16f),
                highlights = json.optDouble("highlights", -0.14).toFloat().coerceIn(-0.50f, 0.12f),
                shadows = json.optDouble("shadows", 0.10).toFloat().coerceIn(-0.08f, 0.30f),
                temperature = json.optDouble("temperature", 0.0).toFloat().coerceIn(-0.16f, 0.16f),
                tint = json.optDouble("tint", 0.0).toFloat().coerceIn(-0.08f, 0.08f),
                vibrance = json.optDouble("vibrance", 0.07).toFloat().coerceIn(0f, 0.14f),
                sharpen = ((json.optDouble("sharpen", baseSharpen.toDouble()).toFloat() + baseSharpen) * 0.5f)
                    .coerceIn(0.20f, 0.44f)
            )
            val note = json.optString("sceneNote")
                .takeIf { it.isNotBlank() }
                ?: "Balanced highlights & natural medium-format tone"

            AiGradeOutcome.Success(
                params = params,
                summary = note,
                modelUsed = modelUsed
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini color grading timed out after fallback attempt", e)
            AiGradeOutcome.Error("AI color grading timed out. Check network and retry.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini color grading failed", e)
            AiGradeOutcome.Error(e.localizedMessage ?: "AI color grading failed.")
        } finally {
            if (analysisBitmap !== bitmap) {
                analysisBitmap.recycle()
            }
        }
    }

    private suspend fun runWithFallback(
        block: suspend (GenerativeModel) -> String
    ): Pair<String, String> {
        try {
            val result = withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
            return result to "gemini-4-hydrogen"
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        val fallbackResult = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
        return fallbackResult to "gemini-3.5-flash-lite"
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun downscaleForVision(source: Bitmap, maxEdgePx: Int): Bitmap {
        val w = source.width
        val h = source.height
        val maxDim = max(w, h)
        if (maxDim <= maxEdgePx) return source
        val scale = maxEdgePx.toFloat() / maxDim.toFloat()
        val dstW = (w * scale).roundToInt().coerceAtLeast(1)
        val dstH = (h * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, dstW, dstH, true)
    }
}
