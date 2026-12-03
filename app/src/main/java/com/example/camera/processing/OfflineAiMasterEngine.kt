package com.example.camera.processing

import android.graphics.Bitmap
import android.util.Range
import com.example.camera.model.AiSceneGuidance
import com.example.camera.model.CaptureFormat
import com.example.camera.model.ColorProfile
import com.example.camera.model.PostProcessParams
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% On-Device Offline AI Engine for ARcam.
 * Performs Zone System photometric analysis, chromatic cast estimation, skin-tone protection,
 * noise floor estimation, and anti-handshake shutter/ISO/EV light management with zero network.
 */
object OfflineAiMasterEngine {

    fun analyzeLiveYuvScene(
        lumaBins: IntArray,
        redBins: IntArray,
        greenBins: IntArray,
        blueBins: IntArray,
        totalSamples: Int,
        clippedHighlightPct: Float,
        crushedShadowPct: Float,
        equivalent35mm: Int,
        evStep: Float,
        evRange: Range<Int>,
        isoRange: Range<Int>,
        exposureRangeNs: Range<Long>
    ): AiSceneGuidance = analyzeLiveYuvSceneMetrics(
        lumaBins = lumaBins,
        redBins = redBins,
        greenBins = greenBins,
        blueBins = blueBins,
        totalSamples = totalSamples,
        clippedHighlightPct = clippedHighlightPct,
        crushedShadowPct = crushedShadowPct,
        equivalent35mm = equivalent35mm,
        evStep = evStep,
        minEv = evRange.lower,
        maxEv = evRange.upper,
        minIso = isoRange.lower,
        maxIso = isoRange.upper,
        minExposureNs = exposureRangeNs.lower,
        maxExposureNs = exposureRangeNs.upper
    )

    fun analyzeLiveYuvSceneMetrics(
        lumaBins: IntArray,
        redBins: IntArray,
        greenBins: IntArray,
        blueBins: IntArray,
        totalSamples: Int,
        clippedHighlightPct: Float,
        crushedShadowPct: Float,
        equivalent35mm: Int,
        evStep: Float,
        minEv: Int,
        maxEv: Int,
        minIso: Int,
        maxIso: Int,
        minExposureNs: Long,
        maxExposureNs: Long
    ): AiSceneGuidance {
        val denom = totalSamples.coerceAtLeast(1).toFloat()
        var weightedSum = 0f
        var rWeighted = 0f
        var bWeighted = 0f
        var p02Bin = 0
        var p98Bin = 63
        var cumulative = 0
        var foundP02 = false

        for (i in 0 until 64) {
            val lCount = lumaBins[i]
            val binCenter = (i + 0.5f) / 64f
            weightedSum += lCount * binCenter
            rWeighted += redBins[i] * binCenter
            bWeighted += blueBins[i] * binCenter
            cumulative += lCount
            val frac = cumulative / denom
            if (!foundP02 && frac >= 0.02f) {
                p02Bin = i
                foundP02 = true
            }
            if (frac >= 0.98f) {
                p98Bin = i
                break
            }
        }

        val meanLuma = (weightedSum / denom).coerceIn(0f, 1f)
        val drSpread = ((p98Bin - p02Bin) / 63f).coerceIn(0f, 1f)
        val warmthRatio = ((rWeighted - bWeighted) / denom).coerceIn(-0.4f, 0.4f)

        // Anti-handshake shutter rule: 1 / (2 * eq35mm) seconds minimum safe handheld speed
        val safeHandheldNs = (1_000_000_000L / (equivalent35mm * 2L).coerceAtLeast(30L))
            .coerceIn(minExposureNs, maxExposureNs)

        val recommendedEvFloat = when {
            clippedHighlightPct > 5.0f -> -0.66f
            clippedHighlightPct > 2.2f -> -0.33f
            meanLuma < 0.20f && crushedShadowPct > 18f -> 0.33f
            else -> 0f
        }
        val evSteps = (recommendedEvFloat / evStep.coerceAtLeast(0.1f)).roundToInt()
            .coerceIn(minEv, maxEv)

        val recommendedShutterNs: Long
        val recommendedIso: Int
        val recommendedFormat: CaptureFormat?
        val sceneLabel: String
        val suggestionText: String?

        when {
            meanLuma < 0.22f -> {
                sceneLabel = "Low Light"
                recommendedShutterNs = (safeHandheldNs * 2L).coerceAtMost(33_333_333L)
                    .coerceIn(minExposureNs, maxExposureNs)
                recommendedIso = 800.coerceIn(minIso, maxIso)
                recommendedFormat = CaptureFormat.MFNR_BURST
                suggestionText = "Low light · MFNR Burst recommended"
            }
            clippedHighlightPct > 3.5f && crushedShadowPct > 6.5f -> {
                sceneLabel = "High-DR Scene"
                recommendedShutterNs = (safeHandheldNs / 2L).coerceIn(minExposureNs, maxExposureNs)
                recommendedIso = 100.coerceIn(minIso, maxIso)
                recommendedFormat = CaptureFormat.HDR_FUSION
                suggestionText = "High contrast · HDR+ 3-EV recommended"
            }
            clippedHighlightPct > 3.0f -> {
                sceneLabel = "Bright Highlight"
                recommendedShutterNs = 1_000_000L.coerceIn(minExposureNs, maxExposureNs)
                recommendedIso = minIso.coerceAtLeast(50).coerceAtMost(maxIso)
                recommendedFormat = null
                suggestionText = "Protecting bright highlights (-0.3 EV)"
            }
            warmthRatio > 0.08f -> {
                sceneLabel = "Golden Warmth"
                recommendedShutterNs = safeHandheldNs
                recommendedIso = 100.coerceIn(minIso, maxIso)
                recommendedFormat = null
                suggestionText = null
            }
            warmthRatio < -0.07f -> {
                sceneLabel = "Cool Shade"
                recommendedShutterNs = safeHandheldNs
                recommendedIso = 200.coerceIn(minIso, maxIso)
                recommendedFormat = null
                suggestionText = null
            }
            else -> {
                sceneLabel = if (drSpread > 0.72f) "Wide Dynamic" else "Balanced Light"
                recommendedShutterNs = safeHandheldNs
                recommendedIso = 100.coerceIn(minIso, maxIso)
                recommendedFormat = null
                suggestionText = null
            }
        }

        return AiSceneGuidance(
            sceneLabel = sceneLabel,
            meanLuma = meanLuma,
            dynamicRangeSpread = drSpread,
            recommendedShutterNs = recommendedShutterNs,
            recommendedIso = recommendedIso,
            recommendedEvSteps = evSteps,
            recommendedFormat = recommendedFormat,
            suggestionText = suggestionText
        )
    }

