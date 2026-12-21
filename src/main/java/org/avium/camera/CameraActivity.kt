/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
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
import org.avium.camera.ui.CameraScreen
import org.avium.camera.ui.PermissionScreen
import org.avium.camera.ui.theme.AviumCameraTheme

open class CameraActivity : ComponentActivity() {

    private lateinit var engine: CameraEngine
    private var hasCameraPermission by mutableStateOf(false)
    private var deniedOnce by mutableStateOf(false)
    private var orientationListener: OrientationEventListener? = null

    protected open fun isQrOnlyLaunch(): Boolean = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasCameraPermission = granted
        if (!granted) {
            deniedOnce = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        val action = intent?.action
        val isSecure = action == MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE ||
            action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE

        if (isSecure) {
            setShowWhenLocked(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val launchPurpose = when {
            isQrOnlyLaunch() -> LaunchPurpose.QR_ONLY
            action == MediaStore.ACTION_IMAGE_CAPTURE || action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE ->
                LaunchPurpose.IMAGE_CAPTURE_INTENT
            action == MediaStore.ACTION_VIDEO_CAPTURE ->
                LaunchPurpose.VIDEO_CAPTURE_INTENT
            else -> LaunchPurpose.STANDARD
        }

        val initialMode = when {
            isQrOnlyLaunch() -> CameraMode.QR
            action == MediaStore.ACTION_VIDEO_CAPTURE || action == MediaStore.INTENT_ACTION_VIDEO_CAMERA ->
                CameraMode.VIDEO
            else -> CameraMode.PHOTO
        }

        engine = CameraEngine(
            context = applicationContext,
            initialMode = initialMode,
            launchPurpose = launchPurpose,
            isSecureMode = isSecure,
        )

        hasCameraPermission = checkCameraPermission()
        if (!hasCameraPermission) {
            requestRequiredPermissions()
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
                            setResult(RESULT_CANCELED)
                            finish()
                        },
                        onConfirmPendingCapture = ::deliverIntentCaptureResult,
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
        if (granted) {
            engine.refreshGalleryThumbnail()
        }
    }

    override fun onStop() {
        super.onStop()
        orientationListener?.disable()
    }

    override fun onDestroy() {
        engine.release()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (hasCameraPermission && engine.uiState.value.pendingIntentCapture == null) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_CAMERA -> {
                    if (event?.repeatCount == 0) {
                        engine.onShutterPressed()
                    }
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun requestRequiredPermissions() {
        val toRequest = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
        )
        if (engine.preferences.saveLocation) {
            toRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
            toRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        permissionLauncher.launch(toRequest.toTypedArray())
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startActivity(intent)
    }

    private fun openMediaInGallery(media: MediaThumbnail) {
        val intent = engine.galleryRepository.buildGalleryIntent(media)
        runCatching {
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, getString(R.string.error_no_gallery), Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun deliverIntentCaptureResult() {
        val pending = engine.uiState.value.pendingIntentCapture ?: return
        val extraOutput: Uri? = intent?.getParcelableExtra(MediaStore.EXTRA_OUTPUT)

        lifecycleScope.launch {
            if (extraOutput != null) {
                val copied = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(extraOutput)?.use { out ->
                            pending.file.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: return@runCatching false
                        true
                    }.getOrDefault(false)
                }
                pending.file.delete()
                if (copied) {
                    setResult(RESULT_OK, Intent().setData(extraOutput))
                } else {
                    setResult(RESULT_CANCELED)
                }
                finish()
            } else if (!pending.isVideo) {
                val thumb = engine.galleryRepository.decodeOrientedBitmap(pending.file, maxDimension = 512)
                pending.file.delete()
                val resultIntent = Intent().apply {
                    if (thumb != null) putExtra("data", thumb)
                }
                setResult(RESULT_OK, resultIntent)
                finish()
            } else {
                val contentUri = FileProvider.getUriForFile(
                    this@CameraActivity,
                    "org.avium.camera.fileprovider",
                    pending.file,
                )
                val resultIntent = Intent().apply {
                    data = contentUri
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                setResult(RESULT_OK, resultIntent)
                finish()
            }
        }
    }
}
