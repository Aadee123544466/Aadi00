package com.example.camera.model

import android.hardware.camera2.params.RggbChannelVector
import android.util.Range
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

object ExposureCalculator {

    data class ShutterStop(val label: String, val nanos: Long)

    val standardShutterStops: List<ShutterStop> = listOf(
        ShutterStop("1/8000", 125_000L),
        ShutterStop("1/6400", 156_250L),
        ShutterStop("1/5000", 200_000L),
        ShutterStop("1/4000", 250_000L),
        ShutterStop("1/3200", 312_500L),
        ShutterStop("1/2500", 400_000L),
        ShutterStop("1/2000", 500_000L),
        ShutterStop("1/1600", 625_000L),
        ShutterStop("1/1250", 800_000L),
        ShutterStop("1/1000", 1_000_000L),
        ShutterStop("1/800", 1_250_000L),
        ShutterStop("1/640", 1_562_500L),
        ShutterStop("1/500", 2_000_000L),
        ShutterStop("1/400", 2_500_000L),
        ShutterStop("1/320", 3_125_000L),
        ShutterStop("1/250", 4_000_000L),
        ShutterStop("1/200", 5_000_000L),
        ShutterStop("1/160", 6_250_000L),
        ShutterStop("1/125", 8_000_000L),
        ShutterStop("1/100", 10_000_000L),
        ShutterStop("1/80", 12_500_000L),
        ShutterStop("1/60", 16_666_667L),
        ShutterStop("1/50", 20_000_000L),
        ShutterStop("1/40", 25_000_000L),
        ShutterStop("1/30", 33_333_333L),
        ShutterStop("1/25", 40_000_000L),
        ShutterStop("1/20", 50_000_000L),
        ShutterStop("1/15", 66_666_667L),
        ShutterStop("1/13", 76_923_077L),
        ShutterStop("1/10", 100_000_000L),
        ShutterStop("1/8", 125_000_000L),
        ShutterStop("1/6", 166_666_667L),
        ShutterStop("1/5", 200_000_000L),
        ShutterStop("1/4", 250_000_000L),
        ShutterStop("0.3s", 300_000_000L),
        ShutterStop("0.4s", 400_000_000L),
        ShutterStop("0.5s", 500_000_000L),
        ShutterStop("0.6s", 600_000_000L),
        ShutterStop("0.8s", 800_000_000L),
        ShutterStop("1s", 1_000_000_000L),
        ShutterStop("1.3s", 1_300_000_000L),
        ShutterStop("1.6s", 1_600_000_000L),
        ShutterStop("2s", 2_000_000_000L),
        ShutterStop("2.5s", 2_500_000_000L),
        ShutterStop("3.2s", 3_200_000_000L),
        ShutterStop("4s", 4_000_000_000L),
        ShutterStop("5s", 5_000_000_000L),
        ShutterStop("6s", 6_000_000_000L),
        ShutterStop("8s", 8_000_000_000L),
        ShutterStop("10s", 10_000_000_000L),
        ShutterStop("15s", 15_000_000_000L),
        ShutterStop("20s", 20_000_000_000L),
        ShutterStop("30s", 30_000_000_000L)
    )

    val standardIsoStops: List<Int> = listOf(
        50, 64, 80, 100, 125, 160, 200, 250, 320, 400,
        500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200,
        4000, 5000, 6400, 8000, 10000, 12800
    )

    fun availableShutterStops(range: Range<Long>): List<ShutterStop> =
        availableShutterStops(range.lower, range.upper)

    fun availableShutterStops(minNanos: Long, maxNanos: Long): List<ShutterStop> {
        val filtered = standardShutterStops.filter { it.nanos in minNanos..maxNanos }
        return if (filtered.isNotEmpty()) {
            filtered
        } else {
            listOf(
                ShutterStop(formatShutterNs(minNanos), minNanos),
                ShutterStop(formatShutterNs((minNanos + maxNanos) / 2), (minNanos + maxNanos) / 2),
                ShutterStop(formatShutterNs(maxNanos), maxNanos)
            ).distinctBy { it.nanos }
        }
    }

