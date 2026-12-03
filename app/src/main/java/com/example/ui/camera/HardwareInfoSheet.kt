package com.example.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.camera.model.AiProcessingMode
import com.example.camera.model.AspectRatioOption
import com.example.camera.model.CameraUiState
import com.example.camera.model.CaptureFormat
import com.example.camera.model.ExposureCalculator
import com.example.camera.model.NoiseReductionQuality
import com.example.camera.model.PeakingColor
import com.example.camera.model.PeakingSensitivity
import com.example.ui.theme.ElevatedDialSurface
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.LevelEmerald
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ShutterAmber
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.TelemetryTextStyle
import com.example.ui.theme.TitaniumWhite
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HardwareAndProcessingSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onSelectNoiseReduction: (NoiseReductionQuality) -> Unit,
    onChangeSharpen: (Float) -> Unit,
    onSelectPeakingColor: (PeakingColor) -> Unit,
    onSelectPeakingSensitivity: (PeakingSensitivity) -> Unit,
    onSelectAiMode: (AiProcessingMode) -> Unit,
    onToggleAiShutterAssist: () -> Unit,
    onToggleLiveColorPreview: () -> Unit,
    onSelectAspectRatio: (AspectRatioOption) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = GunmetalSurface,
        contentColor = TitaniumWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "ARcam Optics & Color Science",
                style = MaterialTheme.typography.headlineSmall,
                color = TitaniumWhite
            )
            Text(
                text = "Hybrid Online/Offline AI Mastering, Peak Focusing & Camera2 Diagnostics",
                style = MaterialTheme.typography.bodyMedium,
                color = SlateSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))

            // 3-Mode AI Color & Light Engine Selector
            Text(
                text = "ARcam AI Mastering Engine",
                style = MaterialTheme.typography.titleSmall,
                color = TitaniumWhite
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AiProcessingMode.entries.forEach { mode ->
                    val selected = mode == state.aiProcessingMode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) LevelEmerald.copy(alpha = 0.15f) else ElevatedDialSurface)
                            .border(
                                1.dp,
                                if (selected) LevelEmerald.copy(alpha = 0.7f) else SteelBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectAiMode(mode) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = mode.fullLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (selected) LevelEmerald else TitaniumWhite
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateSecondary
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Active AI mode",
                                tint = LevelEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // AI Shutter & Light Assist + Live Viewfinder LUT Preview toggles
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ElevatedDialSurface)
                    .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Offline AI Light & Shutter Assist",
                        style = MaterialTheme.typography.titleSmall,
                        color = TitaniumWhite
                    )
                    Text(
                        text = "Analyzes highlights, dynamic range & focal length on-device to optimize shutter speed, EV & HDR+/MFNR",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateSecondary
                    )
                }
                Switch(
                    checked = state.aiShutterAssistEnabled,
                    onCheckedChange = { onToggleAiShutterAssist() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = LaserCyan
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ElevatedDialSurface)
                    .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Live Viewfinder Grade Preview",
                        style = MaterialTheme.typography.titleSmall,
                        color = TitaniumWhite
                    )
                    Text(
                        text = "Real-time GPU LUT & custom Kelvin color preview inside the viewfinder",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateSecondary
                    )
                }
                Switch(
                    checked = state.liveColorPreviewEnabled,
                    onCheckedChange = { onToggleLiveColorPreview() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = ShutterAmber
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Hardware Capabilities Grid
            val caps = state.capabilities
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ElevatedDialSurface)
                    .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "HARDWARE SENSOR TELEMETRY (CAM ${caps.cameraId})",
                    style = MaterialTheme.typography.labelSmall,
                    color = ShutterAmber
                )
                CapabilitySpecRow("Camera2 Level", caps.hardwareLevelLabel)
                CapabilitySpecRow(
                    "Max Resolution",
                    "${caps.maxJpegSize.width} × ${caps.maxJpegSize.height} (${caps.megapixelLabel})"
                )
                CapabilitySpecRow("Physical Sensor", caps.sensorSizeMm)
                CapabilitySpecRow(
                    "Optics",
                    "${caps.focalLengthMm}mm (${caps.equivalent35mm}mm eq) · f/${caps.availableApertures.firstOrNull() ?: 1.8f}"
                )
                CapabilitySpecRow("ISO Hardware Range", "${caps.isoRange.lower} – ${caps.isoRange.upper}")
                CapabilitySpecRow(
                    "Shutter Range",
                    "${ExposureCalculator.formatShutterNs(caps.exposureTimeRangeNs.lower)} – ${ExposureCalculator.formatShutterNs(caps.exposureTimeRangeNs.upper)}"
                )

                HorizontalDivider(color = SteelBorder, modifier = Modifier.padding(vertical = 4.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CapabilityFlagBadge("RAW DNG", caps.supportsRawDng)
                    CapabilityFlagBadge("Manual Sensor", caps.supportsManualSensor)
                    CapabilityFlagBadge("Burst Stack", caps.supportsBurstCapture)
                    CapabilityFlagBadge("Manual Focus", caps.supportsManualFocus)
                    CapabilityFlagBadge("OIS", caps.supportsOpticalStabilization)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Sensor Aspect Framing",
                style = MaterialTheme.typography.titleSmall,
                color = TitaniumWhite
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AspectRatioOption.entries.forEach { opt ->
                    val selected = opt == state.aspectRatio
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) ShutterAmber else ElevatedDialSurface)
                            .border(1.dp, if (selected) ShutterAmber else SteelBorder, RoundedCornerShape(10.dp))
                            .clickable { onSelectAspectRatio(opt) }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = opt.label,
                            style = TelemetryTextStyle,
                            color = if (selected) Color.Black else TitaniumWhite
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Hardware Noise Reduction (ISP)",
                style = MaterialTheme.typography.titleSmall,
                color = TitaniumWhite
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NoiseReductionQuality.entries.forEach { nr ->
                    val selected = nr == state.noiseReduction
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) ShutterAmber.copy(alpha = 0.16f) else ElevatedDialSurface)
                            .border(
                                1.dp,
                                if (selected) ShutterAmber else SteelBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectNoiseReduction(nr) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = nr.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) ShutterAmber else TitaniumWhite
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Selected",
                                tint = ShutterAmber,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Edge-Aware Micro-Sharpening",
                    style = MaterialTheme.typography.titleSmall,
                    color = TitaniumWhite
                )
                Text(
                    text = "${(state.sharpenAmount * 100).roundToInt()}%",
                    style = TelemetryTextStyle,
                    color = LaserCyan
                )
            }
            Slider(
                value = state.sharpenAmount,
                onValueChange = onChangeSharpen,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = ShutterAmber,
                    activeTrackColor = ShutterAmber,
                    inactiveTrackColor = SteelBorder
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Peak Focusing Color & Sensitivity",
                style = MaterialTheme.typography.titleSmall,
                color = TitaniumWhite
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PeakingColor.entries.forEach { pc ->
                    val selected = pc == state.peakingColor
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) ElevatedDialSurface else Color.Transparent)
                            .border(
                                1.dp,
                                if (selected) Color(pc.argb) else SteelBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectPeakingColor(pc) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(pc.argb))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = pc.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = TitaniumWhite
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PeakingSensitivity.entries.forEach { sens ->
                    val selected = sens == state.peakingSensitivity
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) LaserCyan.copy(alpha = 0.2f) else ElevatedDialSurface)
                            .border(1.dp, if (selected) LaserCyan else SteelBorder, RoundedCornerShape(8.dp))
                            .clickable { onSelectPeakingSensitivity(sens) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "Sens: ${sens.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) LaserCyan else TitaniumWhite
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureFormatSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onSelectFormat: (CaptureFormat) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = GunmetalSurface,
        contentColor = TitaniumWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "ARcam Capture & Computational Mode",
                style = MaterialTheme.typography.headlineSmall,
                color = TitaniumWhite
            )
            Text(
                text = "Choose output format or multi-frame processing pipeline",
                style = MaterialTheme.typography.bodyMedium,
                color = SlateSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))

            CaptureFormat.entries.forEach { format ->
                val isRaw = format == CaptureFormat.RAW_DNG || format == CaptureFormat.RAW_PLUS_JPEG
                val supported = !isRaw || state.capabilities.supportsRawDng
                val selected = format == state.captureFormat

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when {
                                selected -> ShutterAmber.copy(alpha = 0.16f)
                                supported -> ElevatedDialSurface
                                else -> ElevatedDialSurface.copy(alpha = 0.45f)
                            }
                        )
                        .border(
                            1.dp,
                            if (selected) ShutterAmber else SteelBorder,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = supported) { onSelectFormat(format) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = format.fullLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (supported) TitaniumWhite else SlateMuted
                            )
                            if (!supported) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "UNAVAILABLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = format.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (supported) SlateSecondary else SlateMuted
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Active format",
                            tint = ShutterAmber
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilitySpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = SlateSecondary
        )
        Text(
            text = value,
            style = TelemetryTextStyle.copy(fontWeight = FontWeight.Medium),
            color = TitaniumWhite
        )
    }
}

@Composable
private fun CapabilityFlagBadge(label: String, supported: Boolean) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (supported) LevelEmerald.copy(alpha = 0.14f) else SlateMuted.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (supported) Icons.Filled.CheckCircle else Icons.Outlined.Cancel,
            contentDescription = null,
            tint = if (supported) LevelEmerald else SlateMuted,
            modifier = Modifier.size(13.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (supported) TitaniumWhite else SlateMuted
        )
    }
}
