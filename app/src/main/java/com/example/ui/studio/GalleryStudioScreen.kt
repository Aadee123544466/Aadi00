package com.example.ui.studio

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.camera.model.CapturedMediaItem
import com.example.camera.model.ColorProfile
import com.example.camera.model.ExifMetadataInfo
import com.example.ui.camera.LiveRgbHistogramCard
import com.example.ui.theme.ElevatedDialSurface
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ShutterAmber
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.TelemetryTextStyle
import com.example.ui.theme.TitaniumWhite
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun GalleryStudioScreen(
    viewModel: StudioViewModel,
    onNavigateBackToCamera: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshGallery()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.openExternalUri(uri)
        }
    }

    if (state.selectedItem != null) {
        BackHandler { viewModel.closeDetail() }
        ProStudioEditorView(
            state = state,
            onBack = viewModel::closeDetail,
            onUpdateParams = viewModel::updateParams,
            onApplyOfflineAi = viewModel::applyOfflineAiGrade,
            onApplyCloudAi = viewModel::applyCloudAiGrade,
            onDismissAiError = viewModel::dismissAiError,
            onReset = viewModel::resetParams,
            onExport = viewModel::exportFullResolution,
            onDelete = viewModel::deleteSelectedItem,
            onShowExif = { viewModel.setShowExifDialog(true) },
            onDismissExif = { viewModel.setShowExifDialog(false) }
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianVoid)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onNavigateBackToCamera,
                        modifier = Modifier
                            .testTag("studio_back_button")
                            .size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Camera",
                            tint = TitaniumWhite
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "ARcam Darkroom",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TitaniumWhite
                        )
                        Text(
                            text = "${state.mediaItems.size} captures in Pictures/ARcam",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .testTag("import_photo_button")
                        .clip(RoundedCornerShape(10.dp))
                        .background(ElevatedDialSurface)
                        .border(1.dp, SteelBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.import_photo),
                        tint = ShutterAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Import",
                        style = MaterialTheme.typography.labelLarge,
                        color = TitaniumWhite
                    )
                }
            }

            if (state.isLoadingList) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ShutterAmber)
                }
            } else if (state.mediaItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = SlateMuted,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = "No Captures Yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = TitaniumWhite
                        )
                        Text(
                            text = "Shoot in RAW DNG, JPEG 100%, MFNR, or HDR+ from the viewfinder, or import any photo to grade and inspect EXIF telemetry.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateSecondary,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onNavigateBackToCamera,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ShutterAmber,
                                contentColor = ObsidianVoid
                            )
                        ) {
                            Text("Open Viewfinder")
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 114.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.mediaItems, key = { it.uri.toString() }) { item ->
                        MediaGridTile(item = item, onClick = { viewModel.selectMediaItem(item) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaGridTile(
    item: CapturedMediaItem,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(ElevatedDialSurface)
            .border(1.dp, SteelBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        if (item.isRawDng) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(GunmetalSurface),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "RAW",
                        style = MaterialTheme.typography.titleMedium,
                        color = ShutterAmber
                    )
                    Text(
                        text = ".DNG",
                        style = TelemetryTextStyle,
                        color = SlateSecondary
                    )
                }
            }
        } else {
            AsyncImage(
                model = item.uri,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Format badge pill
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ObsidianVoid.copy(alpha = 0.78f))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = if (item.isRawDng) "DNG" else "JPG",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = if (item.isRawDng) ShutterAmber else LaserCyan
            )
        }
    }
}

