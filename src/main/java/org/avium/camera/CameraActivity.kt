/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.avium.camera.engine.CameraEngine
import org.avium.camera.engine.CameraMode
import org.avium.camera.engine.LaunchPurpose
import org.avium.camera.engine.MediaThumbnail
import org.avium.camera.engine.VideoQualityOption
import org.avium.camera.ui.CameraScreen
import org.avium.camera.ui.PermissionScreen
import org.avium.camera.ui.theme.AviumCameraTheme

open class CameraActivity : ComponentActivity() {

    private lateinit var engine: CameraEngine
    private var hasCameraPermission by mutableStateOf(false)
    private var deniedOnce by mutableStateOf(false)
    private var orientationListener: OrientationEventListener? = null
    private var isDeliveringResult = false
    private var deliveredVideoFileUri = false
    private var savedScreenBrightness: Float? = null

    protected open fun isQrOnlyLaunch(): Boolean = false

    protected open fun isSecureLaunch(): Boolean = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasCameraPermission = granted
        if (!granted) {
            deniedOnce = true
            if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                Toast.makeText(
                    this,
                    getString(R.string.toast_permission_camera_settings),
                    Toast.LENGTH_LONG,
                ).show()
                openAppSettings()
            }
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            hasLocationPermission()
        engine.setSaveLocation(granted)
        if (!granted) {
            val permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) &&
                !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (permanentlyDenied) {
                Toast.makeText(
                    this,
                    getString(R.string.toast_permission_location_settings),
                    Toast.LENGTH_LONG,
                ).show()
                openAppSettings()
            }
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            val permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            if (permanentlyDenied) {
                Toast.makeText(
                    this,
                    getString(R.string.toast_permission_mic_settings),
                    Toast.LENGTH_LONG,
                ).show()
                openAppSettings()
            } else {
                Toast.makeText(this, getString(R.string.toast_video_muted_no_mic), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val qrGalleryPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            engine.scanQrFromUri(uri)
        }
    }

    private data class ParsedLaunchIntent(
        val isSecure: Boolean,
        val launchPurpose: LaunchPurpose,
        val initialMode: CameraMode,
        val preferFrontCamera: Boolean?,
        val durationLimitSec: Int,
        val sizeLimitBytes: Long,
        val overrideVideoQuality: VideoQualityOption?,
    )

    @Suppress("DEPRECATION")
    private fun parseLaunchIntent(targetIntent: Intent?): ParsedLaunchIntent {
        val action = targetIntent?.action
        val isSecure = isSecureLaunch() ||
            action == MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE ||
            action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE

        val launchPurpose = when {
            isQrOnlyLaunch() && !isSecure -> LaunchPurpose.QR_ONLY
            action == MediaStore.ACTION_IMAGE_CAPTURE || action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE ->
                LaunchPurpose.IMAGE_CAPTURE_INTENT
            action == MediaStore.ACTION_VIDEO_CAPTURE ->
                LaunchPurpose.VIDEO_CAPTURE_INTENT
            else -> LaunchPurpose.STANDARD
        }

        val initialMode = when {
            isQrOnlyLaunch() && !isSecure -> CameraMode.QR
            action == MediaStore.ACTION_VIDEO_CAPTURE || action == MediaStore.INTENT_ACTION_VIDEO_CAMERA ->
                CameraMode.VIDEO
            else -> CameraMode.PHOTO
        }

        val preferFrontCamera: Boolean? = targetIntent?.let { i ->
            when {
                i.hasExtra("android.intent.extra.USE_FRONT_CAMERA") ->
                    i.getBooleanExtra("android.intent.extra.USE_FRONT_CAMERA", false)
                i.hasExtra("android.intent.extras.CAMERA_FACING") -> {
                    val raw = i.extras?.get("android.intent.extras.CAMERA_FACING")
                    when (raw) {
                        is Boolean -> raw
                        is Number -> raw.toInt() == 1
                        else -> false
                    }
                }
                i.hasExtra("android.intent.extras.LENS_FACING_FRONT") -> {
                    val raw = i.extras?.get("android.intent.extras.LENS_FACING_FRONT")
                    when (raw) {
                        is Boolean -> raw
                        is Number -> raw.toInt() == 1
                        else -> false
                    }
                }
                else -> null
            }
        }

        val durationLimitSec = targetIntent?.getIntExtra(MediaStore.EXTRA_DURATION_LIMIT, 0)
            ?.coerceAtLeast(0) ?: 0
        val sizeLimitBytes = targetIntent?.getLongExtra(MediaStore.EXTRA_SIZE_LIMIT, 0L)
            ?.coerceAtLeast(0L) ?: 0L
        val overrideVideoQuality = if (targetIntent?.hasExtra(MediaStore.EXTRA_VIDEO_QUALITY) == true) {
            if (targetIntent.getIntExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1) == 0) {
                VideoQualityOption.HD
            } else {
                null
            }
        } else {
            null
        }

