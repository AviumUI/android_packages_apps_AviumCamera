/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.avium.camera.R
import org.avium.camera.engine.AspectRatioOption
import org.avium.camera.engine.CameraUiState
import org.avium.camera.engine.CapturePriority
import org.avium.camera.engine.VideoQualityOption

/**
 * Material 3 Expressive segmented list item corner geometry.
 * Outer ends use generous 24dp corners; inner joints share tight 6dp corners separated by a 2dp gap.
 */
fun md3eSegmentedShape(
    index: Int,
    count: Int,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
): RoundedCornerShape {
    val safeOuter = outerRadius.coerceAtLeast(0.dp)
    val safeInner = innerRadius.coerceAtLeast(0.dp)
    if (count <= 1) return RoundedCornerShape(safeOuter)
    return when (index) {
        0 -> RoundedCornerShape(
            topStart = safeOuter,
            topEnd = safeOuter,
            bottomStart = safeInner,
            bottomEnd = safeInner,
        )
        count - 1 -> RoundedCornerShape(
            topStart = safeInner,
            topEnd = safeInner,
            bottomStart = safeOuter,
            bottomEnd = safeOuter,
        )
        else -> RoundedCornerShape(safeInner)
    }
}

/**
 * Material 3 Expressive segmented list surface with press corner morphing,
 * spring scale feedback, bounded ripple, and crisp haptic response.
 */
@Composable
fun ExpressiveSegmentedItemSurface(
    index: Int,
    count: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    hapticEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interactive = onClick != null && enabled
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val activePressed = isPressed && interactive
    val haptic = LocalHapticFeedback.current

    val isTop = count <= 1 || index == 0
    val isBottom = count <= 1 || index == count - 1

    val topRadius by animateDpAsState(
        targetValue = when {
            isTop -> if (activePressed) (outerRadius - 4.dp).coerceAtLeast(12.dp) else outerRadius
            activePressed -> 14.dp
            else -> innerRadius
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 520f,
        ),
        label = "cam_md3e_seg_top_r",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            isBottom -> if (activePressed) (outerRadius - 4.dp).coerceAtLeast(12.dp) else outerRadius
            activePressed -> 14.dp
            else -> innerRadius
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 520f,
        ),
        label = "cam_md3e_seg_bot_r",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (activePressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
        label = "cam_md3e_seg_scale",
    )

    val shape = RoundedCornerShape(
        topStart = topRadius.coerceAtLeast(0.dp),
        topEnd = topRadius.coerceAtLeast(0.dp),
        bottomStart = bottomRadius.coerceAtLeast(0.dp),
        bottomEnd = bottomRadius.coerceAtLeast(0.dp),
    )

    Surface(
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Box(
            modifier = if (onClick != null) {
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(bounded = true),
                        enabled = enabled,
                        onClick = {
                            if (hapticEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onClick()
                        },
                    )
            } else {
                Modifier.fillMaxWidth()
            },
        ) {
            content()
        }
    }
}

/**
 * Reusable MD3E tactile surface with spring press scale, bounded ripple, and crisp haptic feedback.
 */
