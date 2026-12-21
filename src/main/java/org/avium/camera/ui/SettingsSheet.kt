/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.avium.camera.R
import org.avium.camera.engine.AspectRatioOption
import org.avium.camera.engine.CameraUiState
import org.avium.camera.engine.CapturePriority
import org.avium.camera.engine.VideoQualityOption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraSettingsSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onAspectRatioSelected: (AspectRatioOption) -> Unit,
    onVideoQualitySelected: (VideoQualityOption) -> Unit,
    onCapturePrioritySelected: (CapturePriority) -> Unit,
    onShowGridChanged: (Boolean) -> Unit,
    onShutterSoundChanged: (Boolean) -> Unit,
    onMirrorSelfieChanged: (Boolean) -> Unit,
    onSaveLocationChanged: (Boolean) -> Unit,
    onHdrChanged: (Boolean) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Text(
                text = stringResource(R.string.settings_section_capture),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ChipSettingRow(
                        title = stringResource(R.string.settings_aspect_ratio),
                        options = AspectRatioOption.entries.map { it to it.label },
                        selected = state.aspectRatio,
                        onSelect = onAspectRatioSelected,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    ChipSettingRow(
                        title = stringResource(R.string.settings_video_quality),
                        options = VideoQualityOption.entries.map { it to it.label },
                        selected = state.videoQuality,
                        onSelect = onVideoQualitySelected,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    ChipSettingRow(
                        title = stringResource(R.string.settings_capture_priority),
                        options = listOf(
                            CapturePriority.SPEED to stringResource(R.string.settings_priority_speed),
                            CapturePriority.QUALITY to stringResource(R.string.settings_priority_quality),
                        ),
                        selected = state.capturePriority,
                        onSelect = onCapturePrioritySelected,
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_section_behavior),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_grid),
                        subtitle = stringResource(R.string.settings_grid_desc),
                        checked = state.showGrid,
                        onCheckedChange = onShowGridChanged,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_shutter_sound),
                        subtitle = stringResource(R.string.settings_shutter_sound_desc),
                        checked = state.shutterSound,
                        onCheckedChange = onShutterSoundChanged,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_mirror_selfie),
                        subtitle = stringResource(R.string.settings_mirror_selfie_desc),
                        checked = state.mirrorSelfie,
                        onCheckedChange = onMirrorSelfieChanged,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_save_location),
                        subtitle = stringResource(R.string.settings_save_location_desc),
                        checked = state.saveLocation,
                        onCheckedChange = onSaveLocationChanged,
                    )
                    if (state.isHdrSupported) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        SwitchSettingRow(
                            title = stringResource(R.string.settings_hdr),
                            subtitle = stringResource(R.string.settings_hdr_desc),
                            checked = state.hdrEnabled,
                            onCheckedChange = onHdrChanged,
                        )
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
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(value) },
                    label = { Text(text = label, style = MaterialTheme.typography.labelLarge) },
                    shape = RoundedCornerShape(16.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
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
            onCheckedChange = onCheckedChange,
        )
    }
}