    fun computeOfflineNaturalGrade(
        bitmap: Bitmap,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome.Success {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return computeOfflineNaturalGradeFromPixels(pixels, w, h, baseProfile, baseSharpen)
    }

    fun computeOfflineNaturalGradeFromPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        baseProfile: ColorProfile,
        baseSharpen: Float
    ): AiGradeOutcome.Success {
        val count = (w * h).coerceAtMost(pixels.size)

        val lumaHist = IntArray(256)
        val step = max(1, count / 45_000)

        var sampleCount = 0
        var sumLuma = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var skinCount = 0
        var clippedHighCount = 0
        var crushedLowCount = 0
        var satAccumulator = 0.0
        var flatNoiseAccumulator = 0.0
        var flatPatchCount = 0

        var i = 0
        while (i < count) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val lum = ((r * 77 + g * 150 + b * 29) shr 8).coerceIn(0, 255)

            lumaHist[lum]++
            sumLuma += lum
            sumR += r
            sumG += g
            sumB += b

            if (lum >= 225) clippedHighCount++
            if (lum <= 32) crushedLowCount++

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            if (maxC > 0) {
                satAccumulator += (maxC - minC).toDouble() / maxC.toDouble()
            }
            if (r > g && g > b && (r - b) > 18 && (r - g) in 8..78) {
                skinCount++
            }

            // Estimate flat-region sensor noise from adjacent pixel delta where gradient is modest
            if (i + 1 < count) {
                val pNext = pixels[i + 1]
                val nr = (pNext shr 16) and 0xFF
                val ng = (pNext shr 8) and 0xFF
                val nb = pNext and 0xFF
                val diff = abs(r - nr) + abs(g - ng) + abs(b - nb)
                if (diff in 3..28) {
                    flatNoiseAccumulator += diff
                    flatPatchCount++
                }
            }

            sampleCount++
            i += step
        }

