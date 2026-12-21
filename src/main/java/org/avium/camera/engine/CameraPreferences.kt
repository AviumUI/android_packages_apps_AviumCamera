/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import android.content.Context

class CameraPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var aspectRatio: AspectRatioOption
        get() = runCatching {
            AspectRatioOption.valueOf(prefs.getString(KEY_ASPECT_RATIO, AspectRatioOption.RATIO_4_3.name)!!)
        }.getOrDefault(AspectRatioOption.RATIO_4_3)
        set(value) = prefs.edit().putString(KEY_ASPECT_RATIO, value.name).apply()

    var flashOption: FlashOption
        get() {
            val saved = runCatching {
                FlashOption.valueOf(prefs.getString(KEY_FLASH, FlashOption.AUTO.name)!!)
            }.getOrDefault(FlashOption.AUTO)
            // Never restore TORCH across app launches so the flashlight does not turn on unexpectedly.
            return if (saved == FlashOption.TORCH) FlashOption.OFF else saved
        }
        set(value) {
            val toPersist = if (value == FlashOption.TORCH) FlashOption.OFF else value
            prefs.edit().putString(KEY_FLASH, toPersist.name).apply()
        }

    var timerOption: TimerOption
        get() = runCatching {
            TimerOption.valueOf(prefs.getString(KEY_TIMER, TimerOption.OFF.name)!!)
        }.getOrDefault(TimerOption.OFF)
        set(value) = prefs.edit().putString(KEY_TIMER, value.name).apply()

    var videoQuality: VideoQualityOption
        get() = runCatching {
            VideoQualityOption.valueOf(prefs.getString(KEY_VIDEO_QUALITY, VideoQualityOption.FHD.name)!!)
        }.getOrDefault(VideoQualityOption.FHD)
        set(value) = prefs.edit().putString(KEY_VIDEO_QUALITY, value.name).apply()

    var capturePriority: CapturePriority
        get() = runCatching {
            CapturePriority.valueOf(prefs.getString(KEY_CAPTURE_PRIORITY, CapturePriority.SPEED.name)!!)
        }.getOrDefault(CapturePriority.SPEED)
        set(value) = prefs.edit().putString(KEY_CAPTURE_PRIORITY, value.name).apply()

    var showGrid: Boolean
        get() = prefs.getBoolean(KEY_GRID, false)
        set(value) = prefs.edit().putBoolean(KEY_GRID, value).apply()

    var shutterSound: Boolean
        get() = prefs.getBoolean(KEY_SHUTTER_SOUND, true)
        set(value) = prefs.edit().putBoolean(KEY_SHUTTER_SOUND, value).apply()

    var mirrorSelfie: Boolean
        get() = prefs.getBoolean(KEY_MIRROR_SELFIE, true)
        set(value) = prefs.edit().putBoolean(KEY_MIRROR_SELFIE, value).apply()

    var saveLocation: Boolean
        get() = prefs.getBoolean(KEY_SAVE_LOCATION, false)
        set(value) = prefs.edit().putBoolean(KEY_SAVE_LOCATION, value).apply()

    var hdrEnabled: Boolean
        get() = prefs.getBoolean(KEY_HDR, false)
        set(value) = prefs.edit().putBoolean(KEY_HDR, value).apply()

    var autoQrInPhotoMode: Boolean
        get() = prefs.getBoolean(KEY_AUTO_QR_IN_PHOTO, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_QR_IN_PHOTO, value).apply()

    var videoFps: Int
        get() = if (prefs.getInt(KEY_VIDEO_FPS, 30) >= 60) 60 else 30
        set(value) = prefs.edit().putInt(KEY_VIDEO_FPS, if (value >= 60) 60 else 30).apply()

    companion object {
        private const val PREFS_NAME = "avium_camera_prefs"
        private const val KEY_ASPECT_RATIO = "aspect_ratio"
        private const val KEY_FLASH = "flash_option"
        private const val KEY_TIMER = "timer_option"
        private const val KEY_VIDEO_QUALITY = "video_quality"
        private const val KEY_VIDEO_FPS = "video_fps"
        private const val KEY_CAPTURE_PRIORITY = "capture_priority"
        private const val KEY_GRID = "show_grid"
        private const val KEY_SHUTTER_SOUND = "shutter_sound"
        private const val KEY_MIRROR_SELFIE = "mirror_selfie"
        private const val KEY_SAVE_LOCATION = "save_location"
        private const val KEY_HDR = "hdr_enabled"
        private const val KEY_AUTO_QR_IN_PHOTO = "auto_qr_in_photo"
    }
}
