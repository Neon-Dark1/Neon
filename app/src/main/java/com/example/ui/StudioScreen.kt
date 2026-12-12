package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.R
import com.example.data.CodecSupportStatus
import com.example.data.FpsOption
import com.example.data.GradingControlId
import com.example.data.GradingParams
import com.example.data.SourceVideoInfo
import com.example.data.ToneCurve
import com.example.data.UiState
import com.example.export.ExportProgressState
import com.example.gl.SdrToHdr10Effect
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioBackground
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCard
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.StudioErrorRed
import com.example.ui.theme.StudioErrorSurface
import com.example.ui.theme.StudioHdrYellow
import com.example.ui.theme.StudioMint
import com.example.ui.theme.StudioMintDim
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioTitleRed
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun StudioScreen(
    videoUri: Uri,
    viewModel: StudioViewModel,
    onBack: () -> Unit,
    onViewClips: () -> Unit
) {
    val context = LocalContext.current
    val sourceState by viewModel.sourceState.collectAsStateWithLifecycle()
    val gradingParams by viewModel.gradingParams.collectAsStateWithLifecycle()
    val codecSupport by viewModel.codecSupport.collectAsStateWithLifecycle()
    val isHdrDisplay by viewModel.isHdrDisplay.collectAsStateWithLifecycle()
    val activeInfoMeta by viewModel.activeInfoMeta.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()

    var showMetadataSheet by remember { mutableStateOf(false) }
    var playingExportedUri by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Proceed with foreground service regardless of notification permission result
        viewModel.startExport()
    }

    LaunchedEffect(videoUri) {
        viewModel.loadVideo(videoUri)
    }

    Scaffold(
        containerColor = StudioBackground,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
            ) {
                StudioTopBar(
                    sourceState = sourceState,
                    onBack = onBack
                )

                when (val state = sourceState) {
                    is UiState.Loading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            LoadingSkeletonCard(heightDp = 200)
                            LoadingSkeletonCard(heightDp = 120)
                            LoadingSkeletonCard(heightDp = 240)
                        }
                    }

                    is UiState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            FriendlyErrorCard(
                                message = state.message,
                                onRetry = { viewModel.retryLoad() }
                            )
                        }
                    }

                    is UiState.Empty -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No video selected.", color = StudioTextSecondary)
                        }
                    }

                    is UiState.Success -> {
                        StudioEditorContent(
                            info = state.data,
                            gradingParams = gradingParams,
                            codecSupport = codecSupport,
                            isHdrDisplay = isHdrDisplay,
                            viewModel = viewModel,
                            onExportClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        viewModel.startExport()
                                    } else {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                } else {
                                    viewModel.startExport()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    activeInfoMeta?.let { meta ->
        GradingInfoBottomSheet(
            meta = meta,
            onDismiss = { viewModel.dismissControlInfo() }
        )
    }

    when (val exp = exportState) {
        is ExportProgressState.Exporting -> {
            ExportProgressDialog(
                progressPercent = exp.progressPercent,
                stageLabel = exp.stageLabel,
                onCancel = { viewModel.cancelExport() }
            )
        }

        is ExportProgressState.Done -> {
            ExportDoneBottomSheet(
                clip = exp.clip,
                metadata = exp.technicalMetadata,
                onPlay = {
                    playingExportedUri = exp.clip.uri to exp.clip.displayName
                },
                onInspectMetadata = { showMetadataSheet = true },
                onStayInStudio = { viewModel.dismissExportSheet() },
                onViewClips = {
                    viewModel.dismissExportSheet()
                    onViewClips()
                },
                onDismiss = { viewModel.dismissExportSheet() }
            )

            if (showMetadataSheet) {
                MetadataInspectorSheet(
                    fileName = exp.clip.displayName,
                    metadata = exp.technicalMetadata,
                    onDismiss = { showMetadataSheet = false }
                )
            }
        }

        is ExportProgressState.Failed -> {
            androidx.compose.ui.window.Dialog(onDismissRequest = { viewModel.dismissExportSheet() }) {
                FriendlyErrorCard(
                    message = exp.message,
                    onRetry = {
                        viewModel.dismissExportSheet()
                        viewModel.startExport()
                    }
                )
            }
        }

        ExportProgressState.Idle -> Unit
    }

    playingExportedUri?.let { (uri, name) ->
        val ratio = (sourceState as? UiState.Success)?.data?.let {
            it.width.toFloat() / it.height.coerceAtLeast(1).toFloat()
        } ?: (16f / 9f)
        ClipPlayerDialog(
            uri = uri,
            title = name,
            aspectRatio = ratio,
            onDismiss = { playingExportedUri = null }
        )
    }
}

@Composable
private fun StudioTopBar(
    sourceState: UiState<SourceVideoInfo>,
    onBack: () -> Unit
) {
    Surface(
        color = StudioBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("studio_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = StudioTextPrimary
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Column(modifier = Modifier.weight(1f)) {
                StudioTitleWithUnderline(
                    title = stringResource(R.string.studio_title),
                    underlineWidthDp = 56
                )
                if (sourceState is UiState.Success) {
                    val info = sourceState.data
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${info.displayName} · ${formatDuration(info.durationMs)} · ${info.resolutionLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun StudioEditorContent(
    info: SourceVideoInfo,
    gradingParams: GradingParams,
    codecSupport: CodecSupportStatus,
    isHdrDisplay: Boolean,
    viewModel: StudioViewModel,
    onExportClick: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val hdrEffect = remember(info.uri, isHdrDisplay) {
        SdrToHdr10Effect(
            isPreviewToneMapped = !isHdrDisplay,
            paramsProvider = { viewModel.gradingParams.value }
        )
    }

    val originalPlayer = remember(info.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(info.uri))
            repeatMode = Player.REPEAT_MODE_ALL
            prepare()
        }
    }

    val hdrPlayer = remember(info.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(info.uri))
            setVideoEffects(listOf(hdrEffect))
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ALL
            prepare()
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    val totalDurationMs = info.durationMs.coerceAtLeast(1L)

    // Keep shader uniforms updated live when sliders move
    LaunchedEffect(gradingParams) {
        hdrEffect.updateParams(gradingParams)
        if (!isPlaying) {
            // Re-render current paused frame with updated shader uniforms
            hdrPlayer.seekTo(hdrPlayer.currentPosition)
        }
    }

    // Synced playback position polling
    LaunchedEffect(originalPlayer, hdrPlayer, isPlaying) {
        while (true) {
            val pos = originalPlayer.currentPosition.coerceIn(0L, totalDurationMs)
            currentPositionMs = pos
            if (isPlaying && abs(hdrPlayer.currentPosition - pos) > 85L) {
                hdrPlayer.seekTo(pos)
            }
            delay(180L)
        }
    }

    DisposableEffect(lifecycleOwner, originalPlayer, hdrPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                originalPlayer.pause()
                hdrPlayer.pause()
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            originalPlayer.release()
            hdrPlayer.release()
        }
    }

    val previewAspect = (info.width.toFloat() / info.height.coerceAtLeast(1).toFloat())
        .coerceIn(0.65f, 1.85f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Side-by-side preview panels
        SectionLabel(text = "Dual Monitor Preview")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PreviewPane(
                label = stringResource(R.string.preview_original_label),
                isHdr = false,
                aspectRatio = previewAspect,
                player = originalPlayer,
                modifier = Modifier.weight(1f)
            )
            PreviewPane(
                label = "HDR10 · ${gradingParams.peakBrightnessNits.toInt()} nits",
                isHdr = true,
                aspectRatio = previewAspect,
                player = hdrPlayer,
                modifier = Modifier.weight(1f)
            )
        }

        if (!isHdrDisplay) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StudioCardElevated,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "SDR display detected · showing tone-mapped HDR10 approximation. Export still writes full ST 2084 PQ BT.2020.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioTextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Synced playback transport bar
        StudioCardContainer {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = StudioMint,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (isPlaying) {
                                originalPlayer.pause()
                                hdrPlayer.pause()
                                isPlaying = false
                            } else {
                                hdrPlayer.seekTo(originalPlayer.currentPosition)
                                originalPlayer.play()
                                hdrPlayer.play()
                                isPlaying = true
                            }
                        }
                        .testTag("studio_play_pause_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = StudioBackground,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Slider(
                        value = currentPositionMs.toFloat().coerceIn(0f, totalDurationMs.toFloat()),
                        onValueChange = { pos ->
                            val target = pos.toLong()
                            currentPositionMs = target
                            originalPlayer.seekTo(target)
                            hdrPlayer.seekTo(target)
                        },
                        valueRange = 0f..totalDurationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = StudioMint,
                            activeTrackColor = StudioMint,
                            inactiveTrackColor = StudioBorder
                        ),
                        modifier = Modifier.testTag("studio_seek_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDuration(currentPositionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary
                        )
                        Text(
                            text = formatDuration(totalDurationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary
                        )
                    }
                }
            }
        }

        // 2. SDR-to-HDR Curve Selector
        SectionLabel(text = "SDR-to-HDR Tone Curve")
        StudioCardContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToneCurve.entries.forEach { curve ->
                    val selected = gradingParams.curve == curve
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) StudioMintDim else StudioCardElevated,
                        border = BorderStroke(1.dp, if (selected) StudioMint else StudioBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { viewModel.selectCurve(curve) }
                            .testTag("curve_${curve.name.lowercase(Locale.US)}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = curve.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) StudioMint else StudioTextPrimary
                            )
                            Text(
                                text = curve.shortDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioTextSecondary
                            )
                        }
                    }
                }
            }
        }

        // 3. Grading Sliders + Reset button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionLabel(text = "Manual Grading Controls")
            OutlinedButton(
                onClick = { viewModel.resetGrading() },
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, StudioBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = StudioTextPrimary),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("reset_grading_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = StudioMint,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.reset_button), style = MaterialTheme.typography.labelLarge)
            }
        }

        StudioCardContainer {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GradingSliderRow(
                    title = "Target Peak Brightness",
                    value = gradingParams.peakBrightnessNits,
                    formattedValue = "${gradingParams.peakBrightnessNits.toInt()} nits",
                    range = 400f..1000f,
                    onValueChange = viewModel::updatePeakBrightness,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.PEAK_BRIGHTNESS) },
                    testTag = "slider_peak_brightness"
                )
                GradingSliderRow(
                    title = "Diffuse White",
                    value = gradingParams.diffuseWhiteNits,
                    formattedValue = "${gradingParams.diffuseWhiteNits.toInt()} nits",
                    range = 80f..300f,
                    onValueChange = viewModel::updateDiffuseWhite,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.DIFFUSE_WHITE) },
                    testTag = "slider_diffuse_white"
                )
                GradingSliderRow(
                    title = "Gamma",
                    value = gradingParams.gamma,
                    formattedValue = String.format(Locale.US, "%.2f", gradingParams.gamma),
                    range = 1.50f..2.80f,
                    onValueChange = viewModel::updateGamma,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.GAMMA) },
                    testTag = "slider_gamma"
                )
                GradingSliderRow(
                    title = "Exposure",
                    value = gradingParams.exposure,
                    formattedValue = String.format(Locale.US, "%.2fx", gradingParams.exposure),
                    range = 0.50f..2.00f,
                    onValueChange = viewModel::updateExposure,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.EXPOSURE) },
                    testTag = "slider_exposure"
                )
                GradingSliderRow(
                    title = "Contrast",
                    value = gradingParams.contrast,
                    formattedValue = String.format(Locale.US, "%.2fx", gradingParams.contrast),
                    range = 0.50f..1.50f,
                    onValueChange = viewModel::updateContrast,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.CONTRAST) },
                    testTag = "slider_contrast"
                )
                GradingSliderRow(
                    title = "Saturation",
                    value = gradingParams.saturation,
                    formattedValue = String.format(Locale.US, "%.2fx", gradingParams.saturation),
                    range = 0.00f..2.00f,
                    onValueChange = viewModel::updateSaturation,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.SATURATION) },
                    testTag = "slider_saturation"
                )
                GradingSliderRow(
                    title = "Highlights",
                    value = gradingParams.highlights,
                    formattedValue = String.format(Locale.US, "%+.2f", gradingParams.highlights),
                    range = -1.00f..1.00f,
                    onValueChange = viewModel::updateHighlights,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.HIGHLIGHTS) },
                    testTag = "slider_highlights"
                )
                GradingSliderRow(
                    title = "Shadows",
                    value = gradingParams.shadows,
                    formattedValue = String.format(Locale.US, "%+.2f", gradingParams.shadows),
                    range = -1.00f..1.00f,
                    onValueChange = viewModel::updateShadows,
                    onInfoClick = { viewModel.openControlInfo(GradingControlId.SHADOWS) },
                    testTag = "slider_shadows"
                )
            }
        }

        // 4. Output Frame Rate Selector
        SectionLabel(text = "Output Frame Rate")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FpsOption.entries.forEach { option ->
                val selected = gradingParams.fpsOption == option
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = if (selected) StudioMintDim else StudioCard,
                    border = BorderStroke(1.dp, if (selected) StudioMint else StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .clickable { viewModel.selectFps(option) }
                        .testTag("fps_${option.name.lowercase(Locale.US)}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (option == FpsOption.ORIGINAL) "Original (${info.frameRate})" else option.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) StudioMint else StudioTextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 5. Hardware HEVC Main10 Support Banner + Export Button
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (codecSupport.isSupported) StudioCardElevated else StudioErrorSurface,
            border = BorderStroke(1.dp, if (codecSupport.isSupported) StudioBorder else StudioTitleRed),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (codecSupport.isSupported) Icons.Rounded.CheckCircle else Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = if (codecSupport.isSupported) StudioMint else StudioErrorRed,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (codecSupport.isSupported) {
                        "Hardware HEVC Main10 ready (${codecSupport.codecName ?: "HW"})"
                    } else {
                        codecSupport.reason ?: "Hardware HEVC Main10 unsupported at this resolution/FPS."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (codecSupport.isSupported) StudioTextSecondary else StudioTextPrimary
                )
            }
        }

        Button(
            onClick = onExportClick,
            enabled = codecSupport.isSupported,
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = StudioMint,
                contentColor = StudioBackground,
                disabledContainerColor = StudioCardElevated,
                disabledContentColor = StudioTextMuted
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("export_hdr10_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.FileUpload,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.export_button),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun PreviewPane(
    label: String,
    isHdr: Boolean,
    aspectRatio: Float,
    player: ExoPlayer,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = StudioCard,
        border = BorderStroke(1.dp, if (isHdr) StudioHdrYellow.copy(alpha = 0.55f) else StudioBorder)
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (isHdr) StudioHdrYellow else StudioTextSecondary,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspectRatio)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            player.setVideoTextureView(tv)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun GradingSliderRow(
    title: String,
    value: Float,
    formattedValue: String,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onInfoClick: () -> Unit,
    testTag: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = StudioTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = onInfoClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.cd_info),
                        tint = StudioTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = formattedValue,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = StudioMint
                )
            )
        }

        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = StudioMint,
                activeTrackColor = StudioMint,
                inactiveTrackColor = StudioBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}