        return ParsedLaunchIntent(
            isSecure = isSecure,
            launchPurpose = launchPurpose,
            initialMode = initialMode,
            preferFrontCamera = preferFrontCamera,
            durationLimitSec = durationLimitSec,
            sizeLimitBytes = sizeLimitBytes,
            overrideVideoQuality = overrideVideoQuality,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        val parsed = parseLaunchIntent(intent)
        if (parsed.isSecure) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        engine = CameraEngine(
            context = applicationContext,
            initialMode = parsed.initialMode,
            launchPurpose = parsed.launchPurpose,
            isSecureMode = parsed.isSecure,
            initialFrontCamera = parsed.preferFrontCamera == true,
            videoDurationLimitSec = parsed.durationLimitSec,
            videoSizeLimitBytes = parsed.sizeLimitBytes,
            overrideVideoQuality = parsed.overrideVideoQuality,
        )
        engine.syncLocationPermission(hasLocationPermission())

        pruneOldTempCaptures()

        hasCameraPermission = checkCameraPermission()
        if (!hasCameraPermission) {
            requestRequiredPermissions()
        } else if (parsed.initialMode == CameraMode.VIDEO && !parsed.isSecure) {
            requestMicPermissionIfNeeded()
        }

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val rotation = when (orientation) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                engine.updateDeviceRotation(rotation)
            }
        }

        setContent {
            AviumCameraTheme {
                if (hasCameraPermission) {
                    CameraScreen(
                        engine = engine,
                        onOpenGallery = ::openMediaInGallery,
                        onCancelIntent = {
                            engine.discardPendingCapture()
                            setResult(RESULT_CANCELED)
                            finish()
                        },
                        onConfirmPendingCapture = ::deliverIntentCaptureResult,
                        onSaveLocationToggle = ::onSaveLocationToggle,
                        onRequestMicPermission = ::requestMicPermissionIfNeeded,
                        onPickQrFromGallery = ::pickQrImageFromGallery,
                        onScreenFlashActiveChanged = ::setScreenFlashBrightness,
                    )
                } else {
                    PermissionScreen(
                        showSettingsFallback = deniedOnce,
                        onRequestPermission = ::requestRequiredPermissions,
                        onOpenSettings = ::openAppSettings,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        isDeliveringResult = false
        deliveredVideoFileUri = false

        val parsed = parseLaunchIntent(intent)
        setShowWhenLocked(parsed.isSecure)
        setTurnScreenOn(parsed.isSecure)
        engine.reconfigureForNewIntent(
            newMode = parsed.initialMode,
            newLaunchPurpose = parsed.launchPurpose,
            newSecureMode = parsed.isSecure,
            preferFrontCamera = parsed.preferFrontCamera,
            durationLimitSec = parsed.durationLimitSec,
            sizeLimitBytes = parsed.sizeLimitBytes,
            overrideVideoQuality = parsed.overrideVideoQuality,
        )
    }

    override fun onStart() {
        super.onStart()
        orientationListener?.enable()
    }

    override fun onResume() {
        super.onResume()
        val granted = checkCameraPermission()
        if (granted != hasCameraPermission) {
            hasCameraPermission = granted
        }
        engine.syncLocationPermission(hasLocationPermission())
        engine.onActivityResume()
        if (granted) {
            engine.refreshGalleryThumbnail()
        }
    }

    override fun onPause() {
        engine.cancelCountdown()
        setScreenFlashBrightness(false)
        super.onPause()
    }

    override fun onStop() {
        val isSecure = engine.uiState.value.isSecureMode
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val screenOff = pm != null && !pm.isInteractive
        engine.onActivityStop()
        orientationListener?.disable()
        if (isSecure && screenOff) {
            engine.clearSecureSession()
            finish()
        }
        super.onStop()
    }

    override fun onDestroy() {
        setScreenFlashBrightness(false)
        engine.release(deletePendingCapture = !deliveredVideoFileUri)
        super.onDestroy()
    }

    private fun setScreenFlashBrightness(active: Boolean) {
        val attrs = window.attributes
        if (active) {
            if (savedScreenBrightness == null) {
                savedScreenBrightness = attrs.screenBrightness
            }
            if (attrs.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL) {
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                window.attributes = attrs
            }
        } else {
            val prev = savedScreenBrightness ?: return
            savedScreenBrightness = null
            attrs.screenBrightness = prev
            window.attributes = attrs
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (hasCameraPermission && engine.uiState.value.pendingIntentCapture == null) {
            val mode = engine.uiState.value.mode
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (mode != CameraMode.QR) {
                        if (event?.repeatCount == 0) {
                            engine.onShutterPressed()
                        }
                        return true
                    }
                }
                KeyEvent.KEYCODE_CAMERA -> {
                    if (mode != CameraMode.QR) {
                        if (event?.repeatCount == 0) {
                            engine.onShutterPressed()
                        }
                        return true
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun onSaveLocationToggle(enabled: Boolean) {
        if (!enabled) {
            engine.setSaveLocation(false)
            return
        }
        if (hasLocationPermission()) {
            engine.setSaveLocation(true)
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
    }

    private fun requestRequiredPermissions() {
        if (deniedOnce && !checkCameraPermission() &&
            !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        ) {
            Toast.makeText(
                this,
                getString(R.string.toast_permission_camera_settings),
                Toast.LENGTH_LONG,
            ).show()
            openAppSettings()
            return
        }
        val toRequest = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            toRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
            toRequest.add(Manifest.permission.READ_MEDIA_VIDEO)
        }
        if (engine.preferences.saveLocation) {
            toRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
            toRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        permissionLauncher.launch(toRequest.toTypedArray())
    }

    private fun openAppSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        }
    }

    private fun requestMicPermissionIfNeeded() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun pickQrImageFromGallery() {
        if (engine.uiState.value.isSecureMode) return
        runCatching {
            qrGalleryPickerLauncher.launch("image/*")
        }.onFailure {
            Toast.makeText(this, getString(R.string.error_no_gallery), Toast.LENGTH_SHORT).show()
        }
    }

    private fun openMediaInGallery(media: MediaThumbnail) {
        val isSecure = engine.uiState.value.isSecureMode
        val intent = engine.galleryRepository.buildGalleryIntent(
            media = media,
            isSecureMode = isSecure,
        )
        if (intent == null) {
            Toast.makeText(this, getString(R.string.error_unlock_to_view), Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            startActivity(intent)
        }.onFailure {
            val errRes = if (isSecure) R.string.error_unlock_to_view else R.string.error_no_gallery
            Toast.makeText(this, getString(errRes), Toast.LENGTH_SHORT).show()
        }
    }

    private fun pruneOldTempCaptures() {
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
                cacheDir.listFiles()?.forEach { file ->
                    val name = file.name
                    if ((name.startsWith("avium_capture_") || name.startsWith("avium_video_")) &&
                        file.lastModified() < cutoff
                    ) {
                        file.delete()
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun deliverIntentCaptureResult() {
        if (isDeliveringResult) return
        val pending = engine.uiState.value.pendingIntentCapture ?: return
        isDeliveringResult = true

        val extraOutput: Uri? = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)
        } else {
            intent?.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)
        }) ?: intent?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        lifecycleScope.launch {
            if (extraOutput != null) {
                val copied = withContext(Dispatchers.IO) {
                    runCatching {
                        val stream = runCatching { contentResolver.openOutputStream(extraOutput, "wt") }.getOrNull()
                            ?: contentResolver.openOutputStream(extraOutput)
                        stream?.use { out ->
                            pending.file.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: return@runCatching false
                        true
                    }.getOrDefault(false)
                }
                pending.file.delete()
                if (copied) {
                    setResult(RESULT_OK, Intent().setData(extraOutput))
                } else {
                    Toast.makeText(
                        this@CameraActivity,
                        getString(R.string.error_save_output_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                    setResult(RESULT_CANCELED)
                }
                finish()
            } else if (!pending.isVideo) {
                val thumb = engine.galleryRepository.decodeOrientedBitmap(pending.file, maxDimension = 256)
                pending.file.delete()
                val resultIntent = Intent().apply {
                    if (thumb != null) putExtra("data", thumb)
                }
                setResult(RESULT_OK, resultIntent)
                finish()
            } else {
                val contentUri = runCatching {
                    FileProvider.getUriForFile(
                        this@CameraActivity,
                        "org.avium.camera.fileprovider",
                        pending.file,
                    )
                }.getOrNull()
                if (contentUri != null) {
                    deliveredVideoFileUri = true
                    val resultIntent = Intent().apply {
                        data = contentUri
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    setResult(RESULT_OK, resultIntent)
                } else {
                    pending.file.delete()
                    setResult(RESULT_CANCELED)
                }
                finish()
            }
        }
    }
}
