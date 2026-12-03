package com.example.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ElevatedDialSurface
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.ShutterAmber
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.TelemetryTextStyle
import com.example.ui.theme.TitaniumWhite
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tactile DSLR precision tick-mark ruler wheel with haptic detents on every stop change.
 */
@Composable
fun ProDialRuler(
    title: String,
    currentValueLabel: String,
    stopsCount: Int,
    selectedIndex: Int,
    isAuto: Boolean,
    supportsAuto: Boolean,
    onSelectIndex: (Int) -> Unit,
    onToggleAuto: (() -> Unit)? = null,
    labelForIndex: (Int) -> String,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var dragAccum by remember(selectedIndex, stopsCount) { mutableFloatStateOf(0f) }
    val pixelsPerStop = 34f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ElevatedDialSurface.copy(alpha = 0.92f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateSecondary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = currentValueLabel,
                    style = TelemetryTextStyle.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = if (isAuto) LaserCyan else ShutterAmber
                )
            }

            if (supportsAuto && onToggleAuto != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isAuto) LaserCyan.copy(alpha = 0.22f) else SlateMuted.copy(alpha = 0.2f))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleAuto()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isAuto) "AUTO" else "MANUAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isAuto) LaserCyan else TitaniumWhite
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .pointerInput(stopsCount, selectedIndex) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccum = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            dragAccum -= dragAmount
                            val stepDelta = (dragAccum / pixelsPerStop).toInt()
                            if (stepDelta != 0) {
                                dragAccum -= stepDelta * pixelsPerStop
                                val nextIdx = (selectedIndex + stepDelta).coerceIn(0, (stopsCount - 1).coerceAtLeast(0))
                                if (nextIdx != selectedIndex) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectIndex(nextIdx)
                                }
                            }
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val centerX = size.width / 2f
                val spacing = 22.dp.toPx()
                val safeIndex = selectedIndex.coerceIn(0, (stopsCount - 1).coerceAtLeast(0))

                // Draw precision tick marks centered around selectedIndex
                for (i in 0 until stopsCount) {
                    val x = centerX + (i - safeIndex) * spacing
                    if (x < -10f || x > size.width + 10f) continue
                    val isMajor = i % 3 == 0
                    val distRatio = (1f - (abs(x - centerX) / (size.width * 0.52f))).coerceIn(0.15f, 1f)
                    val tickHeight = if (isMajor) size.height * 0.54f else size.height * 0.30f
                    val tickColor = if (i == safeIndex) {
                        ShutterAmber
                    } else {
                        TitaniumWhite.copy(alpha = (if (isMajor) 0.75f else 0.35f) * distRatio)
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(x, size.height - tickHeight),
                        end = Offset(x, size.height),
                        strokeWidth = if (i == safeIndex) 2.5.dp.toPx() else if (isMajor) 1.6.dp.toPx() else 1.dp.toPx()
                    )
                }

                // Center fixed orange needle indicator
                drawLine(
                    color = ShutterAmber,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }

            // Left / Center / Right quick label hints
            if (stopsCount > 1) {
                val leftIdx = (selectedIndex - 3).coerceAtLeast(0)
                val rightIdx = (selectedIndex + 3).coerceAtMost(stopsCount - 1)
                Text(
                    text = labelForIndex(leftIdx),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 1.dp)
                )
                Text(
                    text = labelForIndex(rightIdx),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 1.dp)
                )
            }
        }
    }
}

/**
 * Live DSLR Exposure Meter Scale (-3 .. -2 .. -1 .. 0 .. +1 .. +2 .. +3 EV)
 */
@Composable
fun ExposureMeterBar(
    evOffset: Float,
    modifier: Modifier = Modifier
) {
    val clamped = evOffset.coerceIn(-3f, 3f)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ElevatedDialSurface.copy(alpha = 0.75f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "EV",
            style = MaterialTheme.typography.labelSmall,
            color = SlateSecondary
        )
        Spacer(modifier = Modifier.width(6.dp))
        Canvas(
            modifier = Modifier
                .width(110.dp)
                .height(16.dp)
        ) {
            val midX = size.width / 2f
            val stepPx = size.width / 6f // -3 to +3
            for (i in -3..3) {
                val x = midX + i * stepPx
                val h = if (i == 0) size.height * 0.7f else size.height * 0.4f
                drawLine(
                    color = if (i == 0) TitaniumWhite else SlateMuted,
                    start = Offset(x, size.height - h),
                    end = Offset(x, size.height),
                    strokeWidth = if (i == 0) 2.dp.toPx() else 1.2.dp.toPx()
                )
            }
            val needleX = (midX + clamped * stepPx).coerceIn(2f, size.width - 2f)
            val needleColor = when {
                abs(clamped) <= 0.35f -> com.example.ui.theme.LevelEmerald
                abs(clamped) <= 1.3f -> ShutterAmber
                else -> com.example.ui.theme.ClippingRed
            }
            drawCircle(
                color = needleColor,
                radius = 3.5.dp.toPx(),
                center = Offset(needleX, 4.dp.toPx())
            )
            drawLine(
                color = needleColor,
                start = Offset(midX, size.height - 2.dp.toPx()),
                end = Offset(needleX, size.height - 2.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        val textVal = ((clamped * 10f).roundToInt() / 10f)
        Text(
            text = if (textVal >= 0f) "+$textVal" else "$textVal",
            style = MaterialTheme.typography.labelSmall,
            color = if (abs(clamped) <= 0.35f) com.example.ui.theme.LevelEmerald else ShutterAmber
        )
    }
}
