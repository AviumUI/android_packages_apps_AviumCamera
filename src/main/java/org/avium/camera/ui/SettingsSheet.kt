/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.avium.camera.R
import org.avium.camera.engine.AspectRatioOption
import org.avium.camera.engine.CameraUiState
import org.avium.camera.engine.CapturePriority
import org.avium.camera.engine.VideoQualityOption

/**
 * Reusable MD3E tactile surface with expressive motion spring press scale, bounded ripple, and haptic feedback.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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
 * Compact tactile icon button with expressive motion press bounce, bounded circular ripple, and haptic response.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val haptic = LocalHapticFeedback.current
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

    val segmentedCardColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onSurface,
        supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                    .padding(horizontal = if (isCompactWidth) 14.dp else 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )

                Text(
                    text = stringResource(R.string.settings_section_capture),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
                )

                // Official MD3E SegmentedListItem group with Connected FilledTonalToggleButton selectors
                val captureRowCount = if (state.is60FpsSupported) 4 else 3
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = captureRowCount),
                        colors = segmentedCardColors,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 72.dp),
                    ) {
                        ConnectedOptionSettingContent(
                            title = stringResource(R.string.settings_aspect_ratio),
                            options = AspectRatioOption.entries.map { it to it.label },
                            selected = state.aspectRatio,
                            isCompact = isCompactWidth,
                            onSelect = onAspectRatioSelected,
                        )
                    }

                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = captureRowCount),
                        colors = segmentedCardColors,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 72.dp),
                    ) {
                        ConnectedOptionSettingContent(
                            title = stringResource(R.string.settings_video_quality),
                            options = state.supportedVideoQualities.map { it to it.label },
                            selected = state.videoQuality,
                            isCompact = isCompactWidth,
                            onSelect = onVideoQualitySelected,
                        )
                    }

                    if (state.is60FpsSupported) {
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 2, count = captureRowCount),
                            colors = segmentedCardColors,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 72.dp),
                        ) {
                            ConnectedOptionSettingContent(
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

                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(
                            index = captureRowCount - 1,
                            count = captureRowCount,
                        ),
                        colors = segmentedCardColors,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 72.dp),
                    ) {
                        ConnectedOptionSettingContent(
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

                Text(
                    text = stringResource(R.string.settings_section_behavior),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
                )

                // Official MD3E SegmentedListItem preferences group
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    behaviorItems.forEachIndexed { index, item ->
                        SegmentedListItem(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                item.onCheckedChange(!item.checked)
                            },
                            shapes = ListItemDefaults.segmentedShapes(
                                index = index,
                                count = behaviorItems.size,
                            ),
                            colors = segmentedCardColors,
                            modifier = Modifier.defaultMinSize(minHeight = 72.dp),
                            supportingContent = {
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            trailingContent = {
                                Switch(
                                    checked = item.checked,
                                    onCheckedChange = null,
                                    thumbContent = {
                                        Icon(
                                            imageVector = if (item.checked) Icons.Rounded.Check else Icons.Rounded.Close,
                                            contentDescription = null,
                                            modifier = Modifier.size(SwitchDefaults.IconSize),
                                            tint = if (item.checked) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                        )
                                    },
                                )
                            },
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> ConnectedOptionSettingContent(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    isCompact: Boolean,
    onSelect: (T) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val toggleColors = ToggleButtonDefaults.filledTonalToggleButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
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
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { index, (value, label) ->
                val isSelected = value == selected
                val shapes = when {
                    options.size <= 1 -> ToggleButtonDefaults.shapesFor(ButtonDefaults.MinHeight)
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                FilledTonalToggleButton(
                    checked = isSelected,
                    onCheckedChange = {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(value)
                        }
                    },
                    shapes = shapes,
                    colors = toggleColors,
                    contentPadding = PaddingValues(
                        horizontal = if (isCompact) 14.dp else 18.dp,
                        vertical = 8.dp,
                    ),
                ) {
                    Text(
                        text = label,
                        style = if (isSelected) {
                            MaterialTheme.typography.labelLargeEmphasized
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
