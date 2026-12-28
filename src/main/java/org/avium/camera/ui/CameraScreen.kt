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
import android.view.TextureView
import androidx.compose.ui.layout.LayoutCoordinates
import android.widget.FrameLayout
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
import org.avium.camera.engine.LensTransitionSnapshot
import org.avium.camera.engine.MediaThumbnail
import org.avium.camera.engine.QrContentType
import org.avium.camera.engine.QrScanResult
import org.avium.camera.engine.RecordingState
import org.avium.camera.engine.TimerOption
import org.avium.camera.engine.ZoomPreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CameraScreen(
    engine: CameraEngine,
    onOpenGallery: (MediaThumbnail) -> Unit,
    onCancelIntent: () -> Unit,
    onConfirmPendingCapture: () -> Unit,
    onSaveLocationToggle: (Boolean) -> Unit = engine::setSaveLocation,
    onRequestMicPermission: () -> Unit = {},
    onPickQrFromGallery: () -> Unit = {},
    onScreenFlashActiveChanged: (Boolean) -> Unit = {},
) {
    val uiStateHolder = engine.uiState.collectAsStateWithLifecycle()
    val state = uiStateHolder.value
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current

    var showSettings by remember { mutableStateOf(false) }
    val photoQrSheetResultState = remember { mutableStateOf<QrScanResult?>(null) }
    val showShutterFlashState = remember { mutableStateOf(false) }
    val focusPointState = remember { mutableStateOf<Offset?>(null) }
    val showExposureControlState = remember { mutableStateOf(false) }
    val exposureInteractionTickState = remember { mutableIntStateOf(0) }
    var flipRotationCount by remember { mutableIntStateOf(0) }

    val latestScreenFlashCallback by rememberUpdatedState(onScreenFlashActiveChanged)
    LaunchedEffect(state.isScreenFlashActive) {
        latestScreenFlashCallback(state.isScreenFlashActive)
    }
    DisposableEffect(Unit) {
        onDispose {
            latestScreenFlashCallback(false)
        }
    }

    val targetIconRotation = when (state.deviceRotation) {
        Surface.ROTATION_90 -> -90f
        Surface.ROTATION_180 -> 180f
        Surface.ROTATION_270 -> 90f
        else -> 0f
    }
    val iconRotationDegrees by animateFloatAsState(
        targetValue = targetIconRotation,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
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
        photoQrSheetResultState.value = null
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
    val isReviewingCapture = pendingCapture != null
    LaunchedEffect(isReviewingCapture) {
        if (isReviewingCapture) {
            engine.unbindPreview()
        }
    }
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

            BoxWithConstraints(
                modifier = boxModifier,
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
                        .clip(RoundedCornerShape(if (compactOverlay) 22.dp else 28.dp))
                        .background(Color.Black),
                ) {
                    val showCompanion = currentState.isCompanionPreviewActive

                    Box(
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
                    ) {
                        // Single native FrameLayout hosting both PreviewView (COMPATIBLE TextureView)
                        // and preloaded companion TextureView. Both stay VISIBLE at alpha=1f at rest
                        // so HWUI keeps both SurfaceTexture BufferQueues draining at full 30fps, while
                        // lens handoff uses a 45ms pure-GPU RenderNode alpha crossfade + translationZ
                        // swap with zero Compose zIndex/layout passes.
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                val companionTv = TextureView(ctx)
                                val primaryPv = PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                }
                                companionTv.translationZ = 0f
                                companionTv.alpha = 1f
                                primaryPv.translationZ = 1f
                                primaryPv.alpha = 1f
                                FrameLayout(ctx).apply {
                                    addView(
                                        companionTv,
                                        FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                        ),
                                    )
                                    addView(
                                        primaryPv,
                                        FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                        ),
                                    )
                                    tag = false
                                    engine.attachCompanionTextureView(companionTv)
                                    engine.attachAndBind(lifecycleOwner, primaryPv)
                                }
                            },
                            update = { host ->
                                val prevShowing = (host.tag as? Boolean) ?: false
                                if (prevShowing != showCompanion && host.childCount >= 2) {
                                    host.tag = showCompanion
                                    val companionTv = host.getChildAt(0)
                                    val primaryPv = host.getChildAt(1)
                                    companionTv.animate().cancel()
                                    primaryPv.animate().cancel()
                                    if (showCompanion) {
                                        // Reveal ultrawide underneath by fading primary out over 45ms on GPU,
                                        // then swap translationZ and restore primary alpha=1f so its BufferQueue
                                        // keeps draining smoothly in the background.
                                        companionTv.alpha = 1f
                                        companionTv.translationZ = 0f
                                        primaryPv.translationZ = 1f
                                        primaryPv.animate()
                                            .alpha(0f)
                                            .setDuration(55L)
                                            .withEndAction {
                                                if ((host.tag as? Boolean) == true) {
                                                    primaryPv.translationZ = 0f
                                                    companionTv.translationZ = 1f
                                                    primaryPv.alpha = 1f
                                                }
                                            }
                                            .start()
                                    } else {
                                        // Reveal primary underneath by fading ultrawide out over 45ms on GPU,
                                        // then swap translationZ and restore ultrawide alpha=1f.
                                        primaryPv.alpha = 1f
                                        primaryPv.translationZ = 0f
                                        companionTv.translationZ = 1f
                                        companionTv.animate()
                                            .alpha(0f)
                                            .setDuration(55L)
                                            .withEndAction {
                                                if ((host.tag as? Boolean) == false) {
                                                    companionTv.translationZ = 0f
                                                    primaryPv.translationZ = 1f
                                                    companionTv.alpha = 1f
                                                }
                                            }
                                            .start()
                                    }
                                }
                            },
                            onRelease = { host ->
                                if (host.childCount >= 2) {
                                    val primaryPv = host.getChildAt(1) as? PreviewView
                                    if (primaryPv != null) {
                                        engine.detachPreviewIfCurrent(primaryPv)
                                    }
                                }
                            },
                        )
                    }

                    var lastTransitionSnapshot by remember { mutableStateOf<LensTransitionSnapshot?>(null) }
                    val activeSnapshot = currentState.lensTransitionSnapshot
                    if (activeSnapshot != null) {
                        lastTransitionSnapshot = activeSnapshot
                    }
                    val isHoldingSnapshot = activeSnapshot != null
                    val snapshotAlpha by animateFloatAsState(
                        targetValue = if (isHoldingSnapshot) 1f else 0f,
                        animationSpec = if (isHoldingSnapshot) snap() else tween(durationMillis = 175),
                        finishedListener = {
                            if (!isHoldingSnapshot) {
                                lastTransitionSnapshot = null
                            }
                        },
                        label = "lens_transition_alpha",
                    )
                    val snapshotBlur by animateDpAsState(
                        targetValue = if (isHoldingSnapshot) 14.dp else 0.dp,
                        animationSpec = tween(durationMillis = if (isHoldingSnapshot) 140 else 160),
                        label = "lens_transition_blur",
                    )
                    val snapshotScale by animateFloatAsState(
                        targetValue = when {
                            !isHoldingSnapshot -> 1.0f
                            lastTransitionSnapshot?.isZoomingOut == true -> 1.0f
                            else -> 1.10f
                        },
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "lens_transition_scale",
                    )
                    lastTransitionSnapshot?.let { snapShot ->
                        if (snapshotAlpha > 0.01f) {
                            Image(
                                bitmap = snapShot.bitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        alpha = snapshotAlpha
                                        scaleX = snapshotScale
                                        scaleY = snapshotScale
                                    }
                                    .blur(
                                        radius = snapshotBlur.coerceAtLeast(0.dp),
                                        edgeTreatment = BlurredEdgeTreatment.Rectangle,
                                    ),
                            )
                        }
                    }

                    if (currentState.showGrid && currentState.mode != CameraMode.QR) {
                        RuleOfThirdsGrid(modifier = Modifier.fillMaxSize())
                    }

                    currentFocus?.let { pt ->
                        FocusRingIndicator(
                            point = pt,
                            isLocked = currentState.isAeAfLocked,
                        )
                    }

                if (currentState.mode == CameraMode.QR) {
                    QrReticleOverlay(modifier = Modifier.fillMaxSize())
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = !currentState.isCameraReady && !currentState.isSwitchingLens,
                    enter = fadeIn(tween(durationMillis = 180, delayMillis = 140)),
                    exit = fadeOut(tween(durationMillis = 150)),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    ContainedLoadingIndicator()
                }

                val viewfinderMotion = MaterialTheme.motionScheme
                val extBadge = currentState.activeExtensionLabel
                androidx.compose.animation.AnimatedVisibility(
                    visible = extBadge != null && currentState.recordingState == RecordingState.IDLE,
                    enter = fadeIn(tween(180)) + scaleIn(
                        initialScale = 0.88f,
                        animationSpec = viewfinderMotion.fastSpatialSpec(),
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
                        animationSpec = viewfinderMotion.fastSpatialSpec(),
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
                                        animationSpec = viewfinderMotion.fastSpatialSpec(),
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
                            FilledTonalButton(
                                onClick = { latestPickQrFromGallery() },
                                shapes = ButtonDefaults.shapes(),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.qr_pick_gallery),
                                    style = MaterialTheme.typography.labelLargeEmphasized,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                } else {
                    val photoQrHint = currentState.photoQrHint
                    val showPhotoQrPill = currentState.mode == CameraMode.PHOTO &&
                        photoQrHint != null &&
                        !currentState.isSecureMode &&
                        currentState.countdownSeconds == 0
                    val showZoomControls = currentState.zoomPresets.size > 1 ||
                        currentState.maxZoomRatio > currentState.minZoomRatio + 0.05f
                    if (showPhotoQrPill || showZoomControls) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    bottom = if (compactOverlay) 10.dp else 14.dp,
                                    start = 12.dp,
                                    end = 12.dp,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = showPhotoQrPill,
                                enter = fadeIn(tween(180)) + slideInVertically(
                                    animationSpec = viewfinderMotion.fastSpatialSpec(),
                                ) { it / 2 },
                                exit = fadeOut(tween(160)) + slideOutVertically { it / 2 },
                            ) {
                                if (photoQrHint != null) {
                                    PhotoQrFloatingPill(
                                        result = photoQrHint,
                                        onPrimaryTap = {
                                            val handled = executePrimaryQrAction(context, photoQrHint)
                                            if (!handled) {
                                                photoQrSheetResultState.value = photoQrHint
                                            }
                                            engine.dismissPhotoQrHint(suppressSameCode = false)
                                        },
                                        onDismiss = { engine.dismissPhotoQrHint(suppressSameCode = true) },
                                    )
                                }
                            }

                            if (showZoomControls) {
                                ZoomControlBar(
                                    currentZoom = currentState.zoomRatio,
                                    minZoom = currentState.minZoomRatio,
                                    maxZoom = currentState.maxZoomRatio,
                                    presets = currentState.zoomPresets,
                                    resetKey = Pair(currentState.mode, currentState.isFrontCamera),
                                    onSelectZoom = engine::setZoomRatio,
                                    onAnimateZoom = engine::animateZoomTo,
                                )
                            }
                        }
                    }
                }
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

    Box(modifier = Modifier.fillMaxSize()) {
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
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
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

        // Front Camera Screen Flash warm-white full-screen overlay (edge-to-edge)
        androidx.compose.animation.AnimatedVisibility(
            visible = state.isScreenFlashActive,
            enter = fadeIn(tween(75)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFFBF2)),
            )
        }
    }

    val activePhotoQrSheet = photoQrSheetResultState.value
    if (activePhotoQrSheet != null && !state.isSecureMode) {
        val qrSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { photoQrSheetResultState.value = null },
            sheetState = qrSheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                QrResultCard(
                    result = activePhotoQrSheet,
                    onDismiss = { photoQrSheetResultState.value = null },
                    modifier = Modifier.widthIn(max = 520.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                    tonalElevation = 0.dp,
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
            onVideoFpsSelected = engine::setVideoFps,
            onCapturePrioritySelected = engine::setCapturePriority,
            onShowGridChanged = engine::setShowGrid,
            onShutterSoundChanged = engine::setShutterSound,
            onMirrorSelfieChanged = engine::setMirrorSelfie,
            onSaveLocationChanged = onSaveLocationToggle,
            onHdrChanged = engine::setHdrEnabled,
            onAutoQrInPhotoModeChanged = engine::setAutoQrInPhotoMode,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val motionScheme = MaterialTheme.motionScheme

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
                    animationSpec = motionScheme.fastSpatialSpec(),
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

                        if (state.isFlashAvailable) {
                            val displayedFlash = when {
                                state.canUseScreenFlash -> {
                                    if (state.flashOption == FlashOption.TORCH) FlashOption.OFF else state.flashOption
                                }
                                state.mode == CameraMode.VIDEO || state.mode == CameraMode.QR -> {
                                    if (state.flashOption == FlashOption.TORCH) FlashOption.TORCH else FlashOption.OFF
                                }
                                else -> state.flashOption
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
                                    val flashDescRes = if (state.canUseScreenFlash) {
                                        when (opt) {
                                            FlashOption.OFF -> R.string.flash_screen_off
                                            FlashOption.AUTO -> R.string.flash_screen_auto
                                            FlashOption.ON, FlashOption.TORCH -> R.string.flash_screen_on
                                        }
                                    } else {
                                        when (opt) {
                                            FlashOption.OFF -> R.string.flash_off
                                            FlashOption.AUTO -> R.string.flash_auto
                                            FlashOption.ON -> R.string.flash_on
                                            FlashOption.TORCH -> R.string.flash_torch
                                        }
                                    }
                                    Icon(
                                        imageVector = flashIcon,
                                        contentDescription = stringResource(flashDescRes),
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
                                if (state.is60FpsSupported && state.videoFps >= 60) {
                                    "${state.videoQuality.label} · 60"
                                } else {
                                    state.videoQuality.label
                                }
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
            MaterialTheme.colorScheme.error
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
                            MaterialTheme.colorScheme.onError.copy(alpha = dotAlpha)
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
                color = if (isPaused) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onError,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun zoomToLogProgress(zoom: Float, minZoom: Float, maxZoom: Float): Float {
    val safeMin = minZoom.coerceAtLeast(0.1f)
    val safeMax = maxZoom.coerceAtLeast(safeMin + 0.01f)
    val clamped = zoom.coerceIn(safeMin, safeMax)
    val denom = ln((safeMax / safeMin).toDouble())
    if (!denom.isFinite() || denom <= 0.0) return 0f
    return (ln((clamped / safeMin).toDouble()) / denom).toFloat().coerceIn(0f, 1f)
}

private fun logProgressToZoom(progress: Float, minZoom: Float, maxZoom: Float): Float {
    val safeMin = minZoom.coerceAtLeast(0.1f)
    val safeMax = maxZoom.coerceAtLeast(safeMin + 0.01f)
    val p = progress.coerceIn(0f, 1f).toDouble()
    val ratio = safeMin.toDouble() * exp(p * ln((safeMax / safeMin).toDouble()))
    return ratio.toFloat().coerceIn(safeMin, safeMax)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ZoomControlBar(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    presets: List<ZoomPreset>,
    resetKey: Any,
    onSelectZoom: (Float) -> Unit,
    onAnimateZoom: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var isSliderExpanded by remember { mutableStateOf(false) }
    var isActivelyScrubbing by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var lastDetentPresetIdx by remember { mutableIntStateOf(-1) }
    var barCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val latestZoom by rememberUpdatedState(currentZoom)
    val latestExpanded by rememberUpdatedState(isSliderExpanded)
    val latestOnSelectZoom by rememberUpdatedState(onSelectZoom)
    val latestOnAnimateZoom by rememberUpdatedState(onAnimateZoom)
    val latestPresets by rememberUpdatedState(presets)
    val canExpandSlider = maxZoom > minZoom + 0.05f

    LaunchedEffect(resetKey) {
        isSliderExpanded = false
        isActivelyScrubbing = false
    }

    LaunchedEffect(isSliderExpanded, isActivelyScrubbing, interactionTick) {
        if (isSliderExpanded && !isActivelyScrubbing) {
            delay(2200L)
            isSliderExpanded = false
        }
    }

    fun applyZoomWithDetent(targetZoom: Float) {
        latestOnSelectZoom(targetZoom)
        val hitIdx = latestPresets.indexOfFirst { abs(it.ratio - targetZoom) <= 0.045f * it.ratio.coerceAtLeast(1f) }
        if (hitIdx >= 0 && hitIdx != lastDetentPresetIdx) {
            lastDetentPresetIdx = hitIdx
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else if (hitIdx < 0) {
            lastDetentPresetIdx = -1
        }
    }

    fun toRootX(localPos: Offset): Float {
        val c = barCoords
        return if (c != null && c.isAttached) c.localToRoot(localPos).x else localPos.x
    }

    val sweepDistancePx = with(density) { 240.dp.toPx() }

    Box(
        modifier = modifier
            .onGloballyPositioned { barCoords = it }
            .pointerInput(minZoom, maxZoom, canExpandSlider) {
                if (!canExpandSlider) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (latestExpanded) return@awaitEachGesture

                    // Track in screen/root X coordinates so expanding the pill bar into the wider
                    // ContinuousZoomRuler never shifts the drag origin or yanks zoom back above 1.0x.
                    val startRootX = toRootX(down.position)
                    val startProgress = zoomToLogProgress(latestZoom, minZoom, maxZoom)
                    var scrubOriginRootX = startRootX
                    var enteredScrub = false
                    val deadline = System.currentTimeMillis() + 300L

                    while (!enteredScrub) {
                        val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                        val ev = withTimeoutOrNull(remaining) {
                            awaitPointerEvent(PointerEventPass.Initial)
                        }
                        if (ev == null) {
                            enteredScrub = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            isSliderExpanded = true
                            isActivelyScrubbing = true
                            break
                        }
                        val change = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            return@awaitEachGesture
                        }
                        val curRootX = toRootX(change.position)
                        val dx = curRootX - startRootX
                        if (abs(dx) > touchSlop) {
                            enteredScrub = true
                            scrubOriginRootX = startRootX
                            isSliderExpanded = true
                            isActivelyScrubbing = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            change.consume()
                            val deltaProg = (curRootX - scrubOriginRootX) / sweepDistancePx
                            applyZoomWithDetent(logProgressToZoom(startProgress + deltaProg, minZoom, maxZoom))
                        }
                    }

                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val change = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull()
                        ev.changes.forEach { it.consume() }
                        if (change == null || !ev.changes.any { it.pressed }) {
                            break
                        }
                        val deltaProg = (toRootX(change.position) - scrubOriginRootX) / sweepDistancePx
                        applyZoomWithDetent(logProgressToZoom(startProgress + deltaProg, minZoom, maxZoom))
                    }
                    isActivelyScrubbing = false
                    interactionTick += 1
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedContent(
            targetState = isSliderExpanded && canExpandSlider,
            transitionSpec = {
                (fadeIn(tween(90)) togetherWith fadeOut(tween(70))) using
                    SizeTransform(clip = false) { _, _ -> snap() }
            },
            label = "zoomControlMode",
        ) { expanded ->
            if (expanded) {
                ContinuousZoomRuler(
                    currentZoom = currentZoom,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    presets = presets,
                    onZoomChange = { z -> applyZoomWithDetent(z) },
                    onScrubbingChanged = { active ->
                        isActivelyScrubbing = active
                        if (!active) {
                            interactionTick += 1
                        }
                    },
                    onPresetSelected = { ratio ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnAnimateZoom(ratio)
                        interactionTick += 1
                    },
                )
            } else {
                ZoomPresetPillBar(
                    currentZoom = currentZoom,
                    presets = presets,
                    canExpandSlider = canExpandSlider,
                    onSelectZoom = { ratio ->
                        latestOnAnimateZoom(ratio)
                    },
                    onExpandSlider = {
                        isSliderExpanded = true
                        interactionTick += 1
                    },
                )
            }
        }
    }
}

@Composable
private fun ContinuousZoomRuler(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    presets: List<ZoomPreset>,
    onZoomChange: (Float) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onPresetSelected: (Float) -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainerColor = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainerColor = MaterialTheme.colorScheme.onPrimaryContainer
    val progress = zoomToLogProgress(currentZoom, minZoom, maxZoom)
    val latestOnZoomChange by rememberUpdatedState(onZoomChange)
    val latestOnScrubbingChanged by rememberUpdatedState(onScrubbingChanged)
    val presetPositions = remember(presets, minZoom, maxZoom) {
        presets.map { it to zoomToLogProgress(it.ratio, minZoom, maxZoom) }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.widthIn(max = 320.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = primaryContainerColor.copy(alpha = 0.94f),
        ) {
            Text(
                text = String.format(Locale.US, "%.1fx", currentZoom),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = onPrimaryContainerColor,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
            )
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Black.copy(alpha = 0.68f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .pointerInput(minZoom, maxZoom) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                latestOnScrubbingChanged(true)
                                val padPx = 8.dp.toPx()
                                fun updateFromX(x: Float) {
                                    val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                                    val p = ((x - padPx) / usable).coerceIn(0f, 1f)
                                    latestOnZoomChange(logProgressToZoom(p, minZoom, maxZoom))
                                }
                                updateFromX(down.position.x)
                                down.consume()
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val change = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull()
                                    if (change == null || !ev.changes.any { it.pressed }) break
                                    updateFromX(change.position.x)
                                    change.consume()
                                }
                                latestOnScrubbingChanged(false)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val pad = 8.dp.toPx()
                        val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
                        val centerY = size.height / 2f
                        val tickCount = 36

                        // Fine logarithmic scale ticks
                        for (i in 0..tickCount) {
                            val frac = i.toFloat() / tickCount.toFloat()
                            val x = pad + frac * trackW
                            val isMajor = i % 6 == 0
                            val halfH = if (isMajor) 8.dp.toPx() else 4.5.dp.toPx()
                            drawLine(
                                color = Color.White.copy(alpha = if (isMajor) 0.52f else 0.28f),
                                start = Offset(x, centerY - halfH),
                                end = Offset(x, centerY + halfH),
                                strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }

                        // Highlight optical/preset milestones along the ruler
                        for ((_, pos) in presetPositions) {
                            val px = pad + pos * trackW
                            val halfH = 11.dp.toPx()
                            drawLine(
                                color = Color.White.copy(alpha = 0.88f),
                                start = Offset(px, centerY - halfH),
                                end = Offset(px, centerY + halfH),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }

                        // Active zoom track fill & tactile indicator needle
                        val activeX = pad + progress * trackW
                        drawLine(
                            color = primaryColor.copy(alpha = 0.65f),
                            start = Offset(pad, centerY),
                            end = Offset(activeX, centerY),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = primaryColor,
                            start = Offset(activeX, centerY - 13.dp.toPx()),
                            end = Offset(activeX, centerY + 13.dp.toPx()),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 4.5.dp.toPx(),
                            center = Offset(activeX, centerY),
                        )
                    }
                }

                // Quick preset tap row underneath the ruler
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    presets.forEach { preset ->
                        val isNear = abs(currentZoom - preset.ratio) <= 0.08f * preset.ratio.coerceAtLeast(1f)
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isNear) FontWeight.Bold else FontWeight.Medium,
                            color = if (isNear) primaryColor else Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(bounded = true),
                                    onClick = { onPresetSelected(preset.ratio) },
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ZoomPresetPillBar(
    currentZoom: Float,
    presets: List<ZoomPreset>,
    canExpandSlider: Boolean,
    onSelectZoom: (Float) -> Unit,
    onExpandSlider: () -> Unit,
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
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "zoomPad",
                )
                val displayText = if (isSelected && abs(currentZoom - preset.ratio) > 0.15f) {
                    String.format(Locale.US, "%.1fx", currentZoom)
                } else {
                    preset.label
                }

                ExpressivePressSurface(
                    onClick = {
                        if (isSelected && canExpandSlider) {
                            onExpandSlider()
                        } else {
                            onSelectZoom(preset.ratio)
                        }
                    },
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
private fun PhotoQrFloatingPill(
    result: QrScanResult,
    onPrimaryTap: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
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

    val lowerRaw = remember(result.rawValue) { result.rawValue.lowercase(Locale.US) }
    val actionTitle = when (result.type) {
        QrContentType.URL -> stringResource(R.string.qr_pill_open_link)
        QrContentType.WIFI -> stringResource(R.string.qr_action_wifi_connect)
        QrContentType.APP_URI -> when {
            lowerRaw.startsWith("weixin://") || lowerRaw.startsWith("wxp://") -> stringResource(R.string.qr_pill_wechat)
            lowerRaw.startsWith("alipays://") -> stringResource(R.string.qr_pill_alipay)
            else -> stringResource(R.string.qr_action_open_app)
        }
        QrContentType.PHONE -> stringResource(R.string.qr_action_call)
        QrContentType.EMAIL -> stringResource(R.string.qr_action_email)
        QrContentType.SMS -> stringResource(R.string.qr_action_sms)
        QrContentType.CONTACT -> stringResource(R.string.qr_action_contact)
        QrContentType.GEO -> stringResource(R.string.qr_pill_open_location)
        QrContentType.TEXT -> stringResource(R.string.qr_pill_view_text)
    }

    val snippet = remember(result) {
        when (result.type) {
            QrContentType.URL -> runCatching { Uri.parse(result.rawValue).host }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: result.rawValue
            QrContentType.WIFI -> result.wifiSsid?.takeIf { it.isNotBlank() }
            QrContentType.CONTACT -> result.contactName?.takeIf { it.isNotBlank() }
                ?: result.contactPhone?.takeIf { it.isNotBlank() }
            QrContentType.SMS -> result.smsNumber?.takeIf { it.isNotBlank() }
            QrContentType.PHONE -> result.rawValue.removePrefix("tel:").removePrefix("TEL:").takeIf { it.isNotBlank() }
            QrContentType.EMAIL -> result.rawValue.removePrefix("mailto:").removePrefix("MAILTO:").takeIf { it.isNotBlank() }
            QrContentType.APP_URI -> null
            QrContentType.GEO -> null
            QrContentType.TEXT -> result.rawValue
        }
    }

    Surface(
        modifier = modifier.widthIn(max = 310.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = true),
                        onClick = onPrimaryTap,
                    )
                    .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Column(modifier = Modifier.widthIn(max = 200.dp)) {
                    Text(
                        text = actionTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!snippet.isNullOrBlank()) {
                        Text(
                            text = snippet,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            ExpressiveCameraIconButton(
                onClick = onDismiss,
                size = 30.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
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
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shutterOuterScale",
    )
    val innerSquash by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.90f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shutterInnerSquash",
    )

    val isRecording = recordingState != RecordingState.IDLE
    val idleInnerDiameter = (outerSize - 16.dp).coerceAtLeast(48.dp)
    val recInnerSize = (outerSize * 0.40f).coerceAtLeast(26.dp)
    // Compose 1.13 safe: coerceAtLeast(0.dp) guards all animated Dp targets
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) recInnerSize else idleInnerDiameter,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shutterInnerSize",
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 10.dp else (idleInnerDiameter / 2),
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GalleryThumbButton(
    media: MediaThumbnail?,
    iconRotation: Float,
    size: Dp = 56.dp,
    onClick: () -> Unit,
) {
    val motionScheme = MaterialTheme.motionScheme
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
                    animationSpec = motionScheme.fastSpatialSpec(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "mode_pill_offset",
                )
                val indicatorWidthPx by animateFloatAsState(
                    targetValue = activeBounds.second,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QrResultCard(
    result: QrScanResult,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
    tonalElevation: Dp = 6.dp,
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
        color = containerColor,
        tonalElevation = tonalElevation,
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
                        style = MaterialTheme.typography.titleMediumEmphasized,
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
                                    launchWifiQrConnect(context, ssid, pass)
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QrActionPill(
    icon: ImageVector,
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val buttonContent: @Composable RowScope.() -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = if (primary) {
                MaterialTheme.typography.labelLargeEmphasized
            } else {
                MaterialTheme.typography.labelLarge
            },
            maxLines = 1,
            softWrap = false,
        )
    }
    if (primary) {
        Button(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
            content = buttonContent,
        )
    } else {
        FilledTonalButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
            content = buttonContent,
        )
    }
}

private fun executePrimaryQrAction(context: Context, result: QrScanResult): Boolean {
    return when (result.type) {
        QrContentType.URL, QrContentType.APP_URI, QrContentType.EMAIL, QrContentType.PHONE, QrContentType.GEO -> {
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
            true
        }
        QrContentType.SMS -> {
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
            true
        }
        QrContentType.CONTACT -> {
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
            true
        }
        QrContentType.WIFI -> {
            val ssid = result.wifiSsid
            val pass = result.wifiPassword
            if (ssid.isNullOrBlank()) {
                return false
            }
            launchWifiQrConnect(context, ssid, pass)
            true
        }
        QrContentType.TEXT -> false
    }
}

private fun launchWifiQrConnect(context: Context, ssid: String, pass: String?) {
    runCatching {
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
