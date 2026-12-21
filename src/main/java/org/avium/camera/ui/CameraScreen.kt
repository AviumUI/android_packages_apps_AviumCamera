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
import android.net.wifi.WifiNetworkSuggestion
import android.provider.ContactsContract
import android.provider.Settings
import android.view.Surface
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Portrait
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timer10
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.avium.camera.R
import org.avium.camera.engine.AspectRatioOption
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
    onRequestMicPermission: () -> Unit = {},
    onPickQrFromGallery: () -> Unit = {},
) {
    val uiStateHolder = engine.uiState.collectAsStateWithLifecycle()
    val state = uiStateHolder.value
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current

    var showSettings by remember { mutableStateOf(false) }
    val showShutterFlashState = remember { mutableStateOf(false) }
    val focusPointState = remember { mutableStateOf<Offset?>(null) }
    val showExposureControlState = remember { mutableStateOf(false) }
    val exposureInteractionTickState = remember { mutableIntStateOf(0) }
    var flipRotationCount by remember { mutableIntStateOf(0) }

    val targetIconRotation = when (state.deviceRotation) {
        Surface.ROTATION_90 -> -90f
        Surface.ROTATION_180 -> 180f
        Surface.ROTATION_270 -> 90f
        else -> 0f
    }
    val iconRotationDegrees by animateFloatAsState(
        targetValue = targetIconRotation,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "device_icon_rotation",
    )

    LaunchedEffect(engine) {
        engine.events.collect { event ->
            when (event) {
                CameraEvent.ShutterFlash -> {
                    showShutterFlashState.value = true
                    delay(110L)
                    showShutterFlashState.value = false
                }
                is CameraEvent.ToastMessage -> {
                    Toast.makeText(context, context.getString(event.resId), Toast.LENGTH_SHORT).show()
                }
                CameraEvent.QrScannedHaptic -> {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                CameraEvent.RequestMicPermission -> {
                    onRequestMicPermission()
                }
            }
        }
    }

    LaunchedEffect(state.mode, state.isFrontCamera) {
        focusPointState.value = null
        showExposureControlState.value = false
    }

    LaunchedEffect(focusPointState.value, exposureInteractionTickState.intValue, state.isAeAfLocked) {
        if (focusPointState.value != null) {
            showExposureControlState.value = state.isExposureSupported
            delay(3600L)
            showExposureControlState.value = false
            if (!state.isAeAfLocked) {
                focusPointState.value = null
            }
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

    val latestPickQrFromGallery by rememberUpdatedState(onPickQrFromGallery)

    // Preserve PreviewView across portrait/landscape/foldable transitions without camera rebind flicker
    val viewfinderPane = remember(engine, lifecycleOwner) {
        movableContentOf { boxModifier: Modifier, compactOverlay: Boolean ->
            val currentState = uiStateHolder.value
            val currentFocus = focusPointState.value
            val showExposure = showExposureControlState.value
            val showFlash = showShutterFlashState.value
            val paneHaptic = LocalHapticFeedback.current

            Box(
                modifier = boxModifier
                    .clip(RoundedCornerShape(if (compactOverlay) 22.dp else 28.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    val isLandscapeBox = this@BoxWithConstraints.maxWidth > this@BoxWithConstraints.maxHeight
                    val targetAspect: Float? = when {
                        currentState.mode == CameraMode.QR -> null
                        currentState.mode == CameraMode.VIDEO -> if (isLandscapeBox) 16f / 9f else 9f / 16f
                        currentState.aspectRatio == AspectRatioOption.RATIO_16_9 ->
                            if (isLandscapeBox) 16f / 9f else 9f / 16f
                        else -> if (isLandscapeBox) 4f / 3f else 3f / 4f
                    }
                    val frameModifier = if (targetAspect != null) {
                        val containerAspect = if (this@BoxWithConstraints.maxHeight > 0.dp) {
                            this@BoxWithConstraints.maxWidth / this@BoxWithConstraints.maxHeight
                        } else {
                            1f
                        }
                        Modifier.aspectRatio(
                            ratio = targetAspect,
                            matchHeightConstraintsFirst = targetAspect < containerAspect,
                        )
                    } else {
                        Modifier.fillMaxSize()
                    }

                    Box(
                        modifier = frameModifier
                            .clip(RoundedCornerShape(if (compactOverlay) 16.dp else 22.dp))
                            .background(Color.Black),
                    ) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        var gestureZoom = engine.uiState.value.zoomRatio
                                        var zoomStarted = false
                                        do {
                                            val event = awaitPointerEvent()
                                            if (event.changes.count { it.pressed } >= 2) {
                                                val zoomChange = event.calculateZoom()
                                                if (zoomChange != 1f && zoomChange.isFinite()) {
                                                    if (!zoomStarted) {
                                                        gestureZoom = engine.uiState.value.zoomRatio
                                                        zoomStarted = true
                                                    }
                                                    val st = engine.uiState.value
                                                    gestureZoom = (gestureZoom * zoomChange).coerceIn(
                                                        st.minZoomRatio,
                                                        st.maxZoomRatio,
                                                    )
                                                    engine.setZoomRatio(gestureZoom)
                                                    event.changes.forEach {
                                                        if (it.positionChanged()) it.consume()
                                                    }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = { offset ->
                                            focusPointState.value = offset
                                            engine.focusAt(offset.x, offset.y)
                                        },
                                        onLongPress = { offset ->
                                            paneHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            focusPointState.value = offset
                                            engine.lockAeAfAt(offset.x, offset.y)
                                        },
                                    )
                                },
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                                    scaleType = if (currentState.mode == CameraMode.QR) {
                                        PreviewView.ScaleType.FILL_CENTER
                                    } else {
                                        PreviewView.ScaleType.FIT_CENTER
                                    }
                                }.also { pv ->
                                    engine.attachAndBind(lifecycleOwner, pv)
                                }
                            },
                            update = { pv ->
                                val desiredScale = if (currentState.mode == CameraMode.QR) {
                                    PreviewView.ScaleType.FILL_CENTER
                                } else {
                                    PreviewView.ScaleType.FIT_CENTER
                                }
                                if (pv.scaleType != desiredScale) {
                                    pv.scaleType = desiredScale
                                }
                            },
                        )

                        if (currentState.showGrid && currentState.mode != CameraMode.QR) {
                            RuleOfThirdsGrid(modifier = Modifier.fillMaxSize())
                        }

                        currentFocus?.let { pt ->
                            FocusRingIndicator(
                                point = pt,
                                isLocked = currentState.isAeAfLocked,
                            )
                        }
                    }
                }

                if (currentState.mode == CameraMode.QR) {
                    QrReticleOverlay(modifier = Modifier.fillMaxSize())
                }

                val extBadge = currentState.activeExtensionLabel
                androidx.compose.animation.AnimatedVisibility(
                    visible = extBadge != null && currentState.recordingState == RecordingState.IDLE,
                    enter = fadeIn(tween(180)) + scaleIn(
                        initialScale = 0.88f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 480f),
                    ),
                    exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.9f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(if (compactOverlay) 10.dp else 14.dp),
                ) {
                    if (extBadge != null) {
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
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // Persistent AE/AF Lock & Active EV Reset pills so exposure offset never hides silently
                androidx.compose.animation.AnimatedVisibility(
                    visible = currentState.isAeAfLocked || currentState.exposureIndex != 0,
                    enter = fadeIn(tween(160)) + scaleIn(
                        initialScale = 0.88f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
                    ),
                    exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.9f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (compactOverlay) 10.dp else 14.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (currentState.isAeAfLocked) {
                            ExpressivePressSurface(
                                onClick = {
                                    focusPointState.value = null
                                    showExposureControlState.value = false
                                    engine.unlockAeAf()
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                pressedScale = 0.92f,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.badge_ae_af_locked),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        if (currentState.exposureIndex != 0) {
                            val evVal = currentState.exposureIndex * currentState.exposureStep
                            ExpressivePressSurface(
                                onClick = { engine.resetExposure() },
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.68f),
                                contentColor = Color.White,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
                                pressedScale = 0.92f,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WbSunny,
                                        contentDescription = stringResource(R.string.ev_reset_cd),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = String.format(Locale.US, "EV %+.1f", evVal),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.ev_reset_cd),
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showExposure && currentState.isExposureSupported && currentState.exposureMax > currentState.exposureMin,
                    enter = fadeIn() + scaleIn(initialScale = 0.9f),
                    exit = fadeOut() + scaleOut(targetScale = 0.9f),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = if (compactOverlay) 10.dp else 14.dp),
                ) {
                    ExposurePillControl(
                        exposureIndex = currentState.exposureIndex,
                        minIndex = currentState.exposureMin,
                        maxIndex = currentState.exposureMax,
                        step = currentState.exposureStep,
                        compact = compactOverlay,
                        onExposureChange = { idx ->
                            exposureInteractionTickState.intValue += 1
                            engine.setExposureIndex(idx)
                        },
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = currentState.countdownSeconds > 0,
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
                                targetState = currentState.countdownSeconds,
                                transitionSpec = {
                                    (scaleIn(
                                        initialScale = 1.35f,
                                        animationSpec = spring(dampingRatio = 0.6f, stiffness = 460f),
                                    ) + fadeIn(tween(150))) togetherWith (scaleOut(
                                        targetScale = 0.78f,
                                        animationSpec = tween(140),
                                    ) + fadeOut(tween(140))) using SizeTransform(clip = false)
                                },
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
                    visible = showFlash,
                    enter = fadeIn(tween(45)),
                    exit = fadeOut(tween(110)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.65f)),
                    )
                }

                val qrResult = currentState.lastQrResult
                if (currentState.mode == CameraMode.QR && qrResult != null) {
                    QrResultCard(
                        result = qrResult,
                        onDismiss = engine::dismissQrResult,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 460.dp)
                            .padding(if (compactOverlay) 10.dp else 14.dp),
                    )
                } else if (currentState.mode == CameraMode.QR) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom = if (compactOverlay) 10.dp else 18.dp,
                                start = 16.dp,
                                end = 16.dp,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
                        ) {
                            Text(
                                text = stringResource(R.string.qr_hint),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        if (!currentState.isSecureMode) {
                            ExpressivePressSurface(
                                onClick = { latestPickQrFromGallery() },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                pressedScale = 0.92f,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhotoLibrary,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.qr_pick_gallery),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                } else if (currentState.zoomPresets.size > 1) {
                    ZoomPresetPillBar(
                        currentZoom = currentState.zoomRatio,
                        presets = currentState.zoomPresets,
                        onSelectZoom = engine::setZoomRatio,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom = if (compactOverlay) 10.dp else 14.dp,
                                start = 12.dp,
                                end = 12.dp,
                            ),
                    )
                }
            }
        }
    }

    val modes = remember(state.isNightSupported, state.isPortraitSupported, state.isSecureMode) {
        buildList {
            if (state.isNightSupported) add(CameraMode.NIGHT)
            if (state.isPortraitSupported) add(CameraMode.PORTRAIT)
            add(CameraMode.PHOTO)
            add(CameraMode.VIDEO)
            if (!state.isSecureMode) add(CameraMode.QR)
        }
    }
    val showModeBar = state.recordingState == RecordingState.IDLE &&
        state.launchPurpose == LaunchPurpose.STANDARD

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
    ) {
        val isCompactWidth = this@BoxWithConstraints.maxWidth < 360.dp
        val isShortHeight = this@BoxWithConstraints.maxHeight < 540.dp
        val isLandscapeLayout = this@BoxWithConstraints.maxWidth > this@BoxWithConstraints.maxHeight &&
            this@BoxWithConstraints.maxWidth >= 560.dp

        if (isLandscapeLayout) {
            // Landscape / wide foldable / tablet: viewfinder + top/mode bars on left, vertical capture rail on right
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TopControlPillBar(
                        state = state,
                        iconRotation = iconRotationDegrees,
                        isCompactWidth = false,
                        isCompactVertical = isShortHeight,
                        onCycleFlash = engine::cycleFlash,
                        onCycleTimer = engine::cycleTimer,
                        onCycleAspectOrQuality = {
                            if (state.mode == CameraMode.VIDEO) {
                                engine.cycleVideoQuality()
                            } else {
                                engine.cycleAspectRatio()
                            }
                        },
                        onToggleHdr = { engine.setHdrEnabled(!state.hdrEnabled) },
                        onToggleGrid = { engine.setShowGrid(!state.showGrid) },
                        onOpenSettings = { showSettings = true },
                        onCloseQr = onCancelIntent,
                    )

                    viewfinderPane(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 4.dp),
                        isShortHeight,
                    )

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showModeBar,
                        enter = fadeIn(tween(180)) + slideInVertically(
                            animationSpec = spring(dampingRatio = 0.82f, stiffness = 440f),
                        ) { it / 2 },
                        exit = fadeOut(tween(140)) + slideOutVertically { it / 2 },
                    ) {
                        Box(modifier = Modifier.padding(top = 4.dp, bottom = 6.dp, start = 12.dp, end = 6.dp)) {
                            ModePillSelector(
                                modes = modes,
                                selectedMode = state.mode,
                                isCompact = isShortHeight,
                                onSelect = engine::selectMode,
                            )
                        }
                    }
                }

                LandscapeCaptureRail(
                    state = state,
                    flipRotationCount = flipRotationCount,
                    iconRotation = iconRotationDegrees,
                    isCompact = isShortHeight,
                    railWidth = if (this@BoxWithConstraints.maxWidth >= 840.dp) 124.dp else 104.dp,
                    onShutterClick = engine::onShutterPressed,
                    onFlipCamera = {
                        flipRotationCount += 1
                        engine.flipCamera()
                    },
                    onPauseResumeVideo = engine::togglePauseResumeRecording,
                    onVideoSnapshot = engine::captureVideoSnapshot,
                    onGalleryClick = { state.latestMedia?.let(onOpenGallery) },
                    onPickQrFromGallery = onPickQrFromGallery,
                    onCancelIntent = onCancelIntent,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopControlPillBar(
                    state = state,
                    iconRotation = iconRotationDegrees,
                    isCompactWidth = isCompactWidth,
                    isCompactVertical = isShortHeight,
                    onCycleFlash = engine::cycleFlash,
                    onCycleTimer = engine::cycleTimer,
                    onCycleAspectOrQuality = {
                        if (state.mode == CameraMode.VIDEO) {
                            engine.cycleVideoQuality()
                        } else {
                            engine.cycleAspectRatio()
                        }
                    },
                    onToggleHdr = { engine.setHdrEnabled(!state.hdrEnabled) },
                    onToggleGrid = { engine.setShowGrid(!state.showGrid) },
                    onOpenSettings = { showSettings = true },
                    onCloseQr = onCancelIntent,
                )

                viewfinderPane(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(
                            horizontal = if (isCompactWidth) 8.dp else 12.dp,
                            vertical = if (isShortHeight) 4.dp else 6.dp,
                        ),
                    isShortHeight || isCompactWidth,
                )

                BottomControlDeck(
                    state = state,
                    modes = modes,
                    showModeBar = showModeBar,
                    flipRotationCount = flipRotationCount,
                    iconRotation = iconRotationDegrees,
                    isCompactWidth = isCompactWidth,
                    isShortHeight = isShortHeight,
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
                    onPickQrFromGallery = onPickQrFromGallery,
                    onCancelIntent = onCancelIntent,
                    onModeSelected = engine::selectMode,
                )
            }
        }
    }

    if (showSettings && !state.isSecureMode) {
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
    iconRotation: Float,
    isCompactWidth: Boolean,
    isCompactVertical: Boolean,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleAspectOrQuality: () -> Unit,
    onToggleHdr: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseQr: () -> Unit,
) {
    val iconBtnSize = if (isCompactWidth || isCompactVertical) 36.dp else 42.dp
    val itemGap = if (isCompactWidth) 2.dp else 4.dp
    val rotMod = Modifier.graphicsLayer { rotationZ = iconRotation }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isCompactWidth) 8.dp else 14.dp,
                vertical = if (isCompactVertical) 4.dp else 10.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = state.recordingState != RecordingState.IDLE,
            transitionSpec = {
                (scaleIn(
                    initialScale = 0.90f,
                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 460f),
                ) + fadeIn(tween(180))) togetherWith (scaleOut(
                    targetScale = 0.90f,
                    animationSpec = tween(140),
                ) + fadeOut(tween(140))) using SizeTransform(clip = false)
            },
            label = "topBarState",
        ) { isRecording ->
            if (isRecording) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RecordingTimerPill(
                        durationMs = state.recordingDurationMs,
                        isPaused = state.recordingState == RecordingState.PAUSED,
                    )
                    if (state.hasFlashUnit) {
                        val torchOn = state.flashOption == FlashOption.TORCH
                        val torchBg by animateColorAsState(
                            targetValue = if (torchOn) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
                            },
                            label = "rec_torch_bg",
                        )
                        val torchFg by animateColorAsState(
                            targetValue = if (torchOn) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            label = "rec_torch_fg",
                        )
                        ExpressivePressSurface(
                            onClick = onCycleFlash,
                            shape = CircleShape,
                            color = torchBg,
                            contentColor = torchFg,
                            pressedScale = 0.90f,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = if (torchOn) {
                                    Icons.Rounded.FlashlightOn
                                } else {
                                    Icons.Rounded.FlashlightOff
                                },
                                contentDescription = stringResource(
                                    if (torchOn) R.string.flash_torch else R.string.flash_off,
                                ),
                                tint = torchFg,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = iconRotation },
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(
                                horizontal = if (isCompactWidth) 6.dp else 10.dp,
                                vertical = if (isCompactVertical) 3.dp else 5.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(itemGap),
                    ) {
                        if (state.launchPurpose == LaunchPurpose.QR_ONLY) {
                            ExpressiveCameraIconButton(onClick = onCloseQr, size = iconBtnSize) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_close),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = rotMod,
                                )
                            }
                        }

                        if (state.hasFlashUnit) {
                            val displayedFlash = if (state.mode == CameraMode.VIDEO || state.mode == CameraMode.QR) {
                                if (state.flashOption == FlashOption.TORCH) FlashOption.TORCH else FlashOption.OFF
                            } else {
                                state.flashOption
                            }
                            val flashTint by animateColorAsState(
                                targetValue = if (displayedFlash == FlashOption.OFF) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                label = "flash_tint",
                            )
                            ExpressiveCameraIconButton(onClick = onCycleFlash, size = iconBtnSize) {
                                AnimatedContent(
                                    targetState = displayedFlash,
                                    transitionSpec = {
                                        (scaleIn(initialScale = 0.72f) + fadeIn(tween(140))) togetherWith
                                            (scaleOut(targetScale = 0.72f) + fadeOut(tween(100))) using
                                            SizeTransform(clip = false)
                                    },
                                    label = "flash_icon",
                                ) { opt ->
                                    val flashIcon = when (opt) {
                                        FlashOption.OFF -> if (state.mode == CameraMode.VIDEO || state.mode == CameraMode.QR) {
                                            Icons.Rounded.FlashlightOff
                                        } else {
                                            Icons.Rounded.FlashOff
                                        }
                                        FlashOption.AUTO -> Icons.Rounded.FlashAuto
                                        FlashOption.ON -> Icons.Rounded.FlashOn
                                        FlashOption.TORCH -> Icons.Rounded.FlashlightOn
                                    }
                                    Icon(
                                        imageVector = flashIcon,
                                        contentDescription = stringResource(
                                            when (opt) {
                                                FlashOption.OFF -> R.string.flash_off
                                                FlashOption.AUTO -> R.string.flash_auto
                                                FlashOption.ON -> R.string.flash_on
                                                FlashOption.TORCH -> R.string.flash_torch
                                            },
                                        ),
                                        tint = flashTint,
                                        modifier = rotMod,
                                    )
                                }
                            }
                        }

                        if (state.mode != CameraMode.VIDEO && state.mode != CameraMode.QR) {
                            val timerTint by animateColorAsState(
                                targetValue = if (state.timerOption == TimerOption.OFF) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                label = "timer_tint",
                            )
                            ExpressiveCameraIconButton(onClick = onCycleTimer, size = iconBtnSize) {
                                AnimatedContent(
                                    targetState = state.timerOption,
                                    transitionSpec = {
                                        (scaleIn(initialScale = 0.72f) + fadeIn(tween(140))) togetherWith
                                            (scaleOut(targetScale = 0.72f) + fadeOut(tween(100))) using
                                            SizeTransform(clip = false)
                                    },
                                    label = "timer_icon",
                                ) { opt ->
                                    val timerIcon = when (opt) {
                                        TimerOption.OFF -> Icons.Rounded.Timer
                                        TimerOption.THREE -> Icons.Rounded.Timer3
                                        TimerOption.TEN -> Icons.Rounded.Timer10
                                    }
                                    Icon(
                                        imageVector = timerIcon,
                                        contentDescription = stringResource(
                                            when (opt) {
                                                TimerOption.OFF -> R.string.timer_off
                                                TimerOption.THREE -> R.string.timer_3s
                                                TimerOption.TEN -> R.string.timer_10s
                                            },
                                        ),
                                        tint = timerTint,
                                        modifier = rotMod,
                                    )
                                }
                            }
                        }

                        if (state.mode != CameraMode.QR) {
                            val labelText = if (state.mode == CameraMode.VIDEO) {
                                state.videoQuality.label
                            } else {
                                state.aspectRatio.label
                            }
                            ExpressivePressSurface(
                                onClick = onCycleAspectOrQuality,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                pressedScale = 0.90f,
                            ) {
                                AnimatedContent(
                                    targetState = labelText,
                                    transitionSpec = {
                                        (scaleIn(initialScale = 0.84f) + fadeIn(tween(140))) togetherWith
                                            (scaleOut(targetScale = 0.84f) + fadeOut(tween(100))) using
                                            SizeTransform(clip = false)
                                    },
                                    label = "aspect_quality_label",
                                ) { text ->
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(
                                            horizontal = if (isCompactWidth) 10.dp else 12.dp,
                                            vertical = 6.dp,
                                        ),
                                    )
                                }
                            }

                            if (state.isHdrSupported && state.mode == CameraMode.PHOTO) {
                                val hdrBg by animateColorAsState(
                                    targetValue = if (state.hdrEnabled) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    },
                                    label = "hdr_bg",
                                )
                                val hdrFg by animateColorAsState(
                                    targetValue = if (state.hdrEnabled) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    label = "hdr_fg",
                                )
                                ExpressivePressSurface(
                                    onClick = onToggleHdr,
                                    shape = CircleShape,
                                    color = hdrBg,
                                    contentColor = hdrFg,
                                    pressedScale = 0.90f,
                                ) {
                                    Text(
                                        text = stringResource(R.string.badge_hdr),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (state.hdrEnabled) FontWeight.Bold else FontWeight.Medium,
                                        color = hdrFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(
                                            horizontal = if (isCompactWidth) 8.dp else 10.dp,
                                            vertical = 6.dp,
                                        ),
                                    )
                                }
                            }

                            val gridTint by animateColorAsState(
                                targetValue = if (state.showGrid) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                label = "grid_tint",
                            )
                            ExpressiveCameraIconButton(onClick = onToggleGrid, size = iconBtnSize) {
                                AnimatedContent(
                                    targetState = state.showGrid,
                                    transitionSpec = {
                                        (scaleIn(initialScale = 0.72f) + fadeIn(tween(140))) togetherWith
                                            (scaleOut(targetScale = 0.72f) + fadeOut(tween(100))) using
                                            SizeTransform(clip = false)
                                    },
                                    label = "grid_icon",
                                ) { gridOn ->
                                    Icon(
                                        imageVector = if (gridOn) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                                        contentDescription = stringResource(R.string.cd_grid),
                                        tint = gridTint,
                                        modifier = rotMod,
                                    )
                                }
                            }

                            if (!state.isSecureMode) {
                                ExpressiveCameraIconButton(onClick = onOpenSettings, size = iconBtnSize) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = stringResource(R.string.cd_settings),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = rotMod,
                                    )
                                }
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
                        if (isPaused) {
                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                        } else {
                            Color.White.copy(alpha = dotAlpha)
                        },
                    ),
            )
            if (isPaused) {
                Text(
                    text = stringResource(R.string.status_paused),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.labelLarge,
                color = if (isPaused) MaterialTheme.colorScheme.onSecondaryContainer else Color.White,
                maxLines = 1,
                softWrap = false,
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
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 5.dp),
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
                val horizPadding by animateDpAsState(
                    targetValue = if (isSelected) 13.dp else 10.dp,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 500f,
                    ),
                    label = "zoomPad",
                )
                val displayText = if (isSelected && abs(currentZoom - preset.ratio) > 0.15f) {
                    String.format(Locale.US, "%.1fx", currentZoom)
                } else {
                    preset.label
                }

                ExpressivePressSurface(
                    onClick = { onSelectZoom(preset.ratio) },
                    shape = CircleShape,
                    color = bgColor,
                    contentColor = fgColor,
                    pressedScale = 0.88f,
                    activeScale = if (isSelected) 1.04f else 1f,
                    modifier = Modifier.height(34.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = horizPadding.coerceAtLeast(0.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = fgColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeCaptureRail(
    state: CameraUiState,
    flipRotationCount: Int,
    iconRotation: Float,
    isCompact: Boolean,
    railWidth: Dp,
    onShutterClick: () -> Unit,
    onFlipCamera: () -> Unit,
    onPauseResumeVideo: () -> Unit,
    onVideoSnapshot: () -> Unit,
    onGalleryClick: () -> Unit,
    onPickQrFromGallery: () -> Unit,
    onCancelIntent: () -> Unit,
) {
    val flipRotation by animateFloatAsState(
        targetValue = flipRotationCount * 180f,
        animationSpec = spring(
            dampingRatio = 0.56f,
            stiffness = 380f,
        ),
        label = "flipAnimLandscape",
    )
    val sideBtnSize = if (isCompact) 48.dp else 56.dp
    val shutterSize = if (isCompact) 72.dp else 80.dp

    Column(
        modifier = Modifier
            .width(railWidth)
            .fillMaxHeight()
            .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SecondaryTrailingCaptureSlot(
            state = state,
            flipRotation = flipRotation,
            iconRotation = iconRotation,
            buttonSize = sideBtnSize,
            onFlipCamera = onFlipCamera,
            onVideoSnapshot = onVideoSnapshot,
        )

        ExpressiveShutterButton(
            mode = state.mode,
            recordingState = state.recordingState,
            hasFlashUnit = state.hasFlashUnit,
            isTorchOn = state.flashOption == FlashOption.TORCH && state.hasFlashUnit,
            iconRotation = iconRotation,
            enabled = state.isCameraReady && (
                (state.mode == CameraMode.QR && state.hasFlashUnit) ||
                    (state.mode != CameraMode.QR && (!state.isCapturing || state.recordingState != RecordingState.IDLE))
                ),
            outerSize = shutterSize,
            onClick = onShutterClick,
        )

        SecondaryLeadingCaptureSlot(
            state = state,
            iconRotation = iconRotation,
            buttonSize = sideBtnSize,
            onPauseResumeVideo = onPauseResumeVideo,
            onGalleryClick = onGalleryClick,
            onPickQrFromGallery = onPickQrFromGallery,
            onCancelIntent = onCancelIntent,
        )
    }
}

@Composable
private fun BottomControlDeck(
    state: CameraUiState,
    modes: List<CameraMode>,
    showModeBar: Boolean,
    flipRotationCount: Int,
    iconRotation: Float,
    isCompactWidth: Boolean,
    isShortHeight: Boolean,
    onShutterClick: () -> Unit,
    onFlipCamera: () -> Unit,
    onPauseResumeVideo: () -> Unit,
    onVideoSnapshot: () -> Unit,
    onGalleryClick: () -> Unit,
    onPickQrFromGallery: () -> Unit,
    onCancelIntent: () -> Unit,
    onModeSelected: (CameraMode) -> Unit,
) {
    val flipRotation by animateFloatAsState(
        targetValue = flipRotationCount * 180f,
        animationSpec = spring(
            dampingRatio = 0.56f,
            stiffness = 380f,
        ),
        label = "flipAnim",
    )

    val sideBtnSize = if (isCompactWidth || isShortHeight) 48.dp else 56.dp
    val shutterSize = when {
        isShortHeight -> 68.dp
        isCompactWidth -> 74.dp
        else -> 80.dp
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = if (isShortHeight) 6.dp else 12.dp,
                bottom = if (isShortHeight) 8.dp else 14.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (isShortHeight) 10.dp else 16.dp),
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(horizontal = if (isCompactWidth) 20.dp else 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SecondaryLeadingCaptureSlot(
                state = state,
                iconRotation = iconRotation,
                buttonSize = sideBtnSize,
                onPauseResumeVideo = onPauseResumeVideo,
                onGalleryClick = onGalleryClick,
                onPickQrFromGallery = onPickQrFromGallery,
                onCancelIntent = onCancelIntent,
            )

            ExpressiveShutterButton(
                mode = state.mode,
                recordingState = state.recordingState,
                hasFlashUnit = state.hasFlashUnit,
                isTorchOn = state.flashOption == FlashOption.TORCH && state.hasFlashUnit,
                iconRotation = iconRotation,
                enabled = state.isCameraReady && (
                    (state.mode == CameraMode.QR && state.hasFlashUnit) ||
                        (state.mode != CameraMode.QR && (!state.isCapturing || state.recordingState != RecordingState.IDLE))
                    ),
                outerSize = shutterSize,
                onClick = onShutterClick,
            )

            SecondaryTrailingCaptureSlot(
                state = state,
                flipRotation = flipRotation,
                iconRotation = iconRotation,
                buttonSize = sideBtnSize,
                onFlipCamera = onFlipCamera,
                onVideoSnapshot = onVideoSnapshot,
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = showModeBar,
            enter = fadeIn(tween(180)) + slideInVertically(
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 440f),
            ) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically { it / 2 },
        ) {
            Box(
                modifier = Modifier.padding(horizontal = if (isCompactWidth) 8.dp else 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                ModePillSelector(
                    modes = modes,
                    selectedMode = state.mode,
                    isCompact = isCompactWidth || isShortHeight,
                    onSelect = onModeSelected,
                )
            }
        }
    }
}

@Composable
private fun SecondaryLeadingCaptureSlot(
    state: CameraUiState,
    iconRotation: Float,
    buttonSize: Dp,
    onPauseResumeVideo: () -> Unit,
    onGalleryClick: () -> Unit,
    onPickQrFromGallery: () -> Unit,
    onCancelIntent: () -> Unit,
) {
    val iconSize = if (buttonSize <= 48.dp) 22.dp else 26.dp
    Box(
        modifier = Modifier.size(buttonSize),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.recordingState != RecordingState.IDLE -> {
                ExpressivePressSurface(
                    onClick = onPauseResumeVideo,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    pressedScale = 0.88f,
                    modifier = Modifier.size(buttonSize),
                ) {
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
                            },
                        ),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .size(iconSize)
                            .graphicsLayer { rotationZ = iconRotation },
                    )
                }
            }
            state.mode == CameraMode.QR && !state.isSecureMode -> {
                ExpressivePressSurface(
                    onClick = onPickQrFromGallery,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    pressedScale = 0.88f,
                    modifier = Modifier.size(buttonSize),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = stringResource(R.string.qr_pick_gallery),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .size(iconSize)
                            .graphicsLayer { rotationZ = iconRotation },
                    )
                }
            }
            state.launchPurpose == LaunchPurpose.IMAGE_CAPTURE_INTENT ||
                state.launchPurpose == LaunchPurpose.VIDEO_CAPTURE_INTENT -> {
                ExpressivePressSurface(
                    onClick = onCancelIntent,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    pressedScale = 0.88f,
                    modifier = Modifier.size(buttonSize),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(iconSize)
                            .graphicsLayer { rotationZ = iconRotation },
                    )
                }
            }
            state.launchPurpose == LaunchPurpose.QR_ONLY -> {
                Spacer(modifier = Modifier.size(buttonSize))
            }
            else -> {
                GalleryThumbButton(
                    media = state.latestMedia,
                    iconRotation = iconRotation,
                    size = buttonSize,
                    onClick = onGalleryClick,
                )
            }
        }
    }
}

