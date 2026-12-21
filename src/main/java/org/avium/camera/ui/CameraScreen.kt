/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Portrait
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timer10
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.avium.camera.R
import org.avium.camera.engine.CameraEngine
import org.avium.camera.engine.CameraEvent
import org.avium.camera.engine.CameraMode
import org.avium.camera.engine.CameraUiState
import org.avium.camera.engine.FlashOption
import org.avium.camera.engine.LaunchPurpose
import org.avium.camera.engine.MediaThumbnail
import org.avium.camera.engine.QrContentType
import org.avium.camera.engine.QrScanResult
import org.avium.camera.engine.RecordingState
import org.avium.camera.engine.TimerOption
import org.avium.camera.engine.ZoomPreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    engine: CameraEngine,
    onOpenGallery: (MediaThumbnail) -> Unit,
    onCancelIntent: () -> Unit,
    onConfirmPendingCapture: () -> Unit,
    onSaveLocationToggle: (Boolean) -> Unit = engine::setSaveLocation,
) {
    val state by engine.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showSettings by remember { mutableStateOf(false) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var showExposureControl by remember { mutableStateOf(false) }
    var exposureInteractionTick by remember { mutableIntStateOf(0) }
    var flipRotationCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(engine) {
        engine.events.collect { event ->
            when (event) {
                CameraEvent.ShutterFlash -> {
                    showShutterFlash = true
                    delay(110L)
                    showShutterFlash = false
                }
                is CameraEvent.ToastMessage -> {
                    Toast.makeText(context, context.getString(event.resId), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(state.mode, state.isFrontCamera) {
        focusPoint = null
        showExposureControl = false
    }

    LaunchedEffect(focusPoint, exposureInteractionTick) {
        if (focusPoint != null) {
            showExposureControl = state.isExposureSupported
            delay(3600L)
            focusPoint = null
            showExposureControl = false
        }
    }

    val pendingCapture = state.pendingIntentCapture
    if (pendingCapture != null) {
        CaptureReviewScreen(
            capture = pendingCapture,
            onRetake = { engine.discardPendingCapture() },
            onConfirm = onConfirmPendingCapture,
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        TopControlPillBar(
            state = state,
            onCycleFlash = engine::cycleFlash,
            onCycleTimer = engine::cycleTimer,
            onCycleAspectOrQuality = {
                if (state.mode == CameraMode.VIDEO) {
                    engine.cycleVideoQuality()
                } else {
                    engine.cycleAspectRatio()
                }
            },
            onToggleGrid = { engine.setShowGrid(!state.showGrid) },
            onOpenSettings = { showSettings = true },
            onCloseQr = onCancelIntent,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color.Black),
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom != 1f) {
                                engine.scaleZoomBy(zoom)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            focusPoint = offset
                            engine.focusAt(offset.x, offset.y)
                        }
                    },
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }.also { pv ->
                        engine.attachAndBind(lifecycleOwner, pv)
                    }
                },
            )

            if (state.showGrid && state.mode != CameraMode.QR) {
                RuleOfThirdsGrid(modifier = Modifier.fillMaxSize())
            }

            if (state.mode == CameraMode.QR) {
                QrReticleOverlay(modifier = Modifier.fillMaxSize())
            }

            val extBadge = state.activeExtensionLabel
            if (extBadge != null && state.recordingState == RecordingState.IDLE) {
                val badgeText = when (extBadge) {
                    "NIGHT" -> stringResource(R.string.badge_night)
                    "PORTRAIT" -> stringResource(R.string.badge_portrait)
                    else -> stringResource(R.string.badge_hdr)
                }
                val badgeIcon = when (extBadge) {
                    "NIGHT" -> Icons.Rounded.Nightlight
                    "PORTRAIT" -> Icons.Rounded.Portrait
                    else -> Icons.Rounded.AutoAwesome
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(14.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.88f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            focusPoint?.let { pt ->
                FocusRingIndicator(point = pt)
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showExposureControl && state.isExposureSupported && state.exposureMax > state.exposureMin,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp),
            ) {
                ExposurePillControl(
                    exposureIndex = state.exposureIndex,
                    minIndex = state.exposureMin,
                    maxIndex = state.exposureMax,
                    step = state.exposureStep,
                    onExposureChange = { idx ->
                        exposureInteractionTick += 1
                        engine.setExposureIndex(idx)
                    },
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = state.countdownSeconds > 0,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.32f))
                        .clickable { engine.cancelCountdown() },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AnimatedContent(
                            targetState = state.countdownSeconds,
                            label = "countdown",
                        ) { sec ->
                            Text(
                                text = sec.toString(),
                                style = MaterialTheme.typography.displayLarge,
                                color = Color.White,
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                        ) {
                            Text(
                                text = stringResource(R.string.countdown_cancel),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showShutterFlash,
                enter = fadeIn(tween(45)),
                exit = fadeOut(tween(110)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.65f))
                )
            }

            val qrResult = state.lastQrResult
            if (state.mode == CameraMode.QR && qrResult != null) {
                QrResultCard(
                    result = qrResult,
                    onDismiss = engine::dismissQrResult,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(14.dp),
                )
            } else if (state.mode == CameraMode.QR) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp, start = 20.dp, end = 20.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
                ) {
                    Text(
                        text = stringResource(R.string.qr_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            } else if (state.zoomPresets.size > 1) {
                ZoomPresetPillBar(
                    currentZoom = state.zoomRatio,
                    presets = state.zoomPresets,
                    onSelectZoom = engine::setZoomRatio,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp),
                )
            }
        }

        BottomControlDeck(
            state = state,
            flipRotationCount = flipRotationCount,
            onShutterClick = engine::onShutterPressed,
            onFlipCamera = {
                flipRotationCount += 1
                engine.flipCamera()
            },
            onPauseResumeVideo = engine::togglePauseResumeRecording,
            onVideoSnapshot = engine::captureVideoSnapshot,
            onGalleryClick = {
                state.latestMedia?.let(onOpenGallery)
            },
            onCancelIntent = onCancelIntent,
            onModeSelected = engine::selectMode,
        )
    }

    if (showSettings) {
        CameraSettingsSheet(
            state = state,
            onDismiss = { showSettings = false },
            onAspectRatioSelected = engine::setAspectRatio,
            onVideoQualitySelected = engine::setVideoQuality,
            onCapturePrioritySelected = engine::setCapturePriority,
            onShowGridChanged = engine::setShowGrid,
            onShutterSoundChanged = engine::setShutterSound,
            onMirrorSelfieChanged = engine::setMirrorSelfie,
            onSaveLocationChanged = onSaveLocationToggle,
            onHdrChanged = engine::setHdrEnabled,
        )
    }
}

@Composable
private fun TopControlPillBar(
    state: CameraUiState,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleAspectOrQuality: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseQr: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = state.recordingState != RecordingState.IDLE,
            label = "topBarState",
        ) { isRecording ->
            if (isRecording) {
                RecordingTimerPill(
                    durationMs = state.recordingDurationMs,
                    isPaused = state.recordingState == RecordingState.PAUSED,
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.86f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (state.launchPurpose == LaunchPurpose.QR_ONLY) {
                            IconButton(onClick = onCloseQr) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_close),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        if (state.hasFlashUnit) {
                            val displayedFlash = if (state.mode == CameraMode.VIDEO || state.mode == CameraMode.QR) {
                                if (state.flashOption == FlashOption.TORCH) FlashOption.TORCH else FlashOption.OFF
                            } else {
                                state.flashOption
                            }
                            val flashIcon = when (displayedFlash) {
                                FlashOption.OFF -> Icons.Rounded.FlashOff
                                FlashOption.AUTO -> Icons.Rounded.FlashAuto
                                FlashOption.ON -> Icons.Rounded.FlashOn
                                FlashOption.TORCH -> Icons.Rounded.FlashlightOn
                            }
                            val flashTint = if (displayedFlash == FlashOption.OFF) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                            IconButton(onClick = onCycleFlash) {
                                Icon(
                                    imageVector = flashIcon,
                                    contentDescription = stringResource(
                                        when (displayedFlash) {
                                            FlashOption.OFF -> R.string.flash_off
                                            FlashOption.AUTO -> R.string.flash_auto
                                            FlashOption.ON -> R.string.flash_on
                                            FlashOption.TORCH -> R.string.flash_torch
                                        }
                                    ),
                                    tint = flashTint,
                                )
                            }
                        }

                        if (state.mode != CameraMode.VIDEO && state.mode != CameraMode.QR) {
                            val timerIcon = when (state.timerOption) {
                                TimerOption.OFF -> Icons.Rounded.Timer
                                TimerOption.THREE -> Icons.Rounded.Timer3
                                TimerOption.TEN -> Icons.Rounded.Timer10
                            }
                            IconButton(onClick = onCycleTimer) {
                                Icon(
                                    imageVector = timerIcon,
                                    contentDescription = stringResource(
                                        when (state.timerOption) {
                                            TimerOption.OFF -> R.string.timer_off
                                            TimerOption.THREE -> R.string.timer_3s
                                            TimerOption.TEN -> R.string.timer_10s
                                        }
                                    ),
                                    tint = if (state.timerOption == TimerOption.OFF) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }
                        }

                        if (state.mode != CameraMode.QR) {
                            Surface(
                                onClick = onCycleAspectOrQuality,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = if (state.mode == CameraMode.VIDEO) {
                                        state.videoQuality.label
                                    } else {
                                        state.aspectRatio.label
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }

                            IconButton(onClick = onToggleGrid) {
                                Icon(
                                    imageVector = if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                                    contentDescription = stringResource(R.string.cd_grid),
                                    tint = if (state.showGrid) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }

                            IconButton(onClick = onOpenSettings) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = stringResource(R.string.cd_settings),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingTimerPill(
    durationMs: Long,
    isPaused: Boolean,
) {
    val infinite = rememberInfiniteTransition(label = "recPulse")
    val dotAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (isPaused) 0.35f else 0.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "recDotAlpha",
    )

    Surface(
        shape = CircleShape,
        color = if (isPaused) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color(0xFFB3261E)
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        if (isPaused) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                        else Color.White.copy(alpha = dotAlpha)
                    )
            )
            if (isPaused) {
                Text(
                    text = stringResource(R.string.status_paused),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.labelLarge,
                color = if (isPaused) MaterialTheme.colorScheme.onSecondaryContainer else Color.White,
            )
        }
    }
}

@Composable
private fun ZoomPresetPillBar(
    currentZoom: Float,
    presets: List<ZoomPreset>,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val closestIndex = presets.indices.minByOrNull { idx -> abs(presets[idx].ratio - currentZoom) } ?: 0

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.56f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            presets.forEachIndexed { index, preset ->
                val isSelected = index == closestIndex
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    label = "zoomBg",
                )
                val fgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                    label = "zoomFg",
                )
                val displayText = if (isSelected && abs(currentZoom - preset.ratio) > 0.15f) {
                    String.format(Locale.US, "%.1fx", currentZoom)
                } else {
                    preset.label
                }

                Surface(
                    onClick = { onSelectZoom(preset.ratio) },
                    shape = CircleShape,
                    color = bgColor,
                    modifier = Modifier.height(34.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = if (isSelected) 12.dp else 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = fgColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomControlDeck(
    state: CameraUiState,
    flipRotationCount: Int,
    onShutterClick: () -> Unit,
    onFlipCamera: () -> Unit,
    onPauseResumeVideo: () -> Unit,
    onVideoSnapshot: () -> Unit,
    onGalleryClick: () -> Unit,
    onCancelIntent: () -> Unit,
    onModeSelected: (CameraMode) -> Unit,
) {
    val flipRotation by animateFloatAsState(
        targetValue = flipRotationCount * 180f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "flipAnim",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(56.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    state.recordingState != RecordingState.IDLE -> {
                        Surface(
                            onClick = onPauseResumeVideo,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (state.recordingState == RecordingState.PAUSED) {
                                        Icons.Rounded.PlayArrow
                                    } else {
                                        Icons.Rounded.Pause
                                    },
                                    contentDescription = stringResource(
                                        if (state.recordingState == RecordingState.PAUSED) {
                                            R.string.cd_record_resume
                                        } else {
                                            R.string.cd_record_pause
                                        }
                                    ),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }
                    state.launchPurpose == LaunchPurpose.IMAGE_CAPTURE_INTENT ||
                        state.launchPurpose == LaunchPurpose.VIDEO_CAPTURE_INTENT -> {
                        Surface(
                            onClick = onCancelIntent,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_close),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }
                    state.launchPurpose == LaunchPurpose.QR_ONLY -> {
                        Spacer(modifier = Modifier.size(56.dp))
                    }
                    else -> {
                        GalleryThumbButton(
                            media = state.latestMedia,
                            onClick = onGalleryClick,
                        )
                    }
                }
            }

            ExpressiveShutterButton(
                mode = state.mode,
                recordingState = state.recordingState,
                isTorchOn = state.flashOption == FlashOption.TORCH && state.hasFlashUnit,
                enabled = state.isCameraReady && (!state.isCapturing || state.recordingState != RecordingState.IDLE),
                onClick = onShutterClick,
            )

            Box(
                modifier = Modifier.size(56.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    state.recordingState != RecordingState.IDLE -> {
                        if (state.canTakeVideoSnapshot) {
                            Surface(
                                onClick = onVideoSnapshot,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(56.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = stringResource(R.string.cd_snapshot),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                    }
                    state.hasFrontCamera && state.hasBackCamera && state.mode != CameraMode.QR -> {
                        Surface(
                            onClick = onFlipCamera,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Cameraswitch,
                                    contentDescription = stringResource(R.string.cd_flip_camera),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .rotate(flipRotation),
                                )
                            }
                        }
                    }
                }
            }
        }

        val showModeBar = state.recordingState == RecordingState.IDLE &&
            state.launchPurpose == LaunchPurpose.STANDARD

        AnimatedVisibility(
            visible = showModeBar,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            val modes = remember(state.isNightSupported, state.isPortraitSupported) {
                buildList {
                    if (state.isNightSupported) add(CameraMode.NIGHT)
                    if (state.isPortraitSupported) add(CameraMode.PORTRAIT)
                    add(CameraMode.PHOTO)
                    add(CameraMode.VIDEO)
                    add(CameraMode.QR)
                }
            }
            ModePillSelector(
                modes = modes,
                selectedMode = state.mode,
                onSelect = onModeSelected,
            )
        }
    }
}

@Composable
private fun ExpressiveShutterButton(
    mode: CameraMode,
    recordingState: RecordingState,
    isTorchOn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.89f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "shutterScale",
    )

    val isRecording = recordingState != RecordingState.IDLE
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 32.dp else 64.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "shutterInnerSize",
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 10.dp else 32.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "shutterCorner",
    )

    val innerColor by animateColorAsState(
        targetValue = when {
            mode == CameraMode.VIDEO -> Color(0xFFEF4444)
            mode == CameraMode.NIGHT -> MaterialTheme.colorScheme.tertiary
            mode == CameraMode.PORTRAIT -> MaterialTheme.colorScheme.primary
            mode == CameraMode.QR -> if (isTorchOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            else -> Color.White
        },
        label = "shutterColor",
    )

    val contentDesc = when {
        mode == CameraMode.VIDEO && isRecording -> stringResource(R.string.cd_record_stop)
        mode == CameraMode.VIDEO -> stringResource(R.string.cd_record_start)
        mode == CameraMode.QR -> stringResource(R.string.flash_torch)
        else -> stringResource(R.string.cd_shutter)
    }

    Box(
        modifier = Modifier
            .size(80.dp)
            .scale(pressScale)
            .clip(CircleShape)
            .border(
                width = 3.5.dp,
                color = if (isRecording) Color(0xFFEF4444).copy(alpha = 0.85f) else Color.White.copy(alpha = 0.92f),
                shape = CircleShape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = contentDesc,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor),
            contentAlignment = Alignment.Center,
        ) {
            if (mode == CameraMode.QR) {
                Icon(
                    imageVector = if (isTorchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.QrCodeScanner,
                    contentDescription = contentDesc,
                    tint = if (isTorchOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

@Composable
private fun GalleryThumbButton(
    media: MediaThumbnail?,
    onClick: () -> Unit,
) {
    val bmp = remember(media?.bitmap) { media?.bitmap?.asImageBitmap() }
    Surface(
        onClick = onClick,
        enabled = media != null,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(56.dp),
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = stringResource(R.string.cd_gallery),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = stringResource(R.string.cd_gallery),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun ModePillSelector(
    modes: List<CameraMode>,
    selectedMode: CameraMode,
    onSelect: (CameraMode) -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            modes.forEach { mode ->
                val isSelected = mode == selectedMode
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    label = "modePillBg",
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "modePillText",
                )
                val label = stringResource(
                    when (mode) {
                        CameraMode.PHOTO -> R.string.mode_photo
                        CameraMode.VIDEO -> R.string.mode_video
                        CameraMode.NIGHT -> R.string.mode_night
                        CameraMode.PORTRAIT -> R.string.mode_portrait
                        CameraMode.QR -> R.string.mode_qr
                    }
                )
                Surface(
                    onClick = { onSelect(mode) },
                    shape = CircleShape,
                    color = bgColor,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = textColor,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RuleOfThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val color = Color.White.copy(alpha = 0.34f)
        val stroke = 1.dp.toPx()
        val thirdW = size.width / 3f
        val thirdH = size.height / 3f
        drawLine(color, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
        drawLine(color, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
        drawLine(color, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
        drawLine(color, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
    }
}

@Composable
private fun QrReticleOverlay(modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val infinite = rememberInfiniteTransition(label = "qrScanLine")
    val lineProgress by infinite.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "qrLine",
    )

    Canvas(modifier = modifier) {
        val boxSize = minOf(size.width, size.height) * 0.64f
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f - 24.dp.toPx()
        val stroke = 3.5.dp.toPx()

        drawRoundRect(
            color = accent.copy(alpha = 0.85f),
            topLeft = Offset(left, top),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )

        val scanY = top + boxSize * lineProgress
        drawLine(
            color = accent.copy(alpha = 0.72f),
            start = Offset(left + 16.dp.toPx(), scanY),
            end = Offset(left + boxSize - 16.dp.toPx(), scanY),
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun FocusRingIndicator(point: Offset) {
    val ringColor = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val ringSizePx = with(density) { 68.dp.toPx() }
    var targetScale by remember(point) { mutableFloatStateOf(1.35f) }

    LaunchedEffect(point) {
        targetScale = 1.0f
    }

    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "focusScale",
    )

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (point.x - ringSizePx / 2f).roundToInt(),
                    y = (point.y - ringSizePx / 2f).roundToInt(),
                )
            }
            .size(68.dp)
            .scale(scale),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = ringColor,
                style = Stroke(width = 2.2.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = 3.dp.toPx(),
            )
        }
    }
}

@Composable
private fun ExposurePillControl(
    exposureIndex: Int,
    minIndex: Int,
    maxIndex: Int,
    step: Float,
    onExposureChange: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .width(56.dp)
                .padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WbSunny,
                contentDescription = stringResource(R.string.cd_exposure),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            val ev = exposureIndex * step
            Text(
                text = String.format(Locale.US, "%+.1f", ev),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(140.dp),
                contentAlignment = Alignment.Center,
            ) {
                Slider(
                    value = exposureIndex.toFloat(),
                    onValueChange = { onExposureChange(it.roundToInt()) },
                    valueRange = minIndex.toFloat()..maxIndex.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .requiredWidth(136.dp)
                        .rotate(-90f),
                )
            }
        }
    }
}

@Composable
private fun QrResultCard(
    result: QrScanResult,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val icon: ImageVector = when (result.type) {
        QrContentType.URL -> Icons.Rounded.Link
        QrContentType.WIFI -> Icons.Rounded.Wifi
        QrContentType.EMAIL -> Icons.Rounded.Email
        QrContentType.PHONE -> Icons.Rounded.Call
        QrContentType.GEO -> Icons.Rounded.LocationOn
        QrContentType.TEXT -> Icons.Rounded.QrCodeScanner
    }

    val primaryText = when (result.type) {
        QrContentType.WIFI -> result.wifiSsid?.takeIf { it.isNotBlank() } ?: result.rawValue
        else -> result.rawValue
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
        tonalElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = primaryText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = result.formatName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (result.type) {
                    QrContentType.URL, QrContentType.EMAIL, QrContentType.PHONE, QrContentType.GEO -> {
                        val actionLabel = when (result.type) {
                            QrContentType.PHONE -> stringResource(R.string.qr_action_call)
                            QrContentType.EMAIL -> stringResource(R.string.qr_action_email)
                            else -> stringResource(R.string.qr_action_open)
                        }
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    val action = when (result.type) {
                                        QrContentType.PHONE -> Intent.ACTION_DIAL
                                        QrContentType.EMAIL -> Intent.ACTION_SENDTO
                                        else -> Intent.ACTION_VIEW
                                    }
                                    val intent = Intent(action, Uri.parse(result.rawValue)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(actionLabel)
                        }
                    }
                    QrContentType.WIFI -> {
                        val pass = result.wifiPassword
                        if (!pass.isNullOrBlank()) {
                            FilledTonalButton(
                                onClick = { copyTextToClipboard(context, pass) },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.qr_action_wifi))
                            }
                        }
                    }
                    QrContentType.TEXT -> Unit
                }

                FilledTonalButton(
                    onClick = { copyTextToClipboard(context, result.rawValue) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.qr_action_copy))
                }

                FilledTonalButton(
                    onClick = {
                        runCatching {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, result.rawValue)
                            }
                            context.startActivity(
                                Intent.createChooser(shareIntent, null).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.qr_action_share))
                }
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("QR", text))
    Toast.makeText(context, context.getString(R.string.qr_copied), Toast.LENGTH_SHORT).show()
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
