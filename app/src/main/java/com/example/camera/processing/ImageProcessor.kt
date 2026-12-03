package com.example.camera.processing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import com.example.camera.model.ColorProfile
import com.example.camera.model.LiveHistogramData
import com.example.camera.model.PostProcessParams
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object ImageProcessor {

    fun decodeOrientedBitmap(jpegBytes: ByteArray, orientationDegrees: Int, maxEdgePx: Int = 4096): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
        var sampleSize = 1
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        while (maxDim / sampleSize > maxEdgePx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts) ?: return null
        if (orientationDegrees == 0) return raw
        val matrix = Matrix().apply { postRotate(orientationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    fun fuseMultiFrameMfnr(
        frames: List<Bitmap>,
        profile: ColorProfile,
        sharpenAmount: Float
    ): Bitmap {
        require(frames.isNotEmpty())
        val ref = frames.first()
        val w = ref.width
        val h = ref.height
        val count = w * h

        val refPixels = IntArray(count)
        ref.getPixels(refPixels, 0, w, 0, 0, w, h)

        if (frames.size == 1) {
            return applyProStudioEdits(
                ref,
                PostProcessParams(profile = profile, sharpen = sharpenAmount)
            )
        }

        val accR = FloatArray(count)
        val accG = FloatArray(count)
        val accB = FloatArray(count)
        val accW = FloatArray(count)

        for (i in 0 until count) {
            val p = refPixels[i]
            accR[i] = ((p shr 16) and 0xFF).toFloat()
            accG[i] = ((p shr 8) and 0xFF).toFloat()
            accB[i] = (p and 0xFF).toFloat()
            accW[i] = 1.0f
        }

        val refLuma = extractLumaGrid(refPixels, w, h, step = 4)
        val subW = w / 4
        val subH = h / 4

        val framePixels = IntArray(count)
        for (fIdx in 1 until frames.size) {
            val frame = frames[fIdx]
            if (frame.width != w || frame.height != h) continue
            frame.getPixels(framePixels, 0, w, 0, 0, w, h)

            val curLuma = extractLumaGrid(framePixels, w, h, step = 4)
            val (dxSub, dySub) = findBestTranslationOffset(refLuma, curLuma, subW, subH, maxShift = 6)
            val dx = dxSub * 4
            val dy = dySub * 4

            for (y in 0 until h) {
                val srcY = (y + dy).coerceIn(0, h - 1)
                val dstRow = y * w
                val srcRow = srcY * w
                for (x in 0 until w) {
                    val srcX = (x + dx).coerceIn(0, w - 1)
                    val pRef = refPixels[dstRow + x]
                    val pCur = framePixels[srcRow + srcX]

                    val rr = (pRef shr 16) and 0xFF
                    val rg = (pRef shr 8) and 0xFF
                    val rb = pRef and 0xFF

                    val cr = (pCur shr 16) and 0xFF
                    val cg = (pCur shr 8) and 0xFF
                    val cb = pCur and 0xFF

                    val diff = (abs(rr - cr) + abs(rg - cg) + abs(rb - cb)) / 3f
                    val weight = when {
                        diff < 12f -> 1.0f
                        diff < 36f -> 1.0f - (diff - 12f) / 28f
                        else -> 0.05f
                    }

                    val idx = dstRow + x
                    accR[idx] += cr * weight
                    accG[idx] += cg * weight
                    accB[idx] += cb * weight
                    accW[idx] += weight
                }
            }
        }

        val merged = IntArray(count)
        for (i in 0 until count) {
            val invW = 1f / accW[i]
            val r = (accR[i] * invW).roundToInt().coerceIn(0, 255)
            val g = (accG[i] * invW).roundToInt().coerceIn(0, 255)
            val b = (accB[i] * invW).roundToInt().coerceIn(0, 255)
            merged[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val stackedBmp = Bitmap.createBitmap(merged, w, h, Bitmap.Config.ARGB_8888)
        val finished = applyProStudioEdits(
            stackedBmp,
            PostProcessParams(
                profile = profile,
                contrast = 0.05f,
                sharpen = sharpenAmount
            )
        )
        if (finished !== stackedBmp) stackedBmp.recycle()
        return finished
    }

    fun fuseExposureBracketHdr(
        under: Bitmap,
        normal: Bitmap,
        over: Bitmap,
        profile: ColorProfile,
        sharpenAmount: Float
    ): Bitmap {
        val w = normal.width
        val h = normal.height
        val count = w * h

        val normPixels = IntArray(count)
        val underPixels = IntArray(count)
        val overPixels = IntArray(count)
        normal.getPixels(normPixels, 0, w, 0, 0, w, h)
        if (under.width == w && under.height == h) {
            under.getPixels(underPixels, 0, w, 0, 0, w, h)
        } else {
            System.arraycopy(normPixels, 0, underPixels, 0, count)
        }
        if (over.width == w && over.height == h) {
            over.getPixels(overPixels, 0, w, 0, 0, w, h)
        } else {
            System.arraycopy(normPixels, 0, overPixels, 0, count)
        }

        val normLumaSub = extractLumaGrid(normPixels, w, h, step = 4)
        val underLumaSub = extractLumaGrid(underPixels, w, h, step = 4)
        val overLumaSub = extractLumaGrid(overPixels, w, h, step = 4)
        val subW = w / 4
        val subH = h / 4

        val (uDxSub, uDySub) = findBestTranslationOffset(normLumaSub, underLumaSub, subW, subH, 6)
        val (oDxSub, oDySub) = findBestTranslationOffset(normLumaSub, overLumaSub, subW, subH, 6)
        val uDx = uDxSub * 4
        val uDy = uDySub * 4
        val oDx = oDxSub * 4
        val oDy = oDySub * 4

        val exposedLut = FloatArray(256) { v ->
            val x = v / 255f - 0.5f
            exp(-(x * x) / (2f * 0.22f * 0.22f)) + 0.001f
        }

        val outPixels = IntArray(count)

        for (y in 0 until h) {
            val row = y * w
            val uRow = (y + uDy).coerceIn(0, h - 1) * w
            val oRow = (y + oDy).coerceIn(0, h - 1) * w

            for (x in 0 until w) {
                val pN = normPixels[row + x]
                val pU = underPixels[uRow + (x + uDx).coerceIn(0, w - 1)]
                val pO = overPixels[oRow + (x + oDx).coerceIn(0, w - 1)]

                val rN = (pN shr 16) and 0xFF
                val gN = (pN shr 8) and 0xFF
                val bN = pN and 0xFF

                val rU = (pU shr 16) and 0xFF
                val gU = (pU shr 8) and 0xFF
                val bU = pU and 0xFF

                val rO = (pO shr 16) and 0xFF
                val gO = (pO shr 8) and 0xFF
                val bO = pO and 0xFF

                val wN = exposedLut[(rN * 77 + gN * 150 + bN * 29) shr 8] *
                    (1f + (max(rN, max(gN, bN)) - min(rN, min(gN, bN))) / 255f)
                val wU = exposedLut[(rU * 77 + gU * 150 + bU * 29) shr 8] *
                    (1f + (max(rU, max(gU, bU)) - min(rU, min(gU, bU))) / 255f)
                val wO = exposedLut[(rO * 77 + gO * 150 + bO * 29) shr 8] *
                    (1f + (max(rO, max(gO, bO)) - min(rO, min(gO, bO))) / 255f)

                val sumW = wN + wU + wO
                val rF = ((rN * wN + rU * wU + rO * wO) / sumW).roundToInt().coerceIn(0, 255)
                val gF = ((gN * wN + gU * wU + gO * wO) / sumW).roundToInt().coerceIn(0, 255)
                val bF = ((bN * wN + bU * wU + bO * wO) / sumW).roundToInt().coerceIn(0, 255)

                outPixels[row + x] = (0xFF shl 24) or (rF shl 16) or (gF shl 8) or bF
            }
        }

        val fused = Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
        val finished = applyProStudioEdits(
            fused,
            PostProcessParams(
                profile = profile,
                contrast = 0.08f,
                vibrance = 0.08f,
                sharpen = sharpenAmount
            )
        )
        if (finished !== fused) fused.recycle()
        return finished
    }

    /**
     * Builds a GPU-accelerated ColorMatrix for real-time Viewfinder RenderEffect preview
     * matching ARcam's optical ColorProfiles and custom White Balance Kelvin/Tint.
     */
    fun buildViewfinderColorMatrix(
        profile: ColorProfile,
        kelvin: Int,
        wbTint: Float,
        isCustomWb: Boolean
    ): android.graphics.ColorMatrix {
        val cm = android.graphics.ColorMatrix()
        when (profile) {
            ColorProfile.HNCS_NATURAL -> {
                cm.setSaturation(1.04f)
            }
            ColorProfile.X2D_MEDIUM -> {
                val c = 1.07f
                val t = (1f - c) * 128f
                cm.set(
                    floatArrayOf(
                        c * 1.01f, 0f, 0f, 0f, t + 1f,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c * 0.99f, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            ColorProfile.BLACKMAGIC_FILM -> {
                val sat = android.graphics.ColorMatrix().apply { setSaturation(0.91f) }
                val lift = android.graphics.ColorMatrix(
                    floatArrayOf(
                        0.96f, 0f, 0f, 0f, 8f,
                        0f, 0.96f, 0f, 0f, 8f,
                        0f, 0f, 0.98f, 0f, 10f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(sat)
                cm.postConcat(lift)
            }
            ColorProfile.LEICA_CHROME -> {
                val sat = android.graphics.ColorMatrix().apply { setSaturation(1.12f) }
                val c = 1.10f
                val t = (1f - c) * 128f
                val contrast = android.graphics.ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(sat)
                cm.postConcat(contrast)
            }
            ColorProfile.PORTRA_400 -> {
                val warm = android.graphics.ColorMatrix(
                    floatArrayOf(
                        1.04f, 0f, 0f, 0f, 4f,
                        0f, 1.01f, 0f, 0f, 2f,
                        0f, 0f, 0.95f, 0f, 5f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(warm)
            }
            ColorProfile.LEICA_MONOCHROME -> {
                cm.set(
                    floatArrayOf(
                        0.38f, 0.52f, 0.10f, 0f, -6f,
                        0.38f, 0.52f, 0.10f, 0f, -6f,
                        0.38f, 0.52f, 0.10f, 0f, -6f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
        }
        if (isCustomWb) {
            val tempNorm = ((kelvin - 5500f) / 3500f).coerceIn(-1f, 1f) * 14f
            val tintShift = wbTint.coerceIn(-0.5f, 0.5f) * 18f
            val wbMat = android.graphics.ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, tempNorm - tintShift * 0.4f,
                    0f, 1f, 0f, 0f, tintShift,
                    0f, 0f, 1f, 0f, -tempNorm - tintShift * 0.4f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(wbMat)
        }
        return cm
    }

    /**
     * ARcam Medium-Format Natural Color Science, Edge-Aware Denoise, Clarity & Acutance pipeline.
     * Designed for silky highlight roll-off, clean organic skin tones, and zero artificial AI artifacts.
     */
    fun applyProStudioEdits(source: Bitmap, params: PostProcessParams): Bitmap {
        val w = source.width
        val h = source.height
        val count = w * h
        val pixels = IntArray(count)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        applyProStudioEditsToPixels(pixels, w, h, params)
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun applyProStudioEditsToPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        params: PostProcessParams
    ): IntArray {
        val count = (w * h).coerceAtMost(pixels.size)

        // Stage 1: Fast edge-preserving luma/chroma denoise in flat areas before tone grading
        if (params.denoise > 0.02f && w > 4 && h > 4) {
            val blend = params.denoise.coerceIn(0f, 0.45f)
            val edgeCutoff = (18 + params.denoise * 32f).roundToInt()
            val srcCopy = pixels.copyOf()
            for (y in 1 until h - 1) {
                val rPrev = (y - 1) * w
                val rCurr = y * w
                val rNext = (y + 1) * w
                for (x in 1 until w - 1) {
                    val idx = rCurr + x
                    val c = srcCopy[idx]
                    val cr = (c shr 16) and 0xFF
                    val cg = (c shr 8) and 0xFF
                    val cb = c and 0xFF

                    val n = srcCopy[rPrev + x]
                    val s = srcCopy[rNext + x]
                    val e = srcCopy[rCurr + x + 1]
                    val wPx = srcCopy[rCurr + x - 1]

                    val avgR = (((n shr 16) and 0xFF) + ((s shr 16) and 0xFF) + ((e shr 16) and 0xFF) + ((wPx shr 16) and 0xFF)) shr 2
                    val avgG = (((n shr 8) and 0xFF) + ((s shr 8) and 0xFF) + ((e shr 8) and 0xFF) + ((wPx shr 8) and 0xFF)) shr 2
                    val avgB = ((n and 0xFF) + (s and 0xFF) + (e and 0xFF) + (wPx and 0xFF)) shr 2

                    val diff = abs(cr - avgR) + abs(cg - avgG) + abs(cb - avgB)
                    if (diff < edgeCutoff) {
                        val invB = 1f - blend
                        val nr = (cr * invB + avgR * blend).roundToInt().coerceIn(0, 255)
                        val ng = (cg * invB + avgG * blend).roundToInt().coerceIn(0, 255)
                        val nb = (cb * invB + avgB * blend).roundToInt().coerceIn(0, 255)
                        pixels[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                    }
                }
            }
        }

        val evGain = 2.0f.pow(params.exposureEv)
        val contrastFactor = 1f + params.contrast * 0.62f
        val tempShift = params.temperature * 26f
        val tintShift = params.tint * 18f
        val vibranceAmt = params.vibrance
        val highlightsAmt = params.highlights
        val shadowsAmt = params.shadows

        val lut = FloatArray(256) { i ->
            var v = (i / 255f) * evGain
            if (shadowsAmt != 0f && v < 0.5f) {
                val shadowMask = (1f - v * 2f).pow(1.6f)
                v += shadowsAmt * 0.28f * shadowMask
            }
            if (highlightsAmt != 0f && v > 0.45f) {
                val hlMask = ((v - 0.45f) / 0.55f).coerceIn(0f, 1.5f)
                v += highlightsAmt * 0.25f * hlMask
            }
            v = (v - 0.5f) * contrastFactor + 0.5f
            // Medium-format gentle shoulder roll-off above 0.82 to preserve silky sky & highlight detail
            if (v > 0.82f) {
                v = 0.82f + (v - 0.82f) / (1f + (v - 0.82f) * 3.1f)
            }
            (v * 255f).coerceIn(0f, 255f)
        }

        for (i in 0 until count) {
            val p = pixels[i]
            var r = lut[(p shr 16) and 0xFF] + tempShift - tintShift * 0.5f
            var g = lut[(p shr 8) and 0xFF] + tintShift
            var b = lut[p and 0xFF] - tempShift - tintShift * 0.5f

            r = r.coerceIn(0f, 255f)
            g = g.coerceIn(0f, 255f)
            b = b.coerceIn(0f, 255f)

            when (params.profile) {
                ColorProfile.HNCS_NATURAL -> {
                    // Hasselblad Natural Color Solution style: true-to-life skin, refined emerald greens, silky blues
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val sat = if (maxC > 0f) (maxC - minC) / maxC else 0f
                    val isSkinTone = r > g && g > b && (r - b) > 18f && (r - g) in 8f..75f
                    if (g > r && g > b) {
                        // Tame neon foliage greens slightly toward rich pine emerald
                        r *= 0.985f
                        b += (g - b) * 0.045f
                    } else if (b > r && b > g) {
                        // Deepen sky blues smoothly without cyan shift
                        g *= 0.992f
                    }
                    val avg = (r + g + b) / 3f
                    val boostScale = if (isSkinTone) 0.025f else 0.065f
                    val gentleBoost = 1f + boostScale * (1f - sat)
                    r = avg + (r - avg) * gentleBoost
                    g = avg + (g - avg) * gentleBoost
                    b = avg + (b - avg) * gentleBoost
                }
                ColorProfile.X2D_MEDIUM -> {
                    // Rich medium-format midtone depth & crisp clean whites
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val lift = if (lum < 75f) (75f - lum) * 0.05f else 0f
                    r = (r + lift) * 1.015f
                    g = (g + lift) * 1.005f
                    b = (b + lift) * 0.995f
                }
                ColorProfile.BLACKMAGIC_FILM -> {
                    // Cinema film latitude: lifted shadow toe + clean neutral roll-off
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val toe = (1f - (lum / 255f)).pow(2.4f) * 8f
                    val avg = (r + g + b) / 3f
                    r = avg + (r - avg) * 0.93f + toe
                    g = avg + (g - avg) * 0.94f + toe
                    b = avg + (b - avg) * 0.96f + toe * 1.15f
                }
                ColorProfile.LEICA_CHROME -> {
                    // Classic editorial punch & deep clean blacks
                    val avg = (r + g + b) / 3f
                    r = avg + (r - avg) * 1.14f
                    g = avg + (g - avg) * 1.12f
                    b = avg + (b - avg) * 1.10f
                }
                ColorProfile.PORTRA_400 -> {
                    r = r * 1.035f + 3.5f
                    g = g * 1.01f + 1.5f
                    b = b * 0.95f + 4.5f
                }
                ColorProfile.LEICA_MONOCHROME -> {
                    val bw = (0.38f * r + 0.52f * g + 0.10f * b).coerceIn(0f, 255f)
                    val sCurve = ((bw / 255f - 0.5f) * 1.16f + 0.5f) * 255f
                    r = sCurve
                    g = sCurve
                    b = sCurve
                }
            }

            if (vibranceAmt != 0f && params.profile != ColorProfile.LEICA_MONOCHROME) {
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val sat = if (maxC > 0f) (maxC - minC) / maxC else 0f
                val isSkinTone = r > g && g > b && (r - b) > 18f && (r - g) in 8f..75f
                val skinGuard = if (isSkinTone && vibranceAmt > 0f) 0.45f else 1.0f
                val boost = 1f + vibranceAmt * skinGuard * (1f - sat)
                val avg = (r + g + b) / 3f
                r = avg + (r - avg) * boost
                g = avg + (g - avg) * boost
                b = avg + (b - avg) * boost
            }

            pixels[i] = (0xFF shl 24) or
                (r.roundToInt().coerceIn(0, 255) shl 16) or
                (g.roundToInt().coerceIn(0, 255) shl 8) or
                b.roundToInt().coerceIn(0, 255)
        }

        // Stage 3: Medium-format Clarity (wide-radius micro-contrast) + Edge-Aware Unsharp Mask Acutance
        if ((params.sharpen > 0.02f || abs(params.clarity) > 0.02f) && w > 6 && h > 6) {
            val sharpStrength = params.sharpen * 1.22f
            val clarityStrength = params.clarity * 0.48f
            val copy = pixels.copyOf()
            val noiseThreshold = 7

            for (y in 2 until h - 2) {
                val rowPrev = (y - 1) * w
                val rowCurr = y * w
                val rowNext = (y + 1) * w
                val rowTop2 = (y - 2) * w
                val rowBot2 = (y + 2) * w
                for (x in 2 until w - 2) {
                    val idx = rowCurr + x
                    val c = copy[idx]
                    val cr = (c shr 16) and 0xFF
                    val cg = (c shr 8) and 0xFF
                    val cb = c and 0xFF

                    val n = copy[rowPrev + x]
                    val s = copy[rowNext + x]
                    val e = copy[rowCurr + x + 1]
                    val wPx = copy[rowCurr + x - 1]

                    val avgR = (((n shr 16) and 0xFF) + ((s shr 16) and 0xFF) + ((e shr 16) and 0xFF) + ((wPx shr 16) and 0xFF)) shr 2
                    val avgG = (((n shr 8) and 0xFF) + ((s shr 8) and 0xFF) + ((e shr 8) and 0xFF) + ((wPx shr 8) and 0xFF)) shr 2
                    val avgB = ((n and 0xFF) + (s and 0xFF) + (e and 0xFF) + (wPx and 0xFF)) shr 2

                    val dR = cr - avgR
                    val dG = cg - avgG
                    val dB = cb - avgB

                    var outR = cr.toFloat()
                    var outG = cg.toFloat()
                    var outB = cb.toFloat()

                    if (abs(clarityStrength) > 0.01f) {
                        val n2 = copy[rowTop2 + x]
                        val s2 = copy[rowBot2 + x]
                        val e2 = copy[rowCurr + x + 2]
                        val w2 = copy[rowCurr + x - 2]
                        val wideLuma = (
                            (((n2 shr 8) and 0xFF) + ((s2 shr 8) and 0xFF) + ((e2 shr 8) and 0xFF) + ((w2 shr 8) and 0xFF)) shr 2
                            )
                        val clarityDelta = ((cg - wideLuma) * clarityStrength).coerceIn(-16f, 16f)
                        outR += clarityDelta
                        outG += clarityDelta
                        outB += clarityDelta
                    }

                    if (sharpStrength > 0.02f && abs(dG) > noiseThreshold) {
                        // Gentle halo clamp at +/- 26 levels for medium-format optical acutance
                        outR += (dR * sharpStrength).coerceIn(-26f, 26f)
                        outG += (dG * sharpStrength).coerceIn(-26f, 26f)
                        outB += (dB * sharpStrength).coerceIn(-26f, 26f)
                    }

                    pixels[idx] = (0xFF shl 24) or
                        (outR.roundToInt().coerceIn(0, 255) shl 16) or
                        (outG.roundToInt().coerceIn(0, 255) shl 8) or
                        outB.roundToInt().coerceIn(0, 255)
                }
            }
        }

        return pixels
    }

    fun computeHistogram(bitmap: Bitmap): LiveHistogramData {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val lumaBins = IntArray(64)
        val redBins = IntArray(64)
        val greenBins = IntArray(64)
        val blueBins = IntArray(64)

        var clipped = 0
        var crushed = 0
        var samples = 0
        val step = max(1, (w * h) / 40_000)

        var i = 0
        while (i < pixels.size) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val lum = (r * 77 + g * 150 + b * 29) shr 8

            lumaBins[lum shr 2]++
            redBins[r shr 2]++
            greenBins[g shr 2]++
            blueBins[b shr 2]++

            if (lum >= 246) clipped++
            if (lum <= 8) crushed++
            samples++
            i += step
        }

        val peak = maxOf(
            lumaBins.maxOrNull() ?: 1,
            redBins.maxOrNull() ?: 1,
            greenBins.maxOrNull() ?: 1,
            blueBins.maxOrNull() ?: 1,
            1
        ).toFloat()

        val denom = samples.coerceAtLeast(1).toFloat()
        return LiveHistogramData(
            luma = FloatArray(64) { (lumaBins[it] / peak).coerceIn(0f, 1f) },
            red = FloatArray(64) { (redBins[it] / peak).coerceIn(0f, 1f) },
            green = FloatArray(64) { (greenBins[it] / peak).coerceIn(0f, 1f) },
            blue = FloatArray(64) { (blueBins[it] / peak).coerceIn(0f, 1f) },
            clippedHighlightPct = (clipped / denom) * 100f,
            crushedShadowPct = (crushed / denom) * 100f
        )
    }

    private fun extractLumaGrid(pixels: IntArray, w: Int, h: Int, step: Int): IntArray {
        val sw = w / step
        val sh = h / step
        val grid = IntArray(sw * sh)
        for (sy in 0 until sh) {
            val row = sy * step * w
            val outRow = sy * sw
            for (sx in 0 until sw) {
                val p = pixels[row + sx * step]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                grid[outRow + sx] = (r * 77 + g * 150 + b * 29) shr 8
            }
        }
        return grid
    }

    private fun findBestTranslationOffset(
        ref: IntArray,
        cur: IntArray,
        w: Int,
        h: Int,
        maxShift: Int
    ): Pair<Int, Int> {
        if (w < 32 || h < 32) return 0 to 0
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE

        val margin = maxShift + 4
        val step = 4

        for (dy in -maxShift..maxShift step 2) {
            for (dx in -maxShift..maxShift step 2) {
                var sad = 0L
                var y = margin
                while (y < h - margin) {
                    val rRow = y * w
                    val cRow = (y + dy) * w
                    var x = margin
                    while (x < w - margin) {
                        sad += abs(ref[rRow + x] - cur[cRow + x + dx])
                        x += step
                    }
                    y += step
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }
}
