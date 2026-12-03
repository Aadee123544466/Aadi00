package com.example.ui.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.camera.model.AiProcessingMode
import com.example.camera.model.CameraUiState
import com.example.camera.model.ColorProfile
import com.example.camera.model.ExposureCalculator
import com.example.camera.model.FlashOption
import com.example.camera.model.GridOverlay
import com.example.camera.model.PeakingSensitivity
import com.example.camera.model.ProDialCategory
import com.example.camera.model.ShootingMode
import com.example.camera.model.WhiteBalancePreset
import com.example.camera.processing.ImageProcessor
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
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var permissionDeniedPermanently by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onPermissionChanged(granted)
        if (!granted) {
            permissionDeniedPermanently = true
        }
    }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionChanged(granted)
        if (!granted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    viewModel.onPermissionChanged(granted)
                    viewModel.onLifecycleResume()
                }
                Lifecycle.Event.ON_PAUSE -> viewModel.onLifecyclePause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onLifecyclePause()
        }
    }

    if (!state.hasCameraPermission) {
        CameraPermissionGate(
            showSettingsHint = permissionDeniedPermanently,
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(intent)
            }
        )
        return
    }

    var flashVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.shutterFlashTrigger) {
        if (state.shutterFlashTrigger > 0L) {
            flashVisible = true
            delay(90L)
            flashVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top ARcam Telemetry & Quick Tools Bar
            TopTelemetryBar(
                state = state,
                onCycleFlash = viewModel::cycleFlash,
                onCycleTimer = viewModel::cycleTimer,
                onCycleAiMode = viewModel::cycleAiProcessingMode,
                onOpenFormatSheet = { viewModel.setShowFormatSheet(true) },
                onOpenHardwareSheet = { viewModel.setShowHardwareSheet(true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianVoid)
                    .windowInsetsPadding(WindowInsets.statusBars)
            )

            // Center Viewfinder Stage
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val targetAspect = if (maxWidth <= maxHeight) {
                    1f / state.aspectRatio.ratio
                } else {
                    state.aspectRatio.ratio
                }
                val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else targetAspect
                val aspectMod = if (containerAspect > targetAspect) {
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(targetAspect)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(targetAspect)
                }

                val displayRot = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.display?.rotation ?: Surface.ROTATION_0
                    } else {
                        @Suppress("DEPRECATION")
                        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
                    }
                }.getOrDefault(Surface.ROTATION_0)
                val latestDisplayRot by rememberUpdatedState(displayRot)

                Box(
                    modifier = aspectMod
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black)
                        .pointerInput(state.capabilities.minZoomRatio, state.capabilities.maxZoomRatio) {
                            detectTransformGestures { _, _, zoom, _ ->
                                if (abs(zoom - 1f) > 0.01f) {
                                    viewModel.setZoomRatio(state.zoomRatio * zoom)
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val ny = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                viewModel.onTapToFocus(nx, ny)
                            }
                        }
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(
                                        surface: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {
                                        viewModel.onSurfaceAvailable(this@apply, latestDisplayRot)
                                    }

                                    override fun onSurfaceTextureSizeChanged(
                                        surface: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {
                                        viewModel.onSurfaceSizeChanged(this@apply, latestDisplayRot)
                                    }

                                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                        viewModel.onSurfaceDestroyed()
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                }
                            }
                        },
                        update = { tv ->
                            if (tv.isAvailable && tv.tag != latestDisplayRot) {
                                tv.tag = latestDisplayRot
                                viewModel.onSurfaceSizeChanged(tv, latestDisplayRot)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                if (state.liveColorPreviewEnabled &&
                                    (state.colorProfile != ColorProfile.HNCS_NATURAL ||
                                        state.wbPreset == WhiteBalancePreset.CUSTOM_KELVIN)
                                ) {
                                    val cm = ImageProcessor.buildViewfinderColorMatrix(
                                        profile = state.colorProfile,
                                        kelvin = state.customKelvin,
                                        wbTint = state.wbTint,
                                        isCustomWb = state.wbPreset == WhiteBalancePreset.CUSTOM_KELVIN
                                    )
                                    tv.setRenderEffect(
                                        RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm))
                                    )
                                } else {
                                    tv.setRenderEffect(null)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    ViewfinderComputationalLayers(
                        peakingBitmap = state.peakingBitmap,
                        zebraBitmap = state.zebraBitmap,
                        gridOverlay = state.gridOverlay,
                        showHorizonLevel = state.showHorizonLevel,
                        pitchDegrees = state.pitchDegrees,
                        rollDegrees = state.rollDegrees,
                        focusReticle = state.focusReticle,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Live RGB Histogram + Focus Acutance badge
                    if (state.showHistogram) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            LiveRgbHistogramCard(histogram = state.histogram)
                            if (state.showFocusPeaking || !state.isAutoFocus) {
                                val score = state.histogram.focusSharpnessScore.coerceIn(0, 100)
                                val meterColor = if (score >= 55) LevelEmerald else LaserCyan
                                Column(
                                    modifier = Modifier
                                        .width(142.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(GunmetalSurface.copy(alpha = 0.84f))
                                        .border(1.dp, meterColor.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "PEAK FOCUS",
                                            style = TelemetryTextStyle.copy(fontSize = 9.sp),
                                            color = SlateSecondary
                                        )
                                        Text(
                                            text = "$score",
                                            style = TelemetryTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = meterColor
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(SteelBorder)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(fraction = (score / 100f).coerceIn(0.05f, 1f))
                                                .fillMaxHeight()
                                                .background(meterColor)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Live Tool Toggles Column
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ViewfinderToggleChip(
                            icon = Icons.Outlined.BarChart,
                            label = "HIST",
                            active = state.showHistogram,
                            onClick = viewModel::toggleHistogram
                        )
                        ViewfinderToggleChip(
                            icon = Icons.Outlined.CenterFocusStrong,
                            label = "PEAK",
                            active = state.showFocusPeaking,
                            activeColor = LaserCyan,
                            onClick = viewModel::toggleFocusPeaking
                        )
                        ViewfinderToggleChip(
                            icon = Icons.Outlined.Highlight,
                            label = "ZEBRA",
                            active = state.showZebras,
                            activeColor = ShutterAmber,
                            onClick = viewModel::toggleZebras
                        )
                        ViewfinderToggleChip(
                            icon = Icons.Default.GridOn,
                            label = if (state.gridOverlay == GridOverlay.NONE) "GRID" else state.gridOverlay.label.take(4).uppercase(),
                            active = state.gridOverlay != GridOverlay.NONE,
                            onClick = viewModel::cycleGrid
                        )
                        ViewfinderToggleChip(
                            icon = Icons.Outlined.Straighten,
                            label = "LVL",
                            active = state.showHorizonLevel,
                            activeColor = LevelEmerald,
                            onClick = viewModel::toggleHorizonLevel
                        )
                        ViewfinderToggleChip(
                            icon = if (state.isAeAfLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            label = if (state.isAeAfLocked) "LOCK" else "AE·AF",
                            active = state.isAeAfLocked,
                            activeColor = ShutterAmber,
                            onClick = viewModel::toggleAeAfLock
                        )
                    }

                    // Live Exposure Meter + AI Scene Pill + Lens Selector
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedVisibility(
                            visible = state.captureStatusMessage != null,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(ObsidianVoid.copy(alpha = 0.85f))
                                    .border(1.dp, ShutterAmber.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = state.captureStatusMessage.orEmpty(),
                                    style = TelemetryTextStyle,
                                    color = TitaniumWhite
                                )
                            }
                        }

                        if (state.aiShutterAssistEnabled && state.sceneGuidance.suggestionText != null) {
                            Row(
                                modifier = Modifier
                                    .testTag("ai_scene_recommendation_chip")
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(GunmetalSurface.copy(alpha = 0.86f))
                                    .border(1.dp, LevelEmerald.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                                    .clickable(onClick = viewModel::applyAiSceneRecommendation)
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = "AI Scene Suggestion",
                                    tint = LevelEmerald,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = state.sceneGuidance.suggestionText.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TitaniumWhite
                                )
                            }
                        }

                        ExposureMeterBar(evOffset = state.telemetry.meteredEvOffset)

                        val backLenses = state.lenses.filter { !it.isFront }
                        if (backLenses.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(GunmetalSurface.copy(alpha = 0.78f))
                                    .border(1.dp, SteelBorder, RoundedCornerShape(22.dp))
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                backLenses.forEach { lens ->
                                    val active = lens.cameraId == state.activeLensId
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (active) ShutterAmber else Color.Transparent)
                                            .clickable { viewModel.selectLens(lens.cameraId) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (active && abs(state.zoomRatio - 1f) > 0.08f) {
                                                String.format(Locale.US, "%.1fx", state.zoomRatio)
                                            } else lens.zoomBadge,
                                            style = TelemetryTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                            color = if (active) Color.Black else TitaniumWhite
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.countdownRemaining > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = state.countdownRemaining.toString(),
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 72.sp),
                                color = ShutterAmber
                            )
                        }
                    }

                    val flashAlpha by animateFloatAsState(
                        targetValue = if (flashVisible) 0.75f else 0f,
                        animationSpec = tween(durationMillis = 80),
                        label = "shutter_flash"
                    )
                    if (flashAlpha > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = flashAlpha))
                        )
                    }

                    if (state.cameraError != null) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(GunmetalSurface.copy(alpha = 0.92f))
                                .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = state.cameraError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TitaniumWhite,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = viewModel::retryCamera,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ShutterAmber,
                                    contentColor = ObsidianVoid
                                )
                            ) {
                                Text("Retry Camera")
                            }
                        }
                    }
                }
            }

            // Bottom Tactile ARcam Auto/Pro Control Deck
            BottomControlDeck(
                state = state,
                viewModel = viewModel,
                onOpenGallery = onOpenGallery,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GunmetalSurface)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            )
        }
    }

    if (state.showHardwareSheet) {
        HardwareAndProcessingSheet(
            state = state,
            onDismiss = { viewModel.setShowHardwareSheet(false) },
            onSelectNoiseReduction = viewModel::setNoiseReduction,
            onChangeSharpen = viewModel::setSharpenAmount,
            onSelectPeakingColor = viewModel::setPeakingColor,
            onSelectPeakingSensitivity = viewModel::setPeakingSensitivity,
            onSelectAiMode = viewModel::setAiProcessingMode,
            onToggleAiShutterAssist = viewModel::toggleAiShutterAssist,
            onToggleLiveColorPreview = viewModel::toggleLiveColorPreview,
            onSelectAspectRatio = viewModel::setAspectRatio
        )
    }

    if (state.showFormatSheet) {
        CaptureFormatSheet(
            state = state,
            onDismiss = { viewModel.setShowFormatSheet(false) },
            onSelectFormat = viewModel::setCaptureFormat
        )
    }
}

