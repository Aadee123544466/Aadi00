package com.example.ui.camera

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.camera.model.FocusReticleState
import com.example.camera.model.GridOverlay
import com.example.camera.model.LiveHistogramData
import com.example.ui.theme.ClippingRed
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.LevelEmerald
import com.example.ui.theme.ShutterAmber
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.TitaniumWhite
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ViewfinderComputationalLayers(
    peakingBitmap: Bitmap?,
    zebraBitmap: Bitmap?,
    gridOverlay: GridOverlay,
    showHorizonLevel: Boolean,
    pitchDegrees: Float,
    rollDegrees: Float,
    focusReticle: FocusReticleState,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        if (zebraBitmap != null) {
            Image(
                bitmap = zebraBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (peakingBitmap != null) {
            Image(
                bitmap = peakingBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Composition Grid Overlay
        if (gridOverlay != GridOverlay.NONE) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val lineColor = Color.White.copy(alpha = 0.28f)
                val stroke = 1.dp.toPx()
                when (gridOverlay) {
                    GridOverlay.RULE_OF_THIRDS -> {
                        val x1 = size.width / 3f
                        val x2 = size.width * 2f / 3f
                        val y1 = size.height / 3f
                        val y2 = size.height * 2f / 3f
                        drawLine(lineColor, Offset(x1, 0f), Offset(x1, size.height), stroke)
                        drawLine(lineColor, Offset(x2, 0f), Offset(x2, size.height), stroke)
                        drawLine(lineColor, Offset(0f, y1), Offset(size.width, y1), stroke)
                        drawLine(lineColor, Offset(0f, y2), Offset(size.width, y2), stroke)
                    }
                    GridOverlay.GOLDEN_RATIO -> {
                        val p1 = 0.382f
                        val p2 = 0.618f
                        drawLine(lineColor, Offset(size.width * p1, 0f), Offset(size.width * p1, size.height), stroke)
                        drawLine(lineColor, Offset(size.width * p2, 0f), Offset(size.width * p2, size.height), stroke)
                        drawLine(lineColor, Offset(0f, size.height * p1), Offset(size.width, size.height * p1), stroke)
                        drawLine(lineColor, Offset(0f, size.height * p2), Offset(size.width, size.height * p2), stroke)
                    }
                    GridOverlay.DIAGONAL -> {
                        drawLine(lineColor, Offset.Zero, Offset(size.width, size.height), stroke)
                        drawLine(lineColor, Offset(size.width, 0f), Offset(0f, size.height), stroke)
                    }
                    GridOverlay.CROSSHAIR -> {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val arm = 22.dp.toPx()
                        drawLine(lineColor, Offset(cx - arm, cy), Offset(cx + arm, cy), 1.5.dp.toPx())
                        drawLine(lineColor, Offset(cx, cy - arm), Offset(cx, cy + arm), 1.5.dp.toPx())
                    }
                    GridOverlay.NONE -> Unit
                }
            }
        }

        // Dual-axis electronic spirit level
        if (showHorizonLevel) {
            HorizonLevelOverlay(
                pitchDeg = pitchDegrees,
                rollDeg = rollDegrees,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Tap-to-Focus & Meter Reticle
        if (focusReticle.isVisible) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = focusReticle.normalizedX * size.width
                val cy = focusReticle.normalizedY * size.height
                val boxHalf = 32.dp.toPx()
                val corner = 10.dp.toPx()
                val color = if (focusReticle.isLocked) LevelEmerald else ShutterAmber
                val sw = 2.dp.toPx()

                // 4 DSLR corner brackets
                // Top-left
                drawLine(color, Offset(cx - boxHalf, cy - boxHalf), Offset(cx - boxHalf + corner, cy - boxHalf), sw)
                drawLine(color, Offset(cx - boxHalf, cy - boxHalf), Offset(cx - boxHalf, cy - boxHalf + corner), sw)
                // Top-right
                drawLine(color, Offset(cx + boxHalf, cy - boxHalf), Offset(cx + boxHalf - corner, cy - boxHalf), sw)
                drawLine(color, Offset(cx + boxHalf, cy - boxHalf), Offset(cx + boxHalf, cy - boxHalf + corner), sw)
                // Bottom-left
                drawLine(color, Offset(cx - boxHalf, cy + boxHalf), Offset(cx - boxHalf + corner, cy + boxHalf), sw)
                drawLine(color, Offset(cx - boxHalf, cy + boxHalf), Offset(cx - boxHalf, cy + boxHalf - corner), sw)
                // Bottom-right
                drawLine(color, Offset(cx + boxHalf, cy + boxHalf), Offset(cx + boxHalf - corner, cy + boxHalf), sw)
                drawLine(color, Offset(cx + boxHalf, cy + boxHalf), Offset(cx + boxHalf, cy + boxHalf - corner), sw)

                drawCircle(color = color.copy(alpha = 0.85f), radius = 3.dp.toPx(), center = Offset(cx, cy))
            }
        }
    }
}

@Composable
private fun HorizonLevelOverlay(
    pitchDeg: Float,
    rollDeg: Float,
    modifier: Modifier = Modifier
) {
    val isLevel = abs(rollDeg) < 1.2f
    val animRoll by animateFloatAsState(
        targetValue = -rollDeg.coerceIn(-45f, 45f),
        animationSpec = spring(),
        label = "horizon_roll"
    )
    val color = if (isLevel) LevelEmerald else TitaniumWhite.copy(alpha = 0.72f)

    Canvas(modifier = modifier.size(140.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = 46.dp.toPx()
        val innerGap = 14.dp.toPx()

        // Fixed outer reference ticks
        drawLine(
            color = Color.White.copy(alpha = 0.4f),
            start = Offset(cx - outerR - 10.dp.toPx(), cy),
            end = Offset(cx - outerR, cy),
            strokeWidth = 1.5.dp.toPx()
        )
        drawLine(
            color = Color.White.copy(alpha = 0.4f),
            start = Offset(cx + outerR, cy),
            end = Offset(cx + outerR + 10.dp.toPx(), cy),
            strokeWidth = 1.5.dp.toPx()
        )

        // Rotating horizon bar
        rotate(degrees = animRoll, pivot = Offset(cx, cy)) {
            drawLine(
                color = color,
                start = Offset(cx - outerR, cy),
                end = Offset(cx - innerGap, cy),
                strokeWidth = if (isLevel) 2.2.dp.toPx() else 1.5.dp.toPx()
            )
            drawLine(
                color = color,
                start = Offset(cx + innerGap, cy),
                end = Offset(cx + outerR, cy),
                strokeWidth = if (isLevel) 2.2.dp.toPx() else 1.5.dp.toPx()
            )
        }

        // Pitch indicator dot offset vertically
        val pitchOffset = (pitchDeg.coerceIn(-25f, 25f) / 25f) * 18.dp.toPx()
        drawCircle(
            color = color.copy(alpha = 0.75f),
            radius = 2.5.dp.toPx(),
            center = Offset(cx, cy + pitchOffset)
        )
    }
}

@Composable
fun LiveRgbHistogramCard(
    histogram: LiveHistogramData,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(142.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(GunmetalSurface.copy(alpha = 0.78f))
            .border(1.dp, SteelBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .width(126.dp)
                .height(44.dp)
        ) {
            val bins = histogram.luma.size
            if (bins < 2) return@Canvas
            val dx = size.width / (bins - 1)

            fun drawChannel(values: FloatArray, strokeColor: Color, fillAlpha: Float) {
                val path = Path().apply {
                    moveTo(0f, size.height)
                    for (i in 0 until bins) {
                        val x = i * dx
                        val y = size.height - (values[i].coerceIn(0f, 1f) * size.height)
                        lineTo(x, y)
                    }
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, color = strokeColor.copy(alpha = fillAlpha))
                val linePath = Path().apply {
                    for (i in 0 until bins) {
                        val x = i * dx
                        val y = size.height - (values[i].coerceIn(0f, 1f) * size.height)
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                }
                drawPath(linePath, color = strokeColor, style = Stroke(width = 1.dp.toPx()))
            }

            drawChannel(histogram.red, Color(0xFFFF453A), 0.16f)
            drawChannel(histogram.green, Color(0xFF32D74B), 0.16f)
            drawChannel(histogram.blue, Color(0xFF0A84FF), 0.18f)
            drawChannel(histogram.luma, TitaniumWhite.copy(alpha = 0.85f), 0.12f)
        }

        Spacer(modifier = Modifier.height(3.dp))
        Row(
            modifier = Modifier.width(126.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SHD ${histogram.crushedShadowPct.roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = if (histogram.crushedShadowPct > 12f) LaserCyan else SlateSecondary
            )
            Text(
                text = "HGL ${histogram.clippedHighlightPct.roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = if (histogram.clippedHighlightPct > 5f) ClippingRed else SlateSecondary
            )
        }
    }
}
