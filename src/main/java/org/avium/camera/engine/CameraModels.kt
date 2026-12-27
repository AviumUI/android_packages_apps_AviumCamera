/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.video.Quality
import java.io.File

enum class CameraMode {
    PHOTO,
    VIDEO,
    NIGHT,
    PORTRAIT,
    QR,
}

enum class FlashOption {
    OFF,
    AUTO,
    ON,
    TORCH;

    fun toImageCaptureFlashMode(): Int = when (this) {
        OFF -> ImageCapture.FLASH_MODE_OFF
        AUTO -> ImageCapture.FLASH_MODE_AUTO
        ON -> ImageCapture.FLASH_MODE_ON
        TORCH -> ImageCapture.FLASH_MODE_OFF
    }
}

enum class TimerOption(val seconds: Int) {
    OFF(0),
    THREE(3),
    TEN(10);

    fun next(): TimerOption = when (this) {
        OFF -> THREE
        THREE -> TEN
        TEN -> OFF
    }
}

enum class AspectRatioOption(val label: String) {
    RATIO_4_3("4:3"),
    RATIO_16_9("16:9");

    fun toStrategy(): AspectRatioStrategy = when (this) {
        RATIO_4_3 -> AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        RATIO_16_9 -> AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
    }

    fun next(): AspectRatioOption = when (this) {
        RATIO_4_3 -> RATIO_16_9
        RATIO_16_9 -> RATIO_4_3
    }
}

enum class VideoQualityOption(val label: String, val cameraQuality: Quality) {
    HD("720P", Quality.HD),
    FHD("1080P", Quality.FHD),
    UHD("4K", Quality.UHD);

    fun next(): VideoQualityOption = when (this) {
        HD -> FHD
        FHD -> UHD
        UHD -> HD
    }
}

enum class CapturePriority {
    SPEED,
    QUALITY;

    fun toImageCaptureMode(): Int = when (this) {
        SPEED -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        QUALITY -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
    }
}

enum class RecordingState {
    IDLE,
    RECORDING,
    PAUSED,
}

enum class LaunchPurpose {
    STANDARD,
    IMAGE_CAPTURE_INTENT,
    VIDEO_CAPTURE_INTENT,
    QR_ONLY,
}

enum class QrContentType {
    URL,
    APP_URI,
    WIFI,
    EMAIL,
    PHONE,
    SMS,
    CONTACT,
    GEO,
    TEXT,
}

data class QrScanResult(
    val rawValue: String,
    val formatName: String,
    val type: QrContentType,
    val wifiSsid: String? = null,
    val wifiPassword: String? = null,
    val wifiSecurity: String? = null,
    val smsNumber: String? = null,
    val smsBody: String? = null,
    val contactName: String? = null,
    val contactPhone: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class MediaThumbnail(
    val uri: Uri,
    val bitmap: Bitmap,
    val isVideo: Boolean,
)

data class PendingIntentCapture(
    val file: File,
    val isVideo: Boolean,
    val previewBitmap: Bitmap?,
    val durationMs: Long = 0L,
)

data class ZoomPreset(
    val ratio: Float,
    val label: String,
)

data class LensTransitionSnapshot(
    val bitmap: Bitmap,
    val isZoomingOut: Boolean,
    val token: Long,
)

data class CameraUiState(
    val mode: CameraMode = CameraMode.PHOTO,
    val isFrontCamera: Boolean = false,
    val hasFrontCamera: Boolean = false,
    val hasBackCamera: Boolean = true,
    val hasFlashUnit: Boolean = false,
    val flashOption: FlashOption = FlashOption.AUTO,
    val timerOption: TimerOption = TimerOption.OFF,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val videoQuality: VideoQualityOption = VideoQualityOption.FHD,
    val supportedVideoQualities: List<VideoQualityOption> = VideoQualityOption.entries,
    val videoFps: Int = 30,
    val is60FpsSupported: Boolean = false,
    val capturePriority: CapturePriority = CapturePriority.SPEED,
    val showGrid: Boolean = false,
    val shutterSound: Boolean = true,
    val mirrorSelfie: Boolean = true,
    val saveLocation: Boolean = false,
    val hdrEnabled: Boolean = false,
    val autoQrInPhotoMode: Boolean = true,
    val isScreenFlashActive: Boolean = false,
    val isNightSupported: Boolean = false,
    val isPortraitSupported: Boolean = false,
    val isHdrSupported: Boolean = false,
    val activeExtensionLabel: String? = null,
    val zoomRatio: Float = 1f,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 1f,
    val zoomPresets: List<ZoomPreset> = listOf(ZoomPreset(1f, "1x")),
    val isExposureSupported: Boolean = false,
    val exposureIndex: Int = 0,
    val exposureMin: Int = 0,
    val exposureMax: Int = 0,
    val exposureStep: Float = 0.25f,
    val isAeAfLocked: Boolean = false,
    val deviceRotation: Int = 0,
    val recordingState: RecordingState = RecordingState.IDLE,
    val recordingDurationMs: Long = 0L,
    val canTakeVideoSnapshot: Boolean = false,
    val countdownSeconds: Int = 0,
    val isCapturing: Boolean = false,
    val isCameraReady: Boolean = false,
    val isSwitchingLens: Boolean = false,
    val isCompanionPreviewActive: Boolean = false,
    val lensTransitionSnapshot: LensTransitionSnapshot? = null,
    val lastQrResult: QrScanResult? = null,
    val photoQrHint: QrScanResult? = null,
    val latestMedia: MediaThumbnail? = null,
    val pendingIntentCapture: PendingIntentCapture? = null,
    val isSecureMode: Boolean = false,
    val launchPurpose: LaunchPurpose = LaunchPurpose.STANDARD,
) {
    val canUseScreenFlash: Boolean
        get() = isFrontCamera && !hasFlashUnit &&
            mode != CameraMode.VIDEO && mode != CameraMode.QR

    val isFlashAvailable: Boolean
        get() = hasFlashUnit || canUseScreenFlash
}
