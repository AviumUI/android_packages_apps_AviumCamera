/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.camera.core.ZoomState
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import kotlinx.coroutines.guava.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.avium.camera.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

sealed interface CameraEvent {
    data object ShutterFlash : CameraEvent
    data class ToastMessage(val resId: Int) : CameraEvent
}

class CameraEngine(
    private val context: Context,
    initialMode: CameraMode,
    launchPurpose: LaunchPurpose,
    isSecureMode: Boolean,
) {
    val preferences = CameraPreferences(context)
    val galleryRepository = GalleryRepository(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mediaActionSound = MediaActionSound().apply {
        load(MediaActionSound.SHUTTER_CLICK)
        load(MediaActionSound.START_VIDEO_RECORDING)
        load(MediaActionSound.STOP_VIDEO_RECORDING)
    }

    private val _uiState = MutableStateFlow(
        CameraUiState(
            mode = initialMode,
            flashOption = preferences.flashOption,
            timerOption = preferences.timerOption,
            aspectRatio = preferences.aspectRatio,
            videoQuality = preferences.videoQuality,
            capturePriority = preferences.capturePriority,
            showGrid = preferences.showGrid,
            shutterSound = preferences.shutterSound,
            mirrorSelfie = preferences.mirrorSelfie,
            saveLocation = preferences.saveLocation,
            hdrEnabled = preferences.hdrEnabled,
            isSecureMode = isSecureMode,
            launchPurpose = launchPurpose,
        )
    )
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<CameraEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<CameraEvent> = _events.asSharedFlow()

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private var videoCaptureUseCase: VideoCapture<Recorder>? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null
    private var activeRecording: Recording? = null
    private var pendingVideoTempFile: File? = null

    private var currentLifecycleOwner: LifecycleOwner? = null
    private var observedZoomLiveData: LiveData<ZoomState>? = null
    private val zoomObserver = Observer<ZoomState> { zs ->
        _uiState.update {
            it.copy(
                zoomRatio = zs.zoomRatio,
                minZoomRatio = zs.minZoomRatio,
                maxZoomRatio = zs.maxZoomRatio,
                zoomPresets = buildZoomPresets(zs.minZoomRatio, zs.maxZoomRatio),
            )
        }
    }
    private var currentPreviewView: PreviewView? = null
    private var countdownJob: Job? = null
    private var currentRotation: Int = Surface.ROTATION_0

    private val secureSessionUris = mutableListOf<Uri>()

    fun attachAndBind(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        currentLifecycleOwner = lifecycleOwner
        currentPreviewView = previewView
        scope.launch {
            ensureInitialized()
            rebindCamera()
            refreshGalleryThumbnail()
        }
    }

    fun updateDeviceRotation(surfaceRotation: Int) {
        currentRotation = surfaceRotation
        imageCaptureUseCase?.targetRotation = surfaceRotation
        videoCaptureUseCase?.targetRotation = surfaceRotation
        imageAnalysisUseCase?.targetRotation = surfaceRotation
    }

    private suspend fun ensureInitialized() {
        if (cameraProvider == null) {
            cameraProvider = runCatching {
                ProcessCameraProvider.getInstance(context).await()
            }.onFailure {
                Log.e(TAG, "Failed to obtain ProcessCameraProvider", it)
                _events.tryEmit(CameraEvent.ToastMessage(R.string.error_camera_unavailable))
            }.getOrNull()
        }
        val provider = cameraProvider ?: return
        if (extensionsManager == null) {
            extensionsManager = runCatching {
                ExtensionsManager.getInstanceAsync(context, provider).await()
            }.getOrNull()
        }
        updateAvailableCameras(provider)
    }

    private fun updateAvailableCameras(provider: ProcessCameraProvider) {
        val hasBack = runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
        val hasFront = runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
        _uiState.update { state ->
            val useFront = when {
                state.isFrontCamera && hasFront -> true
                !state.isFrontCamera && hasBack -> false
                hasBack -> false
                else -> hasFront
            }
            state.copy(
                hasBackCamera = hasBack,
                hasFrontCamera = hasFront,
                isFrontCamera = useFront,
            )
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun rebindCamera() {
        val provider = cameraProvider ?: return
        val lifecycleOwner = currentLifecycleOwner ?: return
        val previewView = currentPreviewView ?: return

        val state = _uiState.value
        val baseSelector = if (state.isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val extMgr = extensionsManager
        val nightSupported = extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) == true
        val portraitSupported = extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH) == true
        val hdrSupported = extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.HDR) == true

        val effectiveMode = when {
            state.mode == CameraMode.NIGHT && !nightSupported -> CameraMode.PHOTO
            state.mode == CameraMode.PORTRAIT && !portraitSupported -> CameraMode.PHOTO
            else -> state.mode
        }

        var activeExtLabel: String? = null
        val finalSelector = when {
            effectiveMode == CameraMode.NIGHT && nightSupported && extMgr != null -> {
                activeExtLabel = "NIGHT"
                extMgr.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.NIGHT)
            }
            effectiveMode == CameraMode.PORTRAIT && portraitSupported && extMgr != null -> {
                activeExtLabel = "PORTRAIT"
                extMgr.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.BOKEH)
            }
            effectiveMode == CameraMode.PHOTO && state.hdrEnabled && hdrSupported && extMgr != null -> {
                activeExtLabel = "HDR"
                extMgr.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.HDR)
            }
            else -> baseSelector
        }

        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                if (effectiveMode == CameraMode.VIDEO) {
                    AspectRatioOption.RATIO_16_9.toStrategy()
                } else {
                    state.aspectRatio.toStrategy()
                }
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build().apply {
                surfaceProvider = previewView.surfaceProvider
            }

        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(state.capturePriority.toImageCaptureMode())
            .setFlashMode(state.flashOption.toImageCaptureFlashMode())
            .setResolutionSelector(resolutionSelector)
            .setTargetRotation(currentRotation)
            .build()

        val qualitySelector = QualitySelector.fromOrderedList(
            listOf(state.videoQuality.cameraQuality, Quality.FHD, Quality.HD, Quality.SD),
            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
        )
        val recorder = Recorder.Builder()
            .setQualitySelector(qualitySelector)
            .build()
        val videoCapture = VideoCapture.withOutput(recorder).apply {
            targetRotation = currentRotation
        }

        val imageAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setTargetRotation(currentRotation)
            .build().apply {
                setAnalyzer(
                    analysisExecutor,
                    QrCodeAnalyzer { qr ->
                        _uiState.update { it.copy(lastQrResult = qr) }
                    }
                )
            }

        provider.unbindAll()

        var canVideoSnapshot = false
        val camera = try {
            when (effectiveMode) {
                CameraMode.VIDEO -> {
                    try {
                        val c = provider.bindToLifecycle(lifecycleOwner, finalSelector, preview, videoCapture, imageCapture)
                        canVideoSnapshot = true
                        c
                    } catch (_: Throwable) {
                        provider.unbindAll()
                        canVideoSnapshot = false
                        provider.bindToLifecycle(lifecycleOwner, finalSelector, preview, videoCapture)
                    }
                }
                CameraMode.QR -> {
                    provider.bindToLifecycle(lifecycleOwner, finalSelector, preview, imageAnalysis)
                }
                CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.PORTRAIT -> {
                    provider.bindToLifecycle(lifecycleOwner, finalSelector, preview, imageCapture)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to bind camera use cases for mode=$effectiveMode", t)
            _events.tryEmit(CameraEvent.ToastMessage(R.string.error_camera_unavailable))
            return
        }

        boundCamera = camera
        previewUseCase = preview
        imageCaptureUseCase = if (effectiveMode != CameraMode.QR && (effectiveMode != CameraMode.VIDEO || canVideoSnapshot)) {
            imageCapture
        } else {
            null
        }
        videoCaptureUseCase = if (effectiveMode == CameraMode.VIDEO) videoCapture else null
        imageAnalysisUseCase = if (effectiveMode == CameraMode.QR) imageAnalysis else null

        val info = camera.cameraInfo
        runCatching {
            val camId = Camera2CameraInfo.from(info).cameraId
            Log.d(TAG, "Bound camera id=$camId mode=$effectiveMode ext=$activeExtLabel")
        }

        val zoomState = info.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1f
        val maxZoom = zoomState?.maxZoomRatio ?: 1f
        val presets = buildZoomPresets(minZoom, maxZoom)

        val expState = info.exposureState
        val expRange = expState.exposureCompensationRange
        val expStep = expState.exposureCompensationStep.toFloat().takeIf { it > 0f } ?: 0.25f

        val shouldTorch = state.flashOption == FlashOption.TORCH && info.hasFlashUnit()
        camera.cameraControl.enableTorch(shouldTorch)

        _uiState.update {
            it.copy(
                mode = effectiveMode,
                hasFlashUnit = info.hasFlashUnit(),
                isNightSupported = nightSupported,
                isPortraitSupported = portraitSupported,
                isHdrSupported = hdrSupported,
                activeExtensionLabel = activeExtLabel,
                zoomRatio = zoomState?.zoomRatio ?: 1f,
                minZoomRatio = minZoom,
                maxZoomRatio = maxZoom,
                zoomPresets = presets,
                isExposureSupported = expState.isExposureCompensationSupported,
                exposureIndex = expState.exposureCompensationIndex,
                exposureMin = expRange.lower,
                exposureMax = expRange.upper,
                exposureStep = expStep,
                canTakeVideoSnapshot = canVideoSnapshot,
                isCameraReady = true,
                lastQrResult = if (effectiveMode == CameraMode.QR) it.lastQrResult else null,
            )
        }

        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = info.zoomState
        info.zoomState.observe(lifecycleOwner, zoomObserver)
    }

    private fun buildZoomPresets(minZoom: Float, maxZoom: Float): List<ZoomPreset> {
        val list = mutableListOf<ZoomPreset>()
        if (minZoom < 0.85f) {
            val uw = (minZoom * 10f).roundToInt() / 10f
            list.add(ZoomPreset(minZoom, "${uw}x"))
        }
        list.add(ZoomPreset(1.0f.coerceIn(minZoom, maxZoom), "1x"))
        if (maxZoom >= 2.0f) {
            list.add(ZoomPreset(2.0f, "2x"))
        }
        if (maxZoom >= 5.0f) {
            list.add(ZoomPreset(5.0f, "5x"))
        } else if (maxZoom >= 3.0f) {
            list.add(ZoomPreset(3.0f, "3x"))
        }
        return list
    }

    fun selectMode(mode: CameraMode) {
        if (_uiState.value.recordingState != RecordingState.IDLE) return
        if (_uiState.value.mode == mode) return
        cancelCountdown()
        _uiState.update { it.copy(mode = mode, lastQrResult = null) }
        rebindCamera()
    }

    fun flipCamera() {
        if (_uiState.value.recordingState != RecordingState.IDLE) return
        val state = _uiState.value
        if (!state.hasFrontCamera || !state.hasBackCamera) return
        cancelCountdown()
        _uiState.update { it.copy(isFrontCamera = !it.isFrontCamera) }
        rebindCamera()
    }

    fun cycleFlash() {
        val state = _uiState.value
        if (!state.hasFlashUnit) return
        val next = when (state.mode) {
            CameraMode.VIDEO, CameraMode.QR -> {
                if (state.flashOption == FlashOption.TORCH) FlashOption.OFF else FlashOption.TORCH
            }
            else -> {
                when (state.flashOption) {
                    FlashOption.OFF -> FlashOption.AUTO
                    FlashOption.AUTO -> FlashOption.ON
                    FlashOption.ON -> FlashOption.TORCH
                    FlashOption.TORCH -> FlashOption.OFF
                }
            }
        }
        preferences.flashOption = next
        _uiState.update { it.copy(flashOption = next) }
        imageCaptureUseCase?.flashMode = next.toImageCaptureFlashMode()
        boundCamera?.cameraControl?.enableTorch(next == FlashOption.TORCH)
    }

    fun cycleTimer() {
        val next = _uiState.value.timerOption.next()
        preferences.timerOption = next
        _uiState.update { it.copy(timerOption = next) }
    }

    fun setAspectRatio(ratio: AspectRatioOption) {
        if (_uiState.value.aspectRatio == ratio) return
        preferences.aspectRatio = ratio
        _uiState.update { it.copy(aspectRatio = ratio) }
        if (_uiState.value.mode != CameraMode.VIDEO && _uiState.value.recordingState == RecordingState.IDLE) {
            rebindCamera()
        }
    }

    fun cycleAspectRatio() {
        setAspectRatio(_uiState.value.aspectRatio.next())
    }

    fun setVideoQuality(quality: VideoQualityOption) {
        if (_uiState.value.videoQuality == quality) return
        preferences.videoQuality = quality
        _uiState.update { it.copy(videoQuality = quality) }
        if (_uiState.value.mode == CameraMode.VIDEO && _uiState.value.recordingState == RecordingState.IDLE) {
            rebindCamera()
        }
    }

    fun cycleVideoQuality() {
        setVideoQuality(_uiState.value.videoQuality.next())
    }

    fun setCapturePriority(priority: CapturePriority) {
        if (_uiState.value.capturePriority == priority) return
        preferences.capturePriority = priority
        _uiState.update { it.copy(capturePriority = priority) }
        if (_uiState.value.recordingState == RecordingState.IDLE) {
            rebindCamera()
        }
    }

    fun setShowGrid(enabled: Boolean) {
        preferences.showGrid = enabled
        _uiState.update { it.copy(showGrid = enabled) }
    }

    fun setShutterSound(enabled: Boolean) {
        preferences.shutterSound = enabled
        _uiState.update { it.copy(shutterSound = enabled) }
    }

    fun setMirrorSelfie(enabled: Boolean) {
        preferences.mirrorSelfie = enabled
        _uiState.update { it.copy(mirrorSelfie = enabled) }
    }

    fun setSaveLocation(enabled: Boolean) {
        preferences.saveLocation = enabled
        _uiState.update { it.copy(saveLocation = enabled) }
    }

    fun setHdrEnabled(enabled: Boolean) {
        if (_uiState.value.hdrEnabled == enabled) return
        preferences.hdrEnabled = enabled
        _uiState.update { it.copy(hdrEnabled = enabled) }
        if (_uiState.value.mode == CameraMode.PHOTO && _uiState.value.recordingState == RecordingState.IDLE) {
            rebindCamera()
        }
    }

    fun setZoomRatio(ratio: Float) {
        val state = _uiState.value
        val clamped = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        boundCamera?.cameraControl?.setZoomRatio(clamped)
    }

    fun scaleZoomBy(scaleFactor: Float) {
        setZoomRatio(_uiState.value.zoomRatio * scaleFactor)
    }

    fun setExposureIndex(index: Int) {
        val state = _uiState.value
        if (!state.isExposureSupported) return
        val clamped = index.coerceIn(state.exposureMin, state.exposureMax)
        boundCamera?.cameraControl?.setExposureCompensationIndex(clamped)
        _uiState.update { it.copy(exposureIndex = clamped) }
    }

    fun focusAt(x: Float, y: Float) {
        val previewView = currentPreviewView ?: return
        val camera = boundCamera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    fun dismissQrResult() {
        _uiState.update { it.copy(lastQrResult = null) }
    }

    fun onShutterPressed() {
        val state = _uiState.value
        when (state.mode) {
            CameraMode.VIDEO -> {
                if (state.recordingState == RecordingState.IDLE) {
                    startVideoRecording()
                } else {
                    stopVideoRecording()
                }
            }
            CameraMode.QR -> {
                cycleFlash()
            }
            CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.PORTRAIT -> {
                if (state.countdownSeconds > 0) {
                    cancelCountdown()
                    return
                }
                if (state.isCapturing) return
                val timerSec = state.timerOption.seconds
                if (timerSec > 0) {
                    startCountdownAndCapture(timerSec)
                } else {
                    capturePhotoNow()
                }
            }
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        _uiState.update { it.copy(countdownSeconds = 0) }
    }

    private fun startCountdownAndCapture(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = scope.launch {
            for (remaining in seconds downTo 1) {
                _uiState.update { it.copy(countdownSeconds = remaining) }
                delay(1000L)
            }
            _uiState.update { it.copy(countdownSeconds = 0) }
            capturePhotoNow()
        }
    }

    fun captureVideoSnapshot() {
        if (_uiState.value.recordingState == RecordingState.IDLE) return
        capturePhotoNow(isSnapshot = true)
    }

    private fun capturePhotoNow(isSnapshot: Boolean = false) {
        val imageCapture = imageCaptureUseCase ?: return
        val state = _uiState.value
        _uiState.update { it.copy(isCapturing = true) }

        val metadata = ImageCapture.Metadata().apply {
            isReversedHorizontal = state.isFrontCamera && state.mirrorSelfie
            if (state.saveLocation) {
                location = getLastKnownLocation()
            }
        }

        if (!isSnapshot && state.launchPurpose == LaunchPurpose.IMAGE_CAPTURE_INTENT) {
            val tempFile = File(context.cacheDir, "avium_capture_${System.currentTimeMillis()}.jpg")
            val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile)
                .setMetadata(metadata)
                .build()

            if (state.shutterSound) {
                mediaActionSound.play(MediaActionSound.SHUTTER_CLICK)
            }
            _events.tryEmit(CameraEvent.ShutterFlash)

            imageCapture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        scope.launch {
                            val bmp = galleryRepository.decodeOrientedBitmap(tempFile)
                            _uiState.update {
                                it.copy(
                                    isCapturing = false,
                                    pendingIntentCapture = PendingIntentCapture(
                                        file = tempFile,
                                        isVideo = false,
                                        previewBitmap = bmp,
                                    ),
                                )
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.e(TAG, "Intent photo capture failed", exception)
                        tempFile.delete()
                        _uiState.update { it.copy(isCapturing = false) }
                        _events.tryEmit(CameraEvent.ToastMessage(R.string.error_capture_failed))
                    }
                }
            )
            return
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_$timestamp")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Camera")
        }

        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues,
        ).setMetadata(metadata).build()

        if (state.shutterSound) {
            mediaActionSound.play(MediaActionSound.SHUTTER_CLICK)
        }
        _events.tryEmit(CameraEvent.ShutterFlash)

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    _uiState.update { it.copy(isCapturing = false) }
                    val savedUri = outputFileResults.savedUri
                    if (isSnapshot) {
                        _events.tryEmit(CameraEvent.ToastMessage(R.string.toast_snapshot_saved))
                    }
                    if (savedUri != null) {
                        if (_uiState.value.isSecureMode) {
                            secureSessionUris.add(savedUri)
                        }
                        scope.launch {
                            val thumb = galleryRepository.loadThumbnailForUri(savedUri, isVideo = false)
                            if (thumb != null) {
                                _uiState.update { it.copy(latestMedia = thumb) }
                            }
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed", exception)
                    _uiState.update { it.copy(isCapturing = false) }
                    _events.tryEmit(CameraEvent.ToastMessage(R.string.error_capture_failed))
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    private fun startVideoRecording() {
        val videoCapture = videoCaptureUseCase ?: return
        val state = _uiState.value
        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val pending = if (state.launchPurpose == LaunchPurpose.VIDEO_CAPTURE_INTENT) {
            val tempFile = File(context.cacheDir, "avium_video_${System.currentTimeMillis()}.mp4")
            pendingVideoTempFile = tempFile
            videoCapture.output.prepareRecording(context, FileOutputOptions.Builder(tempFile).build())
        } else {
            pendingVideoTempFile = null
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_$timestamp")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Camera")
            }
            val options = MediaStoreOutputOptions.Builder(
                context.contentResolver,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ).setContentValues(contentValues).build()
            videoCapture.output.prepareRecording(context, options)
        }.let { prep ->
            if (hasAudioPermission) prep.withAudioEnabled() else prep
        }

        if (state.shutterSound) {
            mediaActionSound.play(MediaActionSound.START_VIDEO_RECORDING)
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    _uiState.update {
                        it.copy(
                            recordingState = RecordingState.RECORDING,
                            recordingDurationMs = 0L,
                        )
                    }
                }
                is VideoRecordEvent.Pause -> {
                    _uiState.update { it.copy(recordingState = RecordingState.PAUSED) }
                }
                is VideoRecordEvent.Resume -> {
                    _uiState.update { it.copy(recordingState = RecordingState.RECORDING) }
                }
                is VideoRecordEvent.Status -> {
                    val ms = TimeUnit.NANOSECONDS.toMillis(event.recordingStats.recordedDurationNanos)
                    _uiState.update { it.copy(recordingDurationMs = ms) }
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    _uiState.update {
                        it.copy(
                            recordingState = RecordingState.IDLE,
                            recordingDurationMs = 0L,
                        )
                    }
                    if (state.shutterSound) {
                        mediaActionSound.play(MediaActionSound.STOP_VIDEO_RECORDING)
                    }
                    if (event.hasError()) {
                        Log.e(TAG, "Video recording error=${event.error}", event.cause)
                        pendingVideoTempFile?.delete()
                        pendingVideoTempFile = null
                        _events.tryEmit(CameraEvent.ToastMessage(R.string.error_video_failed))
                    } else {
                        val tempFile = pendingVideoTempFile
                        pendingVideoTempFile = null
                        if (tempFile != null && tempFile.exists()) {
                            scope.launch {
                                val (frame, dur) = galleryRepository.extractVideoPreview(tempFile)
                                _uiState.update {
                                    it.copy(
                                        pendingIntentCapture = PendingIntentCapture(
                                            file = tempFile,
                                            isVideo = true,
                                            previewBitmap = frame,
                                            durationMs = dur,
                                        )
                                    )
                                }
                            }
                        } else {
                            val savedUri = event.outputResults.outputUri
                            if (savedUri != Uri.EMPTY) {
                                if (_uiState.value.isSecureMode) {
                                    secureSessionUris.add(savedUri)
                                }
                                scope.launch {
                                    val thumb = galleryRepository.loadThumbnailForUri(savedUri, isVideo = true)
                                    if (thumb != null) {
                                        _uiState.update { it.copy(latestMedia = thumb) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun togglePauseResumeRecording() {
        val rec = activeRecording ?: return
        when (_uiState.value.recordingState) {
            RecordingState.RECORDING -> rec.pause()
            RecordingState.PAUSED -> rec.resume()
            RecordingState.IDLE -> Unit
        }
    }

    fun stopVideoRecording() {
        activeRecording?.stop()
    }

    fun discardPendingCapture() {
        _uiState.value.pendingIntentCapture?.file?.delete()
        _uiState.update { it.copy(pendingIntentCapture = null) }
    }

    fun refreshGalleryThumbnail() {
        val state = _uiState.value
        if (state.launchPurpose != LaunchPurpose.STANDARD) return
        if (state.isSecureMode) {
            val latestSecure = secureSessionUris.lastOrNull() ?: run {
                _uiState.update { it.copy(latestMedia = null) }
                return
            }
            scope.launch {
                val thumb = galleryRepository.loadThumbnailForUri(latestSecure, isVideo = false)
                _uiState.update { it.copy(latestMedia = thumb) }
            }
            return
        }
        scope.launch {
            val latest = galleryRepository.loadLatestMedia()
            _uiState.update { it.copy(latestMedia = latest) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getLastKnownLocation(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = lm.getProviders(true)
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.accuracy < best.accuracy) {
                best = loc
            }
        }
        return best
    }

    fun release() {
        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        cancelCountdown()
        activeRecording?.stop()
        activeRecording = null
        cameraProvider?.unbindAll()
        mediaActionSound.release()
        analysisExecutor.shutdown()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AviumCameraEngine"
    }
}
