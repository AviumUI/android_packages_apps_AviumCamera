/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.ui

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.avium.camera.R
import org.avium.camera.engine.PendingIntentCapture

@Composable
fun CaptureReviewScreen(
    capture: PendingIntentCapture,
    onRetake: () -> Unit,
    onConfirm: () -> Unit,
) {
    var videoViewRef by remember(capture.file) { mutableStateOf<VideoView?>(null) }
    var isPlaying by remember(capture.file) { mutableStateOf(false) }
    var hasStartedPlayback by remember(capture.file) { mutableStateOf(false) }

    fun stopVideoSafely() {
        runCatching {
            videoViewRef?.let { vv ->
                if (vv.isPlaying) vv.pause()
                vv.stopPlayback()
            }
        }
        isPlaying = false
    }

    fun toggleVideoPlayback() {
        val vv = videoViewRef ?: return
        runCatching {
            if (vv.isPlaying) {
                vv.pause()
                isPlaying = false
            } else {
                hasStartedPlayback = true
                vv.start()
                isPlaying = true
            }
        }
    }

    DisposableEffect(capture.file) {
        onDispose {
            stopVideoSafely()
        }
    }

    BackHandler(
        onBack = {
            stopVideoSafely()
            onRetake()
        },
    )

    val imageBitmap = remember(capture.previewBitmap) {
        capture.previewBitmap?.asImageBitmap()
    }
    var entered by remember(capture.file) { mutableStateOf(false) }
    LaunchedEffect(capture.file) {
        entered = true
    }
    val previewScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.95f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "review_preview_scale",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
    ) {
        val isCompactWidth = this@BoxWithConstraints.maxWidth < 360.dp
        val isShortHeight = this@BoxWithConstraints.maxHeight < 540.dp
        val btnHeight = if (isShortHeight) 52.dp else 60.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (isCompactWidth) 12.dp else 16.dp,
                    vertical = if (isShortHeight) 8.dp else 12.dp,
                ),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .graphicsLayer {
                        scaleX = previewScale
                        scaleY = previewScale
                    }
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (capture.isVideo) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = ::toggleVideoPlayback,
                            ),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                val vv = VideoView(ctx).apply {
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        Gravity.CENTER,
                                    )
                                    setVideoPath(capture.file.absolutePath)
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = false
                                        runCatching { seekTo(1) }
                                    }
                                    setOnCompletionListener {
                                        isPlaying = false
                                        runCatching { seekTo(1) }
                                    }
                                    setOnErrorListener { _, _, _ ->
                                        isPlaying = false
                                        true
                                    }
                                }
                                videoViewRef = vv
                                addView(vv)
                            }
                        },
                    )
                    if (!hasStartedPlayback && imageBitmap != null) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    ExpressivePressSurface(
                        onClick = ::toggleVideoPlayback,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                            alpha = if (isPlaying) 0.72f else 0.90f,
                        ),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        pressedScale = 0.90f,
                        modifier = Modifier
                            .align(if (isPlaying) Alignment.BottomCenter else Alignment.Center)
                            .padding(bottom = if (isPlaying) 18.dp else 0.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(
                                    if (isPlaying) R.string.review_pause_video else R.string.review_play_video,
                                ),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Text(
                                text = when {
                                    isPlaying -> stringResource(R.string.review_pause_video)
                                    capture.durationMs > 0L -> formatDuration(capture.durationMs)
                                    else -> stringResource(R.string.review_play_video)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (isShortHeight) 12.dp else 20.dp))

            Row(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isCompactWidth) 4.dp else 16.dp,
                        vertical = if (isShortHeight) 4.dp else 10.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExpressivePressSurface(
                    onClick = {
                        stopVideoSafely()
                        onRetake()
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    pressedScale = 0.92f,
                    hapticType = HapticFeedbackType.TextHandleMove,
                    modifier = Modifier
                        .weight(1f)
                        .height(btnHeight),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.review_retake),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.review_retake),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                ExpressivePressSurface(
                    onClick = {
                        stopVideoSafely()
                        onConfirm()
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    pressedScale = 0.92f,
                    hapticType = HapticFeedbackType.LongPress,
                    modifier = Modifier
                        .weight(1f)
                        .height(btnHeight),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.review_confirm),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = stringResource(R.string.review_confirm),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
