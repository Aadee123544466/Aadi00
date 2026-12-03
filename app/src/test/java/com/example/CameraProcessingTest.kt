package com.example

import com.example.camera.model.CaptureFormat
import com.example.camera.model.ColorProfile
import com.example.camera.model.ExposureCalculator
import com.example.camera.model.PostProcessParams
import com.example.camera.processing.ImageProcessor
import com.example.camera.processing.OfflineAiMasterEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraProcessingTest {

    @Test
    fun `exposure calculator formats shutter speeds and computes EV offset accurately`() {
        assertEquals("1/1000", ExposureCalculator.formatShutterNs(1_000_000L))
        assertEquals("1/125", ExposureCalculator.formatShutterNs(8_000_000L))
        assertEquals("1s", ExposureCalculator.formatShutterNs(1_000_000_000L))

        val oneStopBrighter = ExposureCalculator.computeEvDifference(
            manualIso = 400,
            manualShutterNs = 8_000_000L,
            meteredIso = 200,
            meteredShutterNs = 8_000_000L
        )
        assertEquals(1.0f, oneStopBrighter, 0.05f)

        val twoStopsDarker = ExposureCalculator.computeEvDifference(
            manualIso = 100,
            manualShutterNs = 2_000_000L,
            meteredIso = 100,
            meteredShutterNs = 8_000_000L
        )
        assertEquals(-2.0f, twoStopsDarker, 0.05f)

        val eq35 = ExposureCalculator.computeEquivalent35mm(
            focalMm = 4.7f,
            sensorWidthMm = 6.4f,
            sensorHeightMm = 4.8f
        )
        assertTrue("Expected ~25mm eq, got $eq35", eq35 in 22..28)
    }

    @Test
    fun `available shutter and iso stops clamp cleanly to hardware range`() {
        val isoStops = ExposureCalculator.availableIsoStops(100, 1600)
        assertEquals(100, isoStops.first())
        assertEquals(1600, isoStops.last())

        val shutterStops = ExposureCalculator.availableShutterStops(1_000_000L, 500_000_000L)
        assertEquals(1_000_000L, shutterStops.first().nanos)
        assertEquals(500_000_000L, shutterStops.last().nanos)
    }

    @Test
    fun `offline ai yuv scene engine classifies low light and high dr scenes`() {
        val lowLuma = IntArray(64)
        val lowR = IntArray(64)
        val lowG = IntArray(64)
        val lowB = IntArray(64)
        lowLuma[5] = 800
        lowR[5] = 800
        lowG[5] = 800
        lowB[5] = 800

        val lowGuidance = OfflineAiMasterEngine.analyzeLiveYuvSceneMetrics(
            lumaBins = lowLuma,
            redBins = lowR,
            greenBins = lowG,
            blueBins = lowB,
            totalSamples = 800,
            clippedHighlightPct = 0f,
            crushedShadowPct = 40f,
            equivalent35mm = 24,
            evStep = 0.333f,
            minEv = -12,
            maxEv = 12,
            minIso = 50,
            maxIso = 3200,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L
        )
        assertEquals("Low Light", lowGuidance.sceneLabel)
        assertEquals(CaptureFormat.MFNR_BURST, lowGuidance.recommendedFormat)
        assertTrue(lowGuidance.recommendedEvSteps >= 0)

        val hdrLuma = IntArray(64)
        val hdrR = IntArray(64)
        val hdrG = IntArray(64)
        val hdrB = IntArray(64)
        hdrLuma[2] = 300
        hdrLuma[32] = 400
        hdrLuma[62] = 300
        hdrR[32] = 1000
        hdrG[32] = 1000
        hdrB[32] = 1000

        val hdrGuidance = OfflineAiMasterEngine.analyzeLiveYuvSceneMetrics(
            lumaBins = hdrLuma,
            redBins = hdrR,
            greenBins = hdrG,
            blueBins = hdrB,
            totalSamples = 1000,
            clippedHighlightPct = 5.5f,
            crushedShadowPct = 10.0f,
            equivalent35mm = 50,
            evStep = 0.333f,
            minEv = -12,
            maxEv = 12,
            minIso = 50,
            maxIso = 3200,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L
        )
        assertEquals("High-DR Scene", hdrGuidance.sceneLabel)
        assertEquals(CaptureFormat.HDR_FUSION, hdrGuidance.recommendedFormat)
        assertTrue(hdrGuidance.recommendedEvSteps < 0)
    }

    @Test
    fun `offline ai natural grade produces subtle natural bounded parameters`() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val argb = when {
                y < 20 -> (0xFF shl 24) or (245 shl 16) or (244 shl 8) or 240 // highlight sky
                y < 44 -> (0xFF shl 24) or (210 shl 16) or (152 shl 8) or 118 // warm skin tone
                else -> (0xFF shl 24) or (22 shl 16) or (26 shl 8) or 28       // shadow ground
            }
            for (x in 0 until w) {
                pixels[y * w + x] = argb
            }
        }

        val outcome = OfflineAiMasterEngine.computeOfflineNaturalGradeFromPixels(
            pixels = pixels,
            w = w,
            h = h,
            baseProfile = ColorProfile.HNCS_NATURAL,
            baseSharpen = 0.30f
        )

        assertEquals("ARcam Neural Engine (Offline)", outcome.modelUsed)
        assertTrue("Expected negative highlight recovery, got ${outcome.params.highlights}", outcome.params.highlights < 0f)
        assertTrue("Expected gentle shadow lift, got ${outcome.params.shadows}", outcome.params.shadows in 0.02f..0.26f)
        assertTrue("Expected natural bounded vibrance, got ${outcome.params.vibrance}", outcome.params.vibrance in 0f..0.14f)
        assertTrue("Expected bounded exposure EV, got ${outcome.params.exposureEv}", outcome.params.exposureEv in -0.26f..0.28f)

        val graded = ImageProcessor.applyProStudioEditsToPixels(pixels.copyOf(), w, h, outcome.params)
        assertEquals(w * h, graded.size)
    }

    @Test
    fun `image processor monochrome preserves equal rgb channels`() {
        val w = 24
        val h = 24
        val warmColor = (0xFF shl 24) or (180 shl 16) or (90 shl 8) or 45
        val pixels = IntArray(w * h) { warmColor }

        ImageProcessor.applyProStudioEditsToPixels(
            pixels = pixels,
            w = w,
            h = h,
            params = PostProcessParams(
                profile = ColorProfile.LEICA_MONOCHROME,
                clarity = 0.1f,
                sharpen = 0.25f,
                denoise = 0.1f
            )
        )
        val center = pixels[12 * w + 12]
        val r = (center shr 16) and 0xFF
        val g = (center shr 8) and 0xFF
        val b = center and 0xFF
        assertEquals(r, g)
        assertEquals(g, b)
    }
}