    fun availableIsoStops(range: Range<Int>): List<Int> =
        availableIsoStops(range.lower, range.upper)

    fun availableIsoStops(minIso: Int, maxIso: Int): List<Int> {
        val filtered = standardIsoStops.filter { it in minIso..maxIso }
        return if (filtered.isNotEmpty()) {
            filtered
        } else {
            listOf(minIso, (minIso + maxIso) / 2, maxIso).distinct()
        }
    }

    fun formatShutterNs(nanos: Long): String {
        if (nanos <= 0L) return "1/125"
        val seconds = nanos / 1_000_000_000.0
        return when {
            seconds >= 1.0 -> {
                if (seconds >= 10.0) String.format(Locale.US, "%.0fs", seconds)
                else if (seconds % 1.0 < 0.05) String.format(Locale.US, "%.0fs", seconds)
                else String.format(Locale.US, "%.1fs", seconds)
            }
            seconds >= 0.3 -> String.format(Locale.US, "%.1fs", seconds)
            else -> {
                val denom = (1_000_000_000.0 / nanos).roundToInt().coerceAtLeast(1)
                "1/$denom"
            }
        }
    }

    fun computeEvDifference(
        manualIso: Int,
        manualShutterNs: Long,
        meteredIso: Int,
        meteredShutterNs: Long
    ): Float {
        if (manualIso <= 0 || manualShutterNs <= 0L || meteredIso <= 0 || meteredShutterNs <= 0L) {
            return 0f
        }
        val manualRatio = (manualIso.toDouble() * manualShutterNs.toDouble())
        val meteredRatio = (meteredIso.toDouble() * meteredShutterNs.toDouble())
        val ev = ln(manualRatio / meteredRatio) / ln(2.0)
        return ev.toFloat().coerceIn(-4f, 4f)
    }

    fun computeEquivalent35mm(focalMm: Float, sensorWidthMm: Float, sensorHeightMm: Float): Int {
        if (focalMm <= 0f || sensorWidthMm <= 0f || sensorHeightMm <= 0f) return 24
        val sensorDiagonal = kotlin.math.sqrt(
            sensorWidthMm * sensorWidthMm + sensorHeightMm * sensorHeightMm
        )
        val fullFrameDiagonal = 43.2666f
        return ((focalMm * (fullFrameDiagonal / sensorDiagonal)).roundToInt()).coerceIn(10, 400)
    }

    val standardApertureStops: List<Float> = listOf(1.4f, 1.8f, 2.0f, 2.8f, 4.0f, 5.6f, 8.0f, 11.0f, 16.0f)

    /**
     * Converts color temperature in Kelvin (2200K - 9500K) and green/magenta tint (-1f..+1f)
     * into Camera2 RGGB channel gains.
     */
    fun kelvinToRggbGains(kelvin: Int, tint: Float = 0f): RggbChannelVector {
        val temp = (kelvin.coerceIn(2200, 9500)) / 100.0
        val r: Double
        val g: Double
        val b: Double

        if (temp <= 66.0) {
            r = 255.0
            g = (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(1.0, 255.0)
            b = if (temp <= 19.0) {
                1.0
            } else {
                (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(1.0, 255.0)
            }
        } else {
            r = (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(1.0, 255.0)
            g = (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(1.0, 255.0)
            b = 255.0
        }

        // Invert color temperature tint to neutralize illumination (white balance gains)
        val invR = (255.0 / r)
        val invG = (255.0 / g)
        val invB = (255.0 / b)

        val tintShift = (1.0 + tint.coerceIn(-0.5f, 0.5f) * 0.45).toFloat()
        val gainR = (invR / invG * 1.55).toFloat().coerceIn(0.6f, 4.0f) * tintShift
        val gainB = (invB / invG * 1.55).toFloat().coerceIn(0.6f, 4.0f) * tintShift
        return RggbChannelVector(gainR.coerceIn(0.5f, 4.0f), 1.0f, 1.0f, gainB.coerceIn(0.5f, 4.0f))
    }
}