@Composable
private fun SecondaryTrailingCaptureSlot(
    state: CameraUiState,
    flipRotation: Float,
    iconRotation: Float,
    buttonSize: Dp,
    onFlipCamera: () -> Unit,
    onVideoSnapshot: () -> Unit,
) {
    val iconSize = if (buttonSize <= 48.dp) 22.dp else 26.dp
    Box(
        modifier = Modifier.size(buttonSize),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.recordingState != RecordingState.IDLE -> {
                if (state.canTakeVideoSnapshot) {
                    ExpressivePressSurface(
                        onClick = onVideoSnapshot,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        pressedScale = 0.88f,
                        hapticType = HapticFeedbackType.LongPress,
                        modifier = Modifier.size(buttonSize),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = stringResource(R.string.cd_snapshot),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .size(if (buttonSize <= 48.dp) 20.dp else 24.dp)
                                .graphicsLayer { rotationZ = iconRotation },
                        )
                    }
                }
            }
            state.hasFrontCamera && state.hasBackCamera && state.mode != CameraMode.QR -> {
                ExpressivePressSurface(
                    onClick = onFlipCamera,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    pressedScale = 0.86f,
                    modifier = Modifier.size(buttonSize),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = stringResource(R.string.cd_flip_camera),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .size(iconSize)
                            .graphicsLayer {
                                rotationZ = flipRotation + iconRotation
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveShutterButton(
    mode: CameraMode,
    recordingState: RecordingState,
    hasFlashUnit: Boolean,
    isTorchOn: Boolean,
    iconRotation: Float,
    enabled: Boolean,
    outerSize: Dp = 80.dp,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val outerScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.88f else 1f,
        animationSpec = spring(
            dampingRatio = 0.50f,
            stiffness = 620f,
        ),
        label = "shutterOuterScale",
    )
    val innerSquash by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = 0.48f,
            stiffness = 660f,
        ),
        label = "shutterInnerSquash",
    )

    val isRecording = recordingState != RecordingState.IDLE
    val idleInnerDiameter = (outerSize - 16.dp).coerceAtLeast(48.dp)
    val recInnerSize = (outerSize * 0.40f).coerceAtLeast(26.dp)
    // Compose 1.13 safe: NoBouncy spring + coerceAtLeast(0.dp) on all Dp targets
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) recInnerSize else idleInnerDiameter,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 460f,
        ),
        label = "shutterInnerSize",
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 10.dp else (idleInnerDiameter / 2),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 460f,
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
    val ringColor by animateColorAsState(
        targetValue = if (isRecording) Color(0xFFEF4444).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f),
        label = "shutterRingColor",
    )

    val contentDesc = when {
        mode == CameraMode.VIDEO && isRecording -> stringResource(R.string.cd_record_stop)
        mode == CameraMode.VIDEO -> stringResource(R.string.cd_record_start)
        mode == CameraMode.QR -> stringResource(if (isTorchOn) R.string.flash_torch else R.string.flash_off)
        else -> stringResource(R.string.cd_shutter)
    }

    Box(
        modifier = Modifier
            .size(outerSize)
            .graphicsLayer {
                scaleX = outerScale
                scaleY = outerScale
            }
            .clip(CircleShape)
            .border(
                width = 3.5.dp,
                color = ringColor,
                shape = CircleShape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClickLabel = contentDesc,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(innerSize.coerceAtLeast(0.dp))
                .graphicsLayer {
                    scaleX = innerSquash
                    scaleY = innerSquash
                }
                .clip(RoundedCornerShape(innerCorner.coerceAtLeast(0.dp)))
                .background(innerColor),
            contentAlignment = Alignment.Center,
        ) {
            if (mode == CameraMode.QR) {
                Icon(
                    imageVector = if (isTorchOn && hasFlashUnit) {
                        Icons.Rounded.FlashlightOn
                    } else {
                        Icons.Rounded.FlashlightOff
                    },
                    contentDescription = contentDesc,
                    tint = if (isTorchOn && hasFlashUnit) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = if (hasFlashUnit) 1f else 0.45f)
                    },
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer { rotationZ = iconRotation },
                )
            }
        }
    }
}