@Composable
private fun ProStudioEditorView(
    state: StudioUiState,
    onBack: () -> Unit,
    onUpdateParams: ((com.example.camera.model.PostProcessParams) -> com.example.camera.model.PostProcessParams) -> Unit,
    onApplyOfflineAi: () -> Unit,
    onApplyCloudAi: () -> Unit,
    onDismissAiError: () -> Unit,
    onReset: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onShowExif: () -> Unit,
    onDismissExif: () -> Unit
) {
    var splitFraction by remember { mutableFloatStateOf(1.0f) } // 1.0 = full graded view; drag for split compare
    var activeAdjustTab by remember { mutableIntStateOf(0) } // 0=Profiles, 1=Light, 2=Color/Sharp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        // Editor Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TitaniumWhite)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onShowExif, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Info, contentDescription = "EXIF Inspector", tint = LaserCyan)
                }
                IconButton(onClick = onReset, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.RestartAlt, contentDescription = "Reset Edits", tint = SlateSecondary)
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Photo", tint = SlateSecondary)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Button(
                    onClick = onExport,
                    enabled = !state.isSavingExport && state.originalPreview != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShutterAmber,
                        contentColor = ObsidianVoid
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (state.isSavingExport) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianVoid)
                    } else {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("100%", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Photo Stage with Interactive Split Before/After Wipe
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
                .clipToBounds()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        splitFraction = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 1.0f)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val orig = state.originalPreview
            val edited = state.editedPreview ?: orig

            if (orig != null && edited != null) {
                val origImg = remember(orig) { orig.asImageBitmap() }
                val editImg = remember(edited) { edited.asImageBitmap() }

                // Base original bitmap
                Image(
                    bitmap = origImg,
                    contentDescription = "Original capture",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                // Clipped graded overlay up to splitFraction
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val splitX = size.width * splitFraction
                    clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                        // Scale fit inside canvas
                        val scale = minOf(size.width / editImg.width, size.height / editImg.height)
                        val drawW = (editImg.width * scale).roundToInt()
                        val drawH = (editImg.height * scale).roundToInt()
                        val left = ((size.width - drawW) / 2f).roundToInt()
                        val top = ((size.height - drawH) / 2f).roundToInt()
                        drawImage(
                            image = editImg,
                            dstOffset = androidx.compose.ui.unit.IntOffset(left, top),
                            dstSize = androidx.compose.ui.unit.IntSize(drawW, drawH)
                        )
                    }
                    if (splitFraction < 0.99f) {
                        drawLine(
                            color = ShutterAmber,
                            start = Offset(splitX, 0f),
                            end = Offset(splitX, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            } else {
                Text(
                    text = if (state.selectedItem?.isRawDng == true) {
                        "RAW .DNG file stored in Pictures/ARcam.\nInspect EXIF sensor metadata via (i)."
                    } else "Loading image...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }

            LiveRgbHistogramCard(
                histogram = state.histogram,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )

            if (state.aiErrorMessage != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GunmetalSurface.copy(alpha = 0.94f))
                        .border(1.dp, com.example.ui.theme.ClippingRed, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = state.aiErrorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TitaniumWhite,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onApplyOfflineAi) {
                        Text("Offline AI", color = LaserCyan)
                    }
                    TextButton(onClick = onApplyCloudAi) {
                        Text("Retry", color = ShutterAmber)
                    }
                    TextButton(onClick = onDismissAiError) {
                        Text("Dismiss", color = SlateSecondary)
                    }
                }
            } else if (state.statusMessage != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(GunmetalSurface.copy(alpha = 0.88f))
                        .border(1.dp, ShutterAmber, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(state.statusMessage, style = TelemetryTextStyle, color = TitaniumWhite)
                }
            }
        }

        // Studio Grading Controls Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GunmetalSurface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Hybrid AI Mastering Strip (Offline Neural + Cloud Gemini)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("offline_ai_master_button")
                        .clip(RoundedCornerShape(10.dp))
                        .background(LaserCyan.copy(alpha = 0.14f))
                        .border(1.dp, LaserCyan.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .clickable(enabled = state.originalPreview != null && !state.isProcessingEdit, onClick = onApplyOfflineAi)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${stringResource(R.string.offline_ai_master)} Grade",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = LaserCyan
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cloud_ai_master_button")
                        .clip(RoundedCornerShape(10.dp))
                        .background(com.example.ui.theme.LevelEmerald.copy(alpha = 0.14f))
                        .border(1.dp, com.example.ui.theme.LevelEmerald.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .clickable(enabled = state.originalPreview != null && !state.isProcessingEdit, onClick = onApplyCloudAi)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = stringResource(R.string.cloud_ai_master),
                        tint = com.example.ui.theme.LevelEmerald,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${stringResource(R.string.cloud_ai_master)} Grade",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = com.example.ui.theme.LevelEmerald
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Profiles", "Tone", "Color & Detail").forEachIndexed { idx, label ->
                        val selected = activeAdjustTab == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) ShutterAmber else ElevatedDialSurface)
                                .clickable { activeAdjustTab = idx }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                color = if (selected) ObsidianVoid else TitaniumWhite
                            )
                        }
                    }
                }
                Text(
                    text = if (splitFraction < 0.99f) "COMPARE" else "DRAG SPLIT",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            when (activeAdjustTab) {
                0 -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ColorProfile.entries.forEach { prof ->
                            val selected = state.editParams.profile == prof
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) ShutterAmber.copy(alpha = 0.22f) else ElevatedDialSurface)
                                    .border(1.dp, if (selected) ShutterAmber else SteelBorder, RoundedCornerShape(10.dp))
                                    .clickable { onUpdateParams { it.copy(profile = prof) } }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = prof.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ShutterAmber else TitaniumWhite
                                )
                            }
                        }
                    }
                }
                1 -> {
                    StudioSliderRow(
                        label = "Exposure",
                        valueText = String.format(Locale.US, "%+.2f EV", state.editParams.exposureEv),
                        value = state.editParams.exposureEv,
                        range = -2f..2f,
                        onChange = { v -> onUpdateParams { it.copy(exposureEv = v) } }
                    )
                    StudioSliderRow(
                        label = "Contrast",
                        valueText = "${(state.editParams.contrast * 100).roundToInt()}",
                        value = state.editParams.contrast,
                        range = -0.6f..0.8f,
                        onChange = { v -> onUpdateParams { it.copy(contrast = v) } }
                    )
                    StudioSliderRow(
                        label = "Highlights",
                        valueText = "${(state.editParams.highlights * 100).roundToInt()}",
                        value = state.editParams.highlights,
                        range = -1f..1f,
                        onChange = { v -> onUpdateParams { it.copy(highlights = v) } }
                    )
                    StudioSliderRow(
                        label = "Shadows",
                        valueText = "${(state.editParams.shadows * 100).roundToInt()}",
                        value = state.editParams.shadows,
                        range = -1f..1f,
                        onChange = { v -> onUpdateParams { it.copy(shadows = v) } }
                    )
                    StudioSliderRow(
                        label = "Clarity",
                        valueText = "${(state.editParams.clarity * 100).roundToInt()}",
                        value = state.editParams.clarity,
                        range = -0.3f..0.6f,
                        onChange = { v -> onUpdateParams { it.copy(clarity = v) } }
                    )
                }
                2 -> {
                    StudioSliderRow(
                        label = "Temperature",
                        valueText = "${(state.editParams.temperature * 100).roundToInt()}",
                        value = state.editParams.temperature,
                        range = -1f..1f,
                        onChange = { v -> onUpdateParams { it.copy(temperature = v) } }
                    )
                    StudioSliderRow(
                        label = "Tint",
                        valueText = "${(state.editParams.tint * 100).roundToInt()}",
                        value = state.editParams.tint,
                        range = -1f..1f,
                        onChange = { v -> onUpdateParams { it.copy(tint = v) } }
                    )
                    StudioSliderRow(
                        label = "Vibrance",
                        valueText = "${(state.editParams.vibrance * 100).roundToInt()}",
                        value = state.editParams.vibrance,
                        range = -0.8f..1f,
                        onChange = { v -> onUpdateParams { it.copy(vibrance = v) } }
                    )
                    StudioSliderRow(
                        label = "Micro-Sharp",
                        valueText = "${(state.editParams.sharpen * 100).roundToInt()}%",
                        value = state.editParams.sharpen,
                        range = 0f..1f,
                        onChange = { v -> onUpdateParams { it.copy(sharpen = v) } }
                    )
                    StudioSliderRow(
                        label = "Denoise",
                        valueText = "${(state.editParams.denoise * 100).roundToInt()}%",
                        value = state.editParams.denoise,
                        range = 0f..0.45f,
                        onChange = { v -> onUpdateParams { it.copy(denoise = v) } }
                    )
                }
            }
        }
    }

    if (state.showExifDialog && state.exifInfo != null) {
        ExifInspectorDialog(exif = state.exifInfo!!, onDismiss = onDismissExif)
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = SlateSecondary,
            modifier = Modifier.width(88.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = ShutterAmber,
                activeTrackColor = ShutterAmber,
                inactiveTrackColor = SteelBorder
            )
        )
        Text(
            text = valueText,
            style = TelemetryTextStyle.copy(fontSize = 11.sp),
            color = LaserCyan,
            textAlign = TextAlign.End,
            modifier = Modifier.width(56.dp)
        )
    }
}

@Composable
private fun ExifInspectorDialog(
    exif: ExifMetadataInfo,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GunmetalSurface,
        titleContentColor = TitaniumWhite,
        textContentColor = SlateSecondary,
        title = {
            Text("EXIF & Sensor Telemetry", style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExifRow("File", exif.fileName)
                ExifRow("Format", exif.formatLabel)
                ExifRow("Resolution", "${exif.dimensions} (${exif.megapixels})")
                ExifRow("File Size", exif.fileSizeFormatted)
                ExifRow("Camera", exif.cameraMakeModel)
                ExifRow("Focal Length", exif.focalLength)
                ExifRow("Aperture", exif.aperture)
                ExifRow("Shutter Speed", exif.shutterSpeed)
                ExifRow("Sensitivity", exif.iso)
                ExifRow("Exposure Bias", exif.exposureBias)
                ExifRow("White Balance", exif.whiteBalance)
                ExifRow("Color Space", exif.colorSpace)
                ExifRow("Captured", exif.dateCaptured)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = ShutterAmber, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ExifRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = SlateSecondary)
        Spacer(modifier = Modifier.width(12.dp))
        Text(value, style = TelemetryTextStyle, color = TitaniumWhite, textAlign = TextAlign.End)
    }
}