@Composable
private fun TopTelemetryBar(
    state: CameraUiState,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleAiMode: () -> Unit,
    onOpenFormatSheet: () -> Unit,
    onOpenHardwareSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeExposure = if (state.isAutoShutter || (state.shootingMode != ShootingMode.MANUAL && state.shootingMode != ShootingMode.SHUTTER_PRIORITY)) {
        state.telemetry.liveExposureNs
    } else state.manualExposureNs
    val activeIso = if (state.isAutoIso || state.shootingMode != ShootingMode.MANUAL) {
        state.telemetry.liveIso
    } else state.manualIso
    val aperture = if (state.capabilities.availableApertures.size > 1) state.telemetry.liveAperture else state.selectedAperture

    Column(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Brand Mark: ARcam
                Text(
                    text = "ARcam",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TitaniumWhite
                )

                // Capture Format Pill
                Box(
                    modifier = Modifier
                        .testTag("format_badge_button")
                        .clip(RoundedCornerShape(8.dp))
                        .background(ShutterAmber.copy(alpha = 0.16f))
                        .border(1.dp, ShutterAmber.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenFormatSheet)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = state.captureFormat.shortLabel,
                        style = TelemetryTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = ShutterAmber
                    )
                }

                // AI Hybrid / Offline / Pure LUT Mode Pill
                val aiColor = when (state.aiProcessingMode) {
                    AiProcessingMode.HYBRID_AUTO -> if (state.isOnlineAvailable) LevelEmerald else LaserCyan
                    AiProcessingMode.OFFLINE_PRO -> LaserCyan
                    AiProcessingMode.PURE_OPTICAL -> SlateSecondary
                }
                Row(
                    modifier = Modifier
                        .testTag("ai_grade_toggle_button")
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (state.aiProcessingMode != AiProcessingMode.PURE_OPTICAL) aiColor.copy(alpha = 0.16f)
                            else ElevatedDialSurface
                        )
                        .border(
                            1.dp,
                            if (state.aiProcessingMode != AiProcessingMode.PURE_OPTICAL) aiColor.copy(alpha = 0.7f) else SteelBorder,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(onClick = onCycleAiMode)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "AI Processing Mode",
                        tint = if (state.aiProcessingMode != AiProcessingMode.PURE_OPTICAL) aiColor else SlateMuted,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = state.aiProcessingMode.shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (state.aiProcessingMode != AiProcessingMode.PURE_OPTICAL) aiColor else SlateSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCycleFlash, modifier = Modifier.size(48.dp)) {
                    val flashIcon = when (state.flashOption) {
                        FlashOption.OFF -> Icons.Default.FlashOff
                        FlashOption.AUTO -> Icons.Default.FlashAuto
                        FlashOption.ON -> Icons.Default.FlashOn
                        FlashOption.TORCH -> Icons.Default.FlashlightOn
                    }
                    Icon(
                        imageVector = flashIcon,
                        contentDescription = "Flash ${state.flashOption.label}",
                        tint = if (state.flashOption == FlashOption.OFF) SlateSecondary else ShutterAmber,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onCycleTimer, modifier = Modifier.size(48.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Self Timer",
                            tint = if (state.timerSeconds > 0) LaserCyan else SlateSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        if (state.timerSeconds > 0) {
                            Text(
                                text = "${state.timerSeconds}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = LaserCyan,
                                modifier = Modifier.align(Alignment.BottomEnd)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onOpenHardwareSheet,
                    modifier = Modifier
                        .testTag("hardware_settings_button")
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.pro_settings),
                        tint = TitaniumWhite,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Live Exposure Triangle & Grade Telemetry Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${ExposureCalculator.formatShutterNs(activeExposure)} · f/${
                    String.format(Locale.US, "%.1f", aperture)
                } · ISO $activeIso · ${state.colorProfile.shortLabel}",
                style = TelemetryTextStyle.copy(fontSize = 11.sp),
                color = TitaniumWhite
            )
            Text(
                text = "${state.capabilities.equivalent35mm}mm · ${state.capabilities.megapixelLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateSecondary
            )
        }
    }
}

@Composable
private fun BottomControlDeck(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val shutterStops = remember(state.capabilities.exposureTimeRangeNs) {
        ExposureCalculator.availableShutterStops(state.capabilities.exposureTimeRangeNs)
    }
    val isoStops = remember(state.capabilities.isoRange) {
        ExposureCalculator.availableIsoStops(state.capabilities.isoRange)
    }
    val apertureStops = remember(state.capabilities.availableApertures) {
        if (state.capabilities.availableApertures.size > 1) state.capabilities.availableApertures
        else ExposureCalculator.standardApertureStops
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Active Pro Parameter Wheel / Panel
            AnimatedVisibility(visible = state.activeDial != null && state.shootingMode != ShootingMode.AUTO) {
                when (state.activeDial) {
                    ProDialCategory.SHUTTER -> {
                        val currentNs = if (state.isAutoShutter) state.telemetry.liveExposureNs else state.manualExposureNs
                        val idx = shutterStops.indices.minByOrNull { abs(shutterStops[it].nanos - currentNs) } ?: 0
                        ProDialRuler(
                            title = "SHUTTER SPEED",
                            currentValueLabel = ExposureCalculator.formatShutterNs(currentNs),
                            stopsCount = shutterStops.size,
                            selectedIndex = idx,
                            isAuto = state.isAutoShutter,
                            supportsAuto = true,
                            onSelectIndex = { i -> viewModel.setManualShutter(shutterStops[i].nanos) },
                            onToggleAuto = viewModel::toggleAutoShutter,
                            labelForIndex = { i -> shutterStops[i].label }
                        )
                    }
                    ProDialCategory.ISO -> {
                        val currentIso = if (state.isAutoIso) state.telemetry.liveIso else state.manualIso
                        val idx = isoStops.indices.minByOrNull { abs(isoStops[it] - currentIso) } ?: 0
                        ProDialRuler(
                            title = "ISO SENSITIVITY",
                            currentValueLabel = "ISO $currentIso",
                            stopsCount = isoStops.size,
                            selectedIndex = idx,
                            isAuto = state.isAutoIso,
                            supportsAuto = true,
                            onSelectIndex = { i -> viewModel.setManualIso(isoStops[i]) },
                            onToggleAuto = viewModel::toggleAutoIso,
                            labelForIndex = { i -> "${isoStops[i]}" }
                        )
                    }
                    ProDialCategory.APERTURE -> {
                        val idx = apertureStops.indices.minByOrNull { abs(apertureStops[it] - state.selectedAperture) } ?: 0
                        val isMultiHw = state.capabilities.availableApertures.size > 1
                        ProDialRuler(
                            title = if (isMultiHw) "OPTICAL APERTURE" else "APERTURE (OPTICAL/EXIF)",
                            currentValueLabel = "f/${String.format(Locale.US, "%.1f", state.selectedAperture)}",
                            stopsCount = apertureStops.size,
                            selectedIndex = idx,
                            isAuto = false,
                            supportsAuto = false,
                            onSelectIndex = { i -> viewModel.setAperture(apertureStops[i]) },
                            labelForIndex = { i -> "f/${apertureStops[i]}" }
                        )
                    }
                    ProDialCategory.EV -> {
                        val minEv = state.capabilities.evRange.lower
                        val maxEv = state.capabilities.evRange.upper
                        val count = (maxEv - minEv + 1).coerceAtLeast(1)
                        val idx = (state.evCompensationSteps - minEv).coerceIn(0, count - 1)
                        ProDialRuler(
                            title = "EV COMPENSATION",
                            currentValueLabel = String.format(
                                Locale.US,
                                "%+.1f EV",
                                state.evCompensationSteps * state.capabilities.evStep
                            ),
                            stopsCount = count,
                            selectedIndex = idx,
                            isAuto = false,
                            supportsAuto = false,
                            onSelectIndex = { i -> viewModel.setEvCompensation(minEv + i) },
                            labelForIndex = { i ->
                                String.format(Locale.US, "%+.1f", (minEv + i) * state.capabilities.evStep)
                            }
                        )
                    }
                    ProDialCategory.FOCUS -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(ElevatedDialSurface.copy(alpha = 0.92f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val diopter = if (state.isAutoFocus) {
                                    state.telemetry.liveFocusDistanceDiopters
                                } else {
                                    state.manualFocusNormalized * state.capabilities.minFocusDistanceDiopters
                                }
                                val distLabel = when {
                                    diopter <= 0.12f -> "∞"
                                    diopter < 1.0f -> String.format(Locale.US, "%.1fm", 1f / diopter)
                                    else -> String.format(Locale.US, "%dcm", (100f / diopter).roundToInt())
                                }
                                Text(
                                    text = if (state.isAutoFocus) "AF-C · $distLabel" else "MF · $distLabel + PEAK",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.isAutoFocus) LaserCyan else ShutterAmber
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PeakingSensitivity.entries.forEach { sens ->
                                        val active = state.peakingSensitivity == sens
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (active) LaserCyan.copy(alpha = 0.2f) else GunmetalSurface)
                                                .clickable { viewModel.setPeakingSensitivity(sens) }
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = sens.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (active) LaserCyan else SlateSecondary
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (state.isAutoFocus) LaserCyan.copy(alpha = 0.2f) else ShutterAmber.copy(alpha = 0.25f))
                                            .clickable { viewModel.toggleAutoFocus() }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (state.isAutoFocus) "AF" else "MF",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (state.isAutoFocus) LaserCyan else ShutterAmber
                                        )
                                    }
                                }
                            }
                            if (state.capabilities.supportsManualFocus) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("∞", style = TelemetryTextStyle, color = SlateSecondary)
                                    Slider(
                                        value = state.manualFocusNormalized,
                                        onValueChange = viewModel::setManualFocus,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 8.dp),
                                        colors = SliderDefaults.colors(
                                            thumbColor = ShutterAmber,
                                            activeTrackColor = ShutterAmber,
                                            inactiveTrackColor = SteelBorder
                                        )
                                    )
                                    Text("MACRO", style = MaterialTheme.typography.labelSmall, color = SlateSecondary)
                                }
                            } else {
                                Text(
                                    text = "Continuous AF active (Tap viewfinder to lock focus + exposure)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SlateSecondary
                                )
                            }
                        }
                    }
                    ProDialCategory.WB -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(ElevatedDialSurface.copy(alpha = 0.92f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                WhiteBalancePreset.entries.forEach { wb ->
                                    val selected = wb == state.wbPreset
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) ShutterAmber else GunmetalSurface)
                                            .clickable { viewModel.setWhiteBalancePreset(wb) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = if (wb == WhiteBalancePreset.CUSTOM_KELVIN) "${state.customKelvin}K" else wb.shortLabel,
                                            style = TelemetryTextStyle.copy(fontSize = 11.sp),
                                            color = if (selected) Color.Black else TitaniumWhite
                                        )
                                    }
                                }
                            }
                            if (state.wbPreset == WhiteBalancePreset.CUSTOM_KELVIN) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("2200K", style = MaterialTheme.typography.labelSmall, color = ShutterAmber)
                                    Slider(
                                        value = state.customKelvin.toFloat(),
                                        onValueChange = { viewModel.setCustomKelvin(it.roundToInt()) },
                                        valueRange = 2200f..9500f,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 8.dp),
                                        colors = SliderDefaults.colors(
                                            thumbColor = ShutterAmber,
                                            activeTrackColor = LaserCyan
                                        )
                                    )
                                    Text("9500K", style = MaterialTheme.typography.labelSmall, color = LaserCyan)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("GRN", style = MaterialTheme.typography.labelSmall, color = LevelEmerald)
                                    Slider(
                                        value = state.wbTint,
                                        onValueChange = viewModel::setWbTint,
                                        valueRange = -0.5f..0.5f,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 8.dp),
                                        colors = SliderDefaults.colors(
                                            thumbColor = ShutterAmber,
                                            activeTrackColor = ShutterAmber
                                        )
                                    )
                                    Text("MAG", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF66B2))
                                }
                            }
                        }
                    }
                    ProDialCategory.PROFILE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(ElevatedDialSurface.copy(alpha = 0.92f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ColorProfile.entries.forEach { profile ->
                                    val selected = profile == state.colorProfile
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) ShutterAmber else GunmetalSurface)
                                            .border(1.dp, if (selected) ShutterAmber else SteelBorder, RoundedCornerShape(10.dp))
                                            .clickable { viewModel.setColorProfile(profile) }
                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = profile.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                            color = if (selected) Color.Black else TitaniumWhite
                                        )
                                    }
                                }
                            }
                            Text(
                                text = state.colorProfile.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateSecondary
                            )
                        }
                    }
                    null -> Unit
                }
            }

            // Full Pro Parameter Bar (Shutter, ISO, Aperture, EV, Focus, WB, Color Grade)
            if (state.shootingMode != ShootingMode.AUTO) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ProParamPill(
                        label = "S",
                        value = ExposureCalculator.formatShutterNs(
                            if (state.isAutoShutter) state.telemetry.liveExposureNs else state.manualExposureNs
                        ),
                        selected = state.activeDial == ProDialCategory.SHUTTER,
                        isAuto = state.isAutoShutter,
                        onClick = { viewModel.selectProDial(ProDialCategory.SHUTTER) }
                    )
                    ProParamPill(
                        label = "ISO",
                        value = "${if (state.isAutoIso) state.telemetry.liveIso else state.manualIso}",
                        selected = state.activeDial == ProDialCategory.ISO,
                        isAuto = state.isAutoIso,
                        onClick = { viewModel.selectProDial(ProDialCategory.ISO) }
                    )
                    ProParamPill(
                        label = "f/",
                        value = String.format(Locale.US, "%.1f", state.selectedAperture),
                        selected = state.activeDial == ProDialCategory.APERTURE,
                        isAuto = false,
                        onClick = { viewModel.selectProDial(ProDialCategory.APERTURE) }
                    )
                    ProParamPill(
                        label = "EV",
                        value = String.format(Locale.US, "%+.1f", state.evCompensationSteps * state.capabilities.evStep),
                        selected = state.activeDial == ProDialCategory.EV,
                        isAuto = false,
                        onClick = { viewModel.selectProDial(ProDialCategory.EV) }
                    )
                    ProParamPill(
                        label = "FOC",
                        value = if (state.isAutoFocus) "AF-C" else "MF",
                        selected = state.activeDial == ProDialCategory.FOCUS,
                        isAuto = state.isAutoFocus,
                        onClick = { viewModel.selectProDial(ProDialCategory.FOCUS) }
                    )
                    ProParamPill(
                        label = "WB",
                        value = if (state.wbPreset == WhiteBalancePreset.CUSTOM_KELVIN) "${state.customKelvin}K" else state.wbPreset.shortLabel,
                        selected = state.activeDial == ProDialCategory.WB,
                        isAuto = state.wbPreset == WhiteBalancePreset.AUTO,
                        onClick = { viewModel.selectProDial(ProDialCategory.WB) }
                    )
                    ProParamPill(
                        label = "LUT",
                        value = state.colorProfile.shortLabel,
                        selected = state.activeDial == ProDialCategory.PROFILE,
                        isAuto = false,
                        onClick = { viewModel.selectProDial(ProDialCategory.PROFILE) }
                    )
                }
            } else {
                // Quick Optical Color Science Ribbon in AUTO mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ColorProfile.entries.forEach { profile ->
                        val selected = profile == state.colorProfile
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) ShutterAmber.copy(alpha = 0.2f) else ElevatedDialSurface)
                                .border(
                                    1.dp,
                                    if (selected) ShutterAmber else SteelBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { viewModel.setColorProfile(profile) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = profile.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) ShutterAmber else SlateSecondary
                            )
                        }
                    }
                }
            }

            // AUTO vs PRO Mode Selector Row (AUTO | P · A · S · M)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShootingMode.entries.forEach { mode ->
                    val selected = mode == state.shootingMode
                    val labelText = if (mode == ShootingMode.AUTO) "AUTO" else "PRO ${mode.code}"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) ShutterAmber.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.setShootingMode(mode)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (mode == ShootingMode.AUTO) "AUTO" else mode.code,
                            style = TelemetryTextStyle.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 13.sp
                            ),
                            color = if (selected) ShutterAmber else SlateSecondary
                        )
                    }
                    if (mode == ShootingMode.AUTO) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .width(1.dp)
                                .height(14.dp)
                                .background(SteelBorder)
                        )
                        Text(
                            text = "PRO",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.shootingMode != ShootingMode.AUTO) ShutterAmber else SlateMuted,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                }
            }

            // Primary Shutter Deck
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .testTag("gallery_button")
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ElevatedDialSurface)
                        .border(1.5.dp, SteelBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenGallery),
                    contentAlignment = Alignment.Center
                ) {
                    val lastItem = state.lastCapturedItem
                    if (lastItem != null && !lastItem.isRawDng) {
                        AsyncImage(
                            model = lastItem.uri,
                            contentDescription = stringResource(R.string.open_gallery),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = stringResource(R.string.open_gallery),
                            tint = TitaniumWhite,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .testTag("shutter_button")
                        .size(78.dp)
                        .clip(CircleShape)
                        .border(3.dp, TitaniumWhite, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.isCapturing) ShutterAmber.copy(alpha = 0.55f)
                            else if (state.countdownRemaining > 0) LaserCyan
                            else ShutterAmber
                        )
                        .clickable(enabled = state.isCameraReady && !state.isCapturing) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.triggerShutter()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isCapturing) {
                        CircularProgressIndicator(
                            color = ObsidianVoid,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .testTag("switch_lens_button")
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(ElevatedDialSurface)
                        .border(1.5.dp, SteelBorder, CircleShape)
                        .clickable(onClick = viewModel::flipFrontBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Cameraswitch,
                        contentDescription = stringResource(R.string.switch_camera),
                        tint = TitaniumWhite,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ProParamPill(
    label: String,
    value: String,
    selected: Boolean,
    isAuto: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) ShutterAmber.copy(alpha = 0.16f) else ElevatedDialSurface)
            .border(
                1.dp,
                when {
                    selected -> ShutterAmber
                    isAuto -> SteelBorder
                    else -> LaserCyan.copy(alpha = 0.45f)
                },
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = if (selected) ShutterAmber else SlateMuted
        )
        Text(
            text = value,
            style = TelemetryTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = if (selected) ShutterAmber else if (isAuto) SlateSecondary else TitaniumWhite
        )
    }
}

@Composable
private fun ViewfinderToggleChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = ShutterAmber,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (active) activeColor.copy(alpha = 0.22f)
                else GunmetalSurface.copy(alpha = 0.7f)
            )
            .border(
                1.dp,
                if (active) activeColor.copy(alpha = 0.85f) else SteelBorder.copy(alpha = 0.6f),
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) activeColor else SlateSecondary,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) TitaniumWhite else SlateSecondary
        )
    }
}

@Composable
private fun CameraPermissionGate(
    showSettingsHint: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(GunmetalSurface)
                .border(1.dp, SteelBorder, RoundedCornerShape(24.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(ShutterAmber.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    tint = ShutterAmber,
                    modifier = Modifier.size(34.dp)
                )
            }

            Text(
                text = stringResource(R.string.camera_permission_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TitaniumWhite,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.camera_permission_rationale),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateSecondary,
                textAlign = TextAlign.Center
            )

            Button(
                onClick = onRequestPermission,
                modifier = Modifier
                    .testTag("enable_camera_button")
                    .fillMaxWidth()
                    .height(50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShutterAmber,
                    contentColor = ObsidianVoid
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.grant_camera_permission),
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (showSettingsHint) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.open_settings),
                        color = TitaniumWhite
                    )
                }
            }
        }
    }
}