@Composable
private fun GalleryThumbButton(
    media: MediaThumbnail?,
    iconRotation: Float,
    size: Dp = 56.dp,
    onClick: () -> Unit,
) {
    ExpressivePressSurface(
        onClick = onClick,
        enabled = media != null,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
        pressedScale = 0.88f,
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = iconRotation },
    ) {
        AnimatedContent(
            targetState = media,
            transitionSpec = {
                (scaleIn(
                    initialScale = 0.78f,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = 460f),
                ) + fadeIn(tween(180))) togetherWith fadeOut(tween(130)) using SizeTransform(clip = false)
            },
            label = "gallery_thumb",
        ) { currentMedia ->
            val bmp = remember(currentMedia?.bitmap) { currentMedia?.bitmap?.asImageBitmap() }
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = stringResource(R.string.cd_gallery),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = stringResource(R.string.cd_gallery),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(if (size <= 48.dp) 20.dp else 24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModePillSelector(
    modes: List<CameraMode>,
    selectedMode: CameraMode,
    isCompact: Boolean,
    onSelect: (CameraMode) -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val pillBounds = remember(modes) { mutableStateMapOf<CameraMode, Pair<Float, Float>>() }
    val activeBounds = pillBounds[selectedMode]
    val pillHeight = if (isCompact) 34.dp else 38.dp
    val tabPad = if (isCompact) 12.dp else 16.dp

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Box(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = if (isCompact) 4.dp else 5.dp),
        ) {
            // Smooth sliding MD3E active pill indicator (scrolls together with Row, snapped on first layout)
            if (activeBounds != null) {
                val indicatorOffsetPx by animateFloatAsState(
                    targetValue = activeBounds.first,
                    animationSpec = spring(dampingRatio = 0.74f, stiffness = 460f),
                    label = "mode_pill_offset",
                )
                val indicatorWidthPx by animateFloatAsState(
                    targetValue = activeBounds.second,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 480f),
                    label = "mode_pill_width",
                )
                Box(
                    modifier = Modifier
                        .offset { IntOffset(indicatorOffsetPx.roundToInt(), 0) }
                        .width(with(density) { indicatorWidthPx.coerceAtLeast(0f).toDp() })
                        .height(pillHeight)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                )
            }

            Row(
                modifier = Modifier.height(pillHeight),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                modes.forEach { mode ->
                    val isSelected = mode == selectedMode
                    val tabInteraction = remember { MutableInteractionSource() }
                    val isPressed by tabInteraction.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (isPressed) 0.92f else 1f,
                        animationSpec = spring(dampingRatio = 0.56f, stiffness = 580f),
                        label = "mode_tab_scale",
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        label = "modePillText",
                    )
                    val fallbackBg = if (isSelected && activeBounds == null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    }
                    val label = stringResource(
                        when (mode) {
                            CameraMode.PHOTO -> R.string.mode_photo
                            CameraMode.VIDEO -> R.string.mode_video
                            CameraMode.NIGHT -> R.string.mode_night
                            CameraMode.PORTRAIT -> R.string.mode_portrait
                            CameraMode.QR -> R.string.mode_qr
                        },
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .onGloballyPositioned { coords ->
                                pillBounds[mode] = coords.positionInParent().x to coords.size.width.toFloat()
                            }
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            }
                            .clip(CircleShape)
                            .background(fallbackBg)
                            .clickable(
                                interactionSource = tabInteraction,
                                indication = ripple(bounded = true),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(mode)
                                },
                            )
                            .padding(horizontal = tabPad),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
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
        val boxSize = minOf(size.width, size.height) * 0.60f
        val left = (size.width - boxSize) / 2f
        val top = ((size.height - boxSize) / 2f - 16.dp.toPx()).coerceAtLeast(12.dp.toPx())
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
private fun FocusRingIndicator(
    point: Offset,
    isLocked: Boolean = false,
) {
    val ringColor = if (isLocked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val ringSizePx = with(density) { 68.dp.toPx() }
    var targetScale by remember(point, isLocked) { mutableFloatStateOf(1.35f) }

    LaunchedEffect(point, isLocked) {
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
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = ringColor,
                style = Stroke(width = if (isLocked) 3.dp.toPx() else 2.2.dp.toPx()),
            )
            if (isLocked) {
                drawCircle(
                    color = ringColor.copy(alpha = 0.55f),
                    radius = size.minDimension / 2f - 5.dp.toPx(),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            } else {
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 3.dp.toPx(),
                )
            }
        }
        if (isLocked) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = ringColor,
                modifier = Modifier.size(16.dp),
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
    compact: Boolean,
    onExposureChange: (Int) -> Unit,
) {
    val sliderTrackLength = if (compact) 104.dp else 136.dp
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .width(if (compact) 50.dp else 56.dp)
                .padding(vertical = if (compact) 8.dp else 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                maxLines = 1,
                softWrap = false,
            )
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(sliderTrackLength + 4.dp),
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
                        .requiredWidth(sliderTrackLength)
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
        QrContentType.APP_URI -> Icons.Rounded.OpenInNew
        QrContentType.WIFI -> Icons.Rounded.Wifi
        QrContentType.EMAIL -> Icons.Rounded.Email
        QrContentType.PHONE -> Icons.Rounded.Call
        QrContentType.SMS -> Icons.Rounded.Sms
        QrContentType.CONTACT -> Icons.Rounded.Person
        QrContentType.GEO -> Icons.Rounded.LocationOn
        QrContentType.TEXT -> Icons.Rounded.QrCodeScanner
    }

    val primaryText = when (result.type) {
        QrContentType.WIFI -> result.wifiSsid?.takeIf { it.isNotBlank() } ?: result.rawValue
        QrContentType.CONTACT -> result.contactName?.takeIf { it.isNotBlank() }
            ?: result.contactPhone?.takeIf { it.isNotBlank() }
            ?: result.rawValue
        QrContentType.SMS -> result.smsNumber?.takeIf { it.isNotBlank() } ?: result.rawValue
        else -> result.rawValue
    }
    val secondaryText = when {
        result.type == QrContentType.CONTACT && !result.contactPhone.isNullOrBlank() ->
            "${result.contactPhone} · ${result.formatName}"
        result.type == QrContentType.SMS && !result.smsBody.isNullOrBlank() ->
            result.smsBody
        else -> result.formatName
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
                        text = secondaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveCameraIconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (result.type) {
                    QrContentType.URL, QrContentType.APP_URI, QrContentType.EMAIL, QrContentType.PHONE, QrContentType.GEO -> {
                        val actionLabel = when (result.type) {
                            QrContentType.PHONE -> stringResource(R.string.qr_action_call)
                            QrContentType.EMAIL -> stringResource(R.string.qr_action_email)
                            QrContentType.APP_URI -> stringResource(R.string.qr_action_open_app)
                            else -> stringResource(R.string.qr_action_open)
                        }
                        QrActionPill(
                            icon = Icons.Rounded.OpenInNew,
                            label = actionLabel,
                            primary = true,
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
                                }.onFailure {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.qr_no_app),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                    QrContentType.SMS -> {
                        QrActionPill(
                            icon = Icons.Rounded.Sms,
                            label = stringResource(R.string.qr_action_sms),
                            primary = true,
                            onClick = {
                                runCatching {
                                    val target = result.smsNumber.orEmpty()
                                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$target")).apply {
                                        if (!result.smsBody.isNullOrBlank()) {
                                            putExtra("sms_body", result.smsBody)
                                        }
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.qr_no_app),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                    QrContentType.CONTACT -> {
                        QrActionPill(
                            icon = Icons.Rounded.Person,
                            label = stringResource(R.string.qr_action_contact),
                            primary = true,
                            onClick = {
                                runCatching {
                                    val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
                                        type = ContactsContract.RawContacts.CONTENT_TYPE
                                        if (!result.contactName.isNullOrBlank()) {
                                            putExtra(ContactsContract.Intents.Insert.NAME, result.contactName)
                                        }
                                        if (!result.contactPhone.isNullOrBlank()) {
                                            putExtra(ContactsContract.Intents.Insert.PHONE, result.contactPhone)
                                        }
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.qr_no_app),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                    QrContentType.WIFI -> {
                        val ssid = result.wifiSsid
                        val pass = result.wifiPassword
                        if (!ssid.isNullOrBlank()) {
                            QrActionPill(
                                icon = Icons.Rounded.Wifi,
                                label = stringResource(R.string.qr_action_wifi_connect),
                                primary = true,
                                onClick = {
                                    val suggestionBuilder = WifiNetworkSuggestion.Builder().setSsid(ssid)
                                    if (!pass.isNullOrBlank()) {
                                        suggestionBuilder.setWpa2Passphrase(pass)
                                    }
                                    val suggestions = ArrayList<WifiNetworkSuggestion>().apply {
                                        add(suggestionBuilder.build())
                                    }
                                    val addIntent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).apply {
                                        putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, suggestions)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching {
                                        context.startActivity(addIntent)
                                    }.onFailure {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        if (!pass.isNullOrBlank()) {
                            QrActionPill(
                                icon = Icons.Rounded.ContentCopy,
                                label = stringResource(R.string.qr_action_wifi),
                                primary = ssid.isNullOrBlank(),
                                onClick = { copyTextToClipboard(context, pass) },
                            )
                        }
                    }
                    QrContentType.TEXT -> Unit
                }

                QrActionPill(
                    icon = Icons.Rounded.ContentCopy,
                    label = stringResource(R.string.qr_action_copy),
                    primary = false,
                    onClick = { copyTextToClipboard(context, result.rawValue) },
                )

                QrActionPill(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.qr_action_share),
                    primary = false,
                    onClick = {
                        runCatching {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, result.rawValue)
                            }
                            context.startActivity(
                                Intent.createChooser(shareIntent, null).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                },
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun QrActionPill(
    icon: ImageVector,
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (primary) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val fg = if (primary) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    ExpressivePressSurface(
        onClick = onClick,
        shape = CircleShape,
        color = bg,
        contentColor = fg,
        pressedScale = 0.93f,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
            )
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