@Composable
fun ExpressivePressSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    pressedScale: Float = 0.93f,
    activeScale: Float = 1f,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    hapticType: HapticFeedbackType? = HapticFeedbackType.TextHandleMove,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else activeScale,
        animationSpec = spring(dampingRatio = 0.54f, stiffness = 580f),
        label = "cam_expressive_press_scale",
    )

    Surface(
        shape = shape,
        color = color,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    ) {
        Box(
            modifier = Modifier.clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                onClick = {
                    if (hapticType != null) {
                        haptic.performHapticFeedback(hapticType)
                    }
                    onClick()
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/**
 * Compact tactile icon button with spring press bounce, bounded circular ripple, and haptic response.
 */
@Composable
fun ExpressiveCameraIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 42.dp,
    hapticType: HapticFeedbackType? = HapticFeedbackType.TextHandleMove,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.85f else 1f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = 600f),
        label = "cam_icon_btn_scale",
    )

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                onClick = {
                    if (hapticType != null) {
                        haptic.performHapticFeedback(hapticType)
                    }
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private data class SwitchSettingModel(
    val title: String,
    val subtitle: String,
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraSettingsSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onAspectRatioSelected: (AspectRatioOption) -> Unit,
    onVideoQualitySelected: (VideoQualityOption) -> Unit,
    onVideoFpsSelected: (Int) -> Unit,
    onCapturePrioritySelected: (CapturePriority) -> Unit,
    onShowGridChanged: (Boolean) -> Unit,
    onShutterSoundChanged: (Boolean) -> Unit,
    onMirrorSelfieChanged: (Boolean) -> Unit,
    onSaveLocationChanged: (Boolean) -> Unit,
    onHdrChanged: (Boolean) -> Unit,
    onAutoQrInPhotoModeChanged: (Boolean) -> Unit,
) {
    val config = LocalConfiguration.current
    val isCompactWidth = config.screenWidthDp < 360
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val gridTitle = stringResource(R.string.settings_grid)
    val gridDesc = stringResource(R.string.settings_grid_desc)
    val soundTitle = stringResource(R.string.settings_shutter_sound)
    val soundDesc = stringResource(R.string.settings_shutter_sound_desc)
    val mirrorTitle = stringResource(R.string.settings_mirror_selfie)
    val mirrorDesc = stringResource(R.string.settings_mirror_selfie_desc)
    val locationTitle = stringResource(R.string.settings_save_location)
    val locationDesc = stringResource(R.string.settings_save_location_desc)
    val hdrTitle = stringResource(R.string.settings_hdr)
    val hdrDesc = stringResource(R.string.settings_hdr_desc)
    val autoQrTitle = stringResource(R.string.settings_auto_qr)
    val autoQrDesc = stringResource(R.string.settings_auto_qr_desc)

    val behaviorItems = buildList {
        add(SwitchSettingModel(gridTitle, gridDesc, state.showGrid, onShowGridChanged))
        add(SwitchSettingModel(soundTitle, soundDesc, state.shutterSound, onShutterSoundChanged))
        add(SwitchSettingModel(mirrorTitle, mirrorDesc, state.mirrorSelfie, onMirrorSelfieChanged))
        add(SwitchSettingModel(locationTitle, locationDesc, state.saveLocation, onSaveLocationChanged))
        if (!state.isSecureMode) {
            add(SwitchSettingModel(autoQrTitle, autoQrDesc, state.autoQrInPhotoMode, onAutoQrInPhotoModeChanged))
        }
        if (state.isHdrSupported) {
            add(SwitchSettingModel(hdrTitle, hdrDesc, state.hdrEnabled, onHdrChanged))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (isCompactWidth) 14.dp else 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                Text(
                    text = stringResource(R.string.settings_section_capture),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                // MD3E Segmented Capture Settings Group (24dp outer / 6dp inner / 2dp gap)
                val captureRowCount = if (state.is60FpsSupported) 4 else 3
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExpressiveSegmentedItemSurface(
                        index = 0,
                        count = captureRowCount,
                        onClick = null,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        ChipSettingRow(
                            title = stringResource(R.string.settings_aspect_ratio),
                            options = AspectRatioOption.entries.map { it to it.label },
                            selected = state.aspectRatio,
                            isCompact = isCompactWidth,
                            onSelect = onAspectRatioSelected,
                        )
                    }

                    ExpressiveSegmentedItemSurface(
                        index = 1,
                        count = captureRowCount,
                        onClick = null,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        ChipSettingRow(
                            title = stringResource(R.string.settings_video_quality),
                            options = state.supportedVideoQualities.map { it to it.label },
                            selected = state.videoQuality,
                            isCompact = isCompactWidth,
                            onSelect = onVideoQualitySelected,
                        )
                    }

                    if (state.is60FpsSupported) {
                        ExpressiveSegmentedItemSurface(
                            index = 2,
                            count = captureRowCount,
                            onClick = null,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            ChipSettingRow(
                                title = stringResource(R.string.settings_video_fps),
                                options = listOf(
                                    30 to stringResource(R.string.settings_video_fps_30),
                                    60 to stringResource(R.string.settings_video_fps_60),
                                ),
                                selected = if (state.videoFps >= 60) 60 else 30,
                                isCompact = isCompactWidth,
                                onSelect = onVideoFpsSelected,
                            )
                        }
                    }

                    ExpressiveSegmentedItemSurface(
                        index = captureRowCount - 1,
                        count = captureRowCount,
                        onClick = null,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        ChipSettingRow(
                            title = stringResource(R.string.settings_capture_priority),
                            options = listOf(
                                CapturePriority.SPEED to stringResource(R.string.settings_priority_speed),
                                CapturePriority.QUALITY to stringResource(R.string.settings_priority_quality),
                            ),
                            selected = state.capturePriority,
                            isCompact = isCompactWidth,
                            onSelect = onCapturePrioritySelected,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = stringResource(R.string.settings_section_behavior),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                // MD3E Segmented Preferences Group (full-row clickable switches with press morph + haptic)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    behaviorItems.forEachIndexed { index, item ->
                        ExpressiveSegmentedItemSurface(
                            index = index,
                            count = behaviorItems.size,
                            onClick = { item.onCheckedChange(!item.checked) },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            SwitchSettingRow(
                                title = item.title,
                                subtitle = item.subtitle,
                                checked = item.checked,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> ChipSettingRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    isCompact: Boolean,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    label = "cam_setting_chip_bg",
                )
                val fgColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "cam_setting_chip_fg",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    },
                    label = "cam_setting_chip_border",
                )
                ExpressivePressSurface(
                    onClick = { onSelect(value) },
                    shape = CircleShape,
                    color = bgColor,
                    contentColor = fgColor,
                    border = BorderStroke(1.dp, borderColor),
                    pressedScale = 0.92f,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = fgColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(
                            horizontal = if (isCompact) 13.dp else 16.dp,
                            vertical = 9.dp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}