        val denom = sampleCount.coerceAtLeast(1).toFloat()
        val meanLuma = ((sumLuma / denom) / 255.0).toFloat().coerceIn(0f, 1f)
        val highFrac = clippedHighCount / denom
        val shadowFrac = crushedLowCount / denom
        val skinFrac = skinCount / denom
        val meanSat = (satAccumulator / denom).toFloat()
        val estNoise = if (flatPatchCount > 20) {
            ((flatNoiseAccumulator / flatPatchCount) / 28.0).toFloat().coerceIn(0f, 1f)
        } else 0.15f

        var p05 = 0
        var p50 = 128
        var p95 = 255
        var acc = 0
        var got05 = false
        var got50 = false
        for (bin in 0..255) {
            acc += lumaHist[bin]
            val f = acc / denom
            if (!got05 && f >= 0.05f) {
                p05 = bin
                got05 = true
            }
            if (!got50 && f >= 0.50f) {
                p50 = bin
                got50 = true
            }
            if (f >= 0.95f) {
                p95 = bin
                break
            }
        }

        val drNorm = ((p95 - p05) / 255f).coerceIn(0.1f, 1f)
        val medianNorm = p50 / 255f

        // 1. Subtle exposure centering toward Zone V (0.46)
        val exposureEv = ((0.46f - medianNorm) * 0.52f).coerceIn(-0.26f, 0.28f)

        // 2. Silky highlight recovery proportional to highlight density
        val highlights = when {
            highFrac > 0.14f || p95 > 242 -> -0.38f
            highFrac > 0.06f || p95 > 226 -> -0.24f
            highFrac > 0.02f -> -0.14f
            else -> -0.06f
        }

        // 3. Clean shadow lift without lifting noise floor excessively
        val noisePenalty = (estNoise * 0.45f).coerceIn(0f, 0.12f)
        val shadows = ((shadowFrac * 0.85f + (1f - meanLuma) * 0.10f) - noisePenalty)
            .coerceIn(0.02f, 0.26f)

        // 4. Micro-contrast & clarity calibrated to dynamic range
        val contrast = if (drNorm < 0.55f) 0.12f else if (drNorm < 0.78f) 0.08f else 0.04f
        val clarity = if (skinFrac > 0.22f) 0.05f else 0.11f

        // 5. Gentle color-cast damping (30% neutralization so natural warmth/mood survives)
        val avgR = (sumR / denom).toFloat().coerceAtLeast(1f)
        val avgG = (sumG / denom).toFloat().coerceAtLeast(1f)
        val avgB = (sumB / denom).toFloat().coerceAtLeast(1f)
        val avgGrey = (avgR + avgG + avgB) / 3f
        val tempBias = ((avgB - avgR) / avgGrey * 0.22f).coerceIn(-0.11f, 0.11f)
        val tintBias = ((avgGrey - avgG) / avgGrey * 0.24f).coerceIn(-0.06f, 0.06f)

        // 6. Skin-safe natural vibrance
        val vibrance = when {
            baseProfile == ColorProfile.LEICA_MONOCHROME -> 0f
            skinFrac > 0.20f -> 0.04f
            meanSat < 0.24f -> 0.11f
            else -> 0.06f
        }

        // 7. Adaptive denoise & optical acutance sharpen
        val denoise = (0.08f + estNoise * 0.24f).coerceIn(0.08f, 0.30f)
        val sharpen = (baseSharpen * (1f - estNoise * 0.30f)).coerceIn(0.20f, 0.42f)

        val note = when {
            highFrac > 0.08f && shadowFrac > 0.12f -> "Offline AI · Highlight roll-off & shadow detail"
            skinFrac > 0.18f -> "Offline AI · True natural skin & clean tone"
            meanLuma < 0.25f -> "Offline AI · Clean low-light denoise & depth"
            else -> "Offline AI · Medium-format Zone V balance"
        }

        return AiGradeOutcome.Success(
            params = PostProcessParams(
                profile = baseProfile,
                exposureEv = exposureEv,
                contrast = contrast,
                highlights = highlights,
                shadows = shadows,
                clarity = clarity,
                temperature = tempBias,
                tint = tintBias,
                vibrance = vibrance,
                sharpen = sharpen,
                denoise = denoise
            ),
            summary = note,
            modelUsed = "ARcam Neural Engine (Offline)"
        )
    }
}
