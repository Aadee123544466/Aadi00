package com.example.camera.processing

import android.graphics.Bitmap
import android.media.Image
import com.example.camera.model.AiSceneGuidance
import com.example.camera.model.HardwareCapabilitiesInfo
import com.example.camera.model.LiveHistogramData
import com.example.camera.model.PeakingColor
import com.example.camera.model.PeakingSensitivity
import kotlin.math.abs

data class AnalysisOutput(
    val histogram: LiveHistogramData,
    val sceneGuidance: AiSceneGuidance,
    val peakingBitmap: Bitmap?,
    val zebraBitmap: Bitmap?
)

class ViewfinderAnalyzer {

    private var lastAnalyzedMs = 0L

    fun analyze(
        image: Image,
        sensorToDisplayRotation: Int,
        isFrontCamera: Boolean,
        capabilities: HardwareCapabilitiesInfo,
        computePeaking: Boolean,
        peakingColor: PeakingColor,
        peakingSensitivity: PeakingSensitivity,
        computeZebra: Boolean,
        zebraThreshold: Int = 245
    ): AnalysisOutput? {
        val now = System.currentTimeMillis()
        if (now - lastAnalyzedMs < 65L) {
            return null
        }
        lastAnalyzedMs = now

        val width = image.width
        val height = image.height
        val planes = image.planes
        if (planes.size < 3) return null

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val lumaBins = IntArray(64)
        val redBins = IntArray(64)
        val greenBins = IntArray(64)
        val blueBins = IntArray(64)

        var totalSamples = 0
        var clippedCount = 0
        var crushedCount = 0
        var sharpEdgeAccumulator = 0L

        val step = 4
        var y = 0
        while (y < height) {
            val uvRow = y shr 1
            val yRowOffset = y * yRowStride
            val uRowOffset = uvRow * uRowStride
            val vRowOffset = uvRow * vRowStride

            var x = 0
            while (x < width) {
                val yIdx = yRowOffset + x * yPixelStride
                val uvCol = x shr 1
                val uIdx = uRowOffset + uvCol * uPixelStride
                val vIdx = vRowOffset + uvCol * vPixelStride

                if (yIdx < yBuf.limit() && uIdx < uBuf.limit() && vIdx < vBuf.limit()) {
                    val yVal = yBuf.get(yIdx).toInt() and 0xFF
                    val uVal = (uBuf.get(uIdx).toInt() and 0xFF) - 128
                    val vVal = (vBuf.get(vIdx).toInt() and 0xFF) - 128

                    val r = (yVal + ((1436 * vVal) shr 10)).coerceIn(0, 255)
                    val g = (yVal - ((352 * uVal + 731 * vVal) shr 10)).coerceIn(0, 255)
                    val b = (yVal + ((1815 * uVal) shr 10)).coerceIn(0, 255)

                    lumaBins[yVal shr 2]++
                    redBins[r shr 2]++
                    greenBins[g shr 2]++
                    blueBins[b shr 2]++

                    if (yVal >= 246) clippedCount++
                    if (yVal <= 8) crushedCount++
                    if (x > step && y > step) {
                        val leftIdx = yRowOffset + (x - step) * yPixelStride
                        val topIdx = (y - step) * yRowStride + x * yPixelStride
                        if (leftIdx < yBuf.limit() && topIdx < yBuf.limit()) {
                            val d = abs(yVal - (yBuf.get(leftIdx).toInt() and 0xFF)) +
                                abs(yVal - (yBuf.get(topIdx).toInt() and 0xFF))
                            sharpEdgeAccumulator += d
                        }
                    }
                    totalSamples++
                }
                x += step
            }
            y += step
        }

        val maxPeak = maxOf(
            lumaBins.maxOrNull() ?: 1,
            redBins.maxOrNull() ?: 1,
            greenBins.maxOrNull() ?: 1,
            blueBins.maxOrNull() ?: 1,
            1
        ).toFloat()

        val lumaNorm = FloatArray(64) { i -> (lumaBins[i] / maxPeak).coerceIn(0f, 1f) }
        val redNorm = FloatArray(64) { i -> (redBins[i] / maxPeak).coerceIn(0f, 1f) }
        val greenNorm = FloatArray(64) { i -> (greenBins[i] / maxPeak).coerceIn(0f, 1f) }
        val blueNorm = FloatArray(64) { i -> (blueBins[i] / maxPeak).coerceIn(0f, 1f) }

        val denom = totalSamples.coerceAtLeast(1).toFloat()
        val avgEdge = sharpEdgeAccumulator / denom
        val sharpnessScore = ((avgEdge / 26f) * 100f).toInt().coerceIn(0, 100)
        val clippedPct = (clippedCount / denom) * 100f
        val crushedPct = (crushedCount / denom) * 100f

        val histogram = LiveHistogramData(
            luma = lumaNorm,
            red = redNorm,
            green = greenNorm,
            blue = blueNorm,
            clippedHighlightPct = clippedPct,
            crushedShadowPct = crushedPct,
            focusSharpnessScore = sharpnessScore
        )

        val sceneGuidance = OfflineAiMasterEngine.analyzeLiveYuvScene(
            lumaBins = lumaBins,
            redBins = redBins,
            greenBins = greenBins,
            blueBins = blueBins,
            totalSamples = totalSamples,
            clippedHighlightPct = clippedPct,
            crushedShadowPct = crushedPct,
            equivalent35mm = capabilities.equivalent35mm,
            evStep = capabilities.evStep,
            evRange = capabilities.evRange,
            isoRange = capabilities.isoRange,
            exposureRangeNs = capabilities.exposureTimeRangeNs
        )

        var peakingBmp: Bitmap? = null
        var zebraBmp: Bitmap? = null

        if (computePeaking || computeZebra) {
            val subStep = 3
            val subW = (width / subStep).coerceAtLeast(16)
            val subH = (height / subStep).coerceAtLeast(16)
            val lumaGrid = IntArray(subW * subH)

            for (sy in 0 until subH) {
                val srcY = (sy * subStep).coerceAtMost(height - 1)
                val rowOff = srcY * yRowStride
                for (sx in 0 until subW) {
                    val srcX = (sx * subStep).coerceAtMost(width - 1)
                    val idx = rowOff + srcX * yPixelStride
                    lumaGrid[sy * subW + sx] = if (idx < yBuf.limit()) yBuf.get(idx).toInt() and 0xFF else 0
                }
            }

            val rotated90or270 = (sensorToDisplayRotation == 90 || sensorToDisplayRotation == 270)
            val outW = if (rotated90or270) subH else subW
            val outH = if (rotated90or270) subW else subH

            val peakingPixels = if (computePeaking) IntArray(outW * outH) else null
            val zebraPixels = if (computeZebra) IntArray(outW * outH) else null
            val peakColorNoAlpha = peakingColor.argb and 0x00FFFFFF
            val peakThreshold = peakingSensitivity.threshold

            for (sy in 1 until subH - 1) {
                val rowPrev = (sy - 1) * subW
                val rowCurr = sy * subW
                val rowNext = (sy + 1) * subW

                for (sx in 1 until subW - 1) {
                    val (dx, dy) = mapToDisplayCoords(
                        sx = sx,
                        sy = sy,
                        srcW = subW,
                        srcH = subH,
                        rotation = sensorToDisplayRotation,
                        mirrorX = isFrontCamera
                    )
                    val outIdx = dy * outW + dx

                    if (peakingPixels != null) {
                        val tl = lumaGrid[rowPrev + sx - 1]
                        val tc = lumaGrid[rowPrev + sx]
                        val tr = lumaGrid[rowPrev + sx + 1]
                        val ml = lumaGrid[rowCurr + sx - 1]
                        val mc = lumaGrid[rowCurr + sx]
                        val mr = lumaGrid[rowCurr + sx + 1]
                        val bl = lumaGrid[rowNext + sx - 1]
                        val bc = lumaGrid[rowNext + sx]
                        val br = lumaGrid[rowNext + sx + 1]

                        val gx = (tr + 2 * mr + br) - (tl + 2 * ml + bl)
                        val gy = (bl + 2 * bc + br) - (tl + 2 * tc + tr)
                        val sobelMag = abs(gx) + abs(gy)
                        // Add Laplacian high-frequency confirmation for crisp optical focus peaking
                        val lap = abs(4 * mc - tc - bc - ml - mr)
                        val combined = sobelMag + lap

                        if (combined > peakThreshold) {
                            val alpha = ((combined - peakThreshold) * 2).coerceIn(130, 250)
                            peakingPixels[outIdx] = (alpha shl 24) or peakColorNoAlpha
                        }
                    }

                    if (zebraPixels != null) {
                        val lum = lumaGrid[rowCurr + sx]
                        if (lum >= zebraThreshold) {
                            val stripe = ((dx + dy) % 6) < 3
                            zebraPixels[outIdx] = if (stripe) 0xD8FF3B30.toInt() else 0x44000000
                        }
                    }
                }
            }

            if (peakingPixels != null) {
                peakingBmp = Bitmap.createBitmap(peakingPixels, outW, outH, Bitmap.Config.ARGB_8888)
            }
            if (zebraPixels != null) {
                zebraBmp = Bitmap.createBitmap(zebraPixels, outW, outH, Bitmap.Config.ARGB_8888)
            }
        }

        return AnalysisOutput(
            histogram = histogram,
            sceneGuidance = sceneGuidance,
            peakingBitmap = peakingBmp,
            zebraBitmap = zebraBmp
        )
    }

    private fun mapToDisplayCoords(
        sx: Int,
        sy: Int,
        srcW: Int,
        srcH: Int,
        rotation: Int,
        mirrorX: Boolean
    ): Pair<Int, Int> {
        val rx: Int
        val ry: Int
        val outW: Int
        when (rotation) {
            90 -> {
                rx = srcH - 1 - sy
                ry = sx
                outW = srcH
            }
            180 -> {
                rx = srcW - 1 - sx
                ry = srcH - 1 - sy
                outW = srcW
            }
            270 -> {
                rx = sy
                ry = srcW - 1 - sx
                outW = srcH
            }
            else -> {
                rx = sx
                ry = sy
                outW = srcW
            }
        }
        val finalX = if (mirrorX) (outW - 1 - rx) else rx
        return finalX to ry
    }
}
