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
import androidx.camera.core.ZoomState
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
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
import kotlinx.coroutines.guava.await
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
    initialFrontCamera: Boolean = false,
    private var videoDurationLimitSec: Int = 0,
    private var videoSizeLimitBytes: Long = 0L,
) {
    val preferences = CameraPreferences(context)
    val galleryRepository = GalleryRepository(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mediaActionSound = MediaActionSound().apply {
        runCatching {
            load(MediaActionSound.SHUTTER_CLICK)
            load(MediaActionSound.START_VIDEO_RECORDING)
            load(MediaActionSound.STOP_VIDEO_RECORDING)
        }
    }

    private val initialFlash = if (initialMode == CameraMode.VIDEO || initialMode == CameraMode.QR) {
        FlashOption.OFF
    } else {
        preferences.flashOption
    }

    private val _uiState = MutableStateFlow(
        CameraUiState(
            mode = initialMode,
            isFrontCamera = initialFrontCamera && initialMode != CameraMode.QR,
            flashOption = initialFlash,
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

    private data class SecureMediaRef(val uri: Uri, val isVideo: Boolean)
    private val secureSessionMedia = mutableListOf<SecureMediaRef>()

    private data class BindResult(
        val camera: Camera,
        val preview: Preview,
        val imageCapture: ImageCapture?,
        val videoCapture: VideoCapture<Recorder>?,
        val imageAnalysis: ImageAnalysis?,
        val canVideoSnapshot: Boolean,
    )

    fun attachAndBind(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        currentLifecycleOwner = lifecycleOwner
        currentPreviewView = previewView
        scope.launch {
            ensureInitialized()
            rebindCamera()
            refreshGalleryThumbnail()
        }
    }

    fun reconfigureForNewIntent(
        newMode: CameraMode,
        newLaunchPurpose: LaunchPurpose,
        newSecureMode: Boolean,
        preferFrontCamera: Boolean?,
        durationLimitSec: Int = 0,
        sizeLimitBytes: Long = 0L,
    ) {
        cancelCountdown()
        activeRecording?.stop()
        discardPendingCapture()
        videoDurationLimitSec = durationLimitSec
        videoSizeLimitBytes = sizeLimitBytes

        if (newSecureMode) {
            secureSessionMedia.clear()
        }

        val nextFlash = if (newMode == CameraMode.VIDEO || newMode == CameraMode.QR) {
            FlashOption.OFF
        } else {
            preferences.flashOption
        }

        _uiState.update { state ->
            val useFront = when {
                newMode == CameraMode.QR && state.hasBackCamera -> false
                preferFrontCamera == true && state.hasFrontCamera -> true
                preferFrontCamera == false && state.hasBackCamera -> false
                else -> state.isFrontCamera
            }
            state.copy(
                mode = newMode,
                isFrontCamera = useFront,
                flashOption = nextFlash,
                launchPurpose = newLaunchPurpose,
                isSecureMode = newSecureMode,
                lastQrResult = null,
                latestMedia = if (newSecureMode || newLaunchPurpose != LaunchPurpose.STANDARD) null else state.latestMedia,
            )
        }

        if (currentLifecycleOwner != null && currentPreviewView != null && cameraProvider != null) {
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
                state.mode == CameraMode.QR && hasBack -> false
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

    private fun buildResolutionSelector(mode: CameraMode, aspectRatio: AspectRatioOption): ResolutionSelector {
        return ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                if (mode == CameraMode.VIDEO) {
                    AspectRatioOption.RATIO_16_9.toStrategy()
                } else {
                    aspectRatio.toStrategy()
                }
            )
            .build()
    }

    private fun buildUseCasesAndBind(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        selector: CameraSelector,
        mode: CameraMode,
        state: CameraUiState,
        flashMode: Int,
        useCustomResolution: Boolean,
    ): BindResult {
        val resSelector = if (useCustomResolution) {
            buildResolutionSelector(mode, state.aspectRatio)
        } else {
            null
        }

        val previewBuilder = Preview.Builder()
        if (resSelector != null) {
            previewBuilder.setResolutionSelector(resSelector)
        }
        val preview = previewBuilder.build().apply {
            surfaceProvider = previewView.surfaceProvider
        }

        fun createImageCapture(): ImageCapture {
            val builder = ImageCapture.Builder()
                .setCaptureMode(state.capturePriority.toImageCaptureMode())
                .setFlashMode(flashMode)
                .setTargetRotation(currentRotation)
            if (resSelector != null) {
                builder.setResolutionSelector(resSelector)
            }
            return builder.build()
        }

        provider.unbindAll()

        return when (mode) {
            CameraMode.VIDEO -> {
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
                val snapshotCapture = createImageCapture()
                try {
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        videoCapture,
                        snapshotCapture,
                    )
                    BindResult(cam, preview, snapshotCapture, videoCapture, null, canVideoSnapshot = true)
                } catch (_: Throwable) {
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        videoCapture,
                    )
                    BindResult(cam, preview, null, videoCapture, null, canVideoSnapshot = false)
                }
            }
            CameraMode.QR -> {
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(currentRotation)
                    .build().apply {
                        setAnalyzer(
                            analysisExecutor,
                            QrCodeAnalyzer { qr ->
                                _uiState.update { current ->
                                    val prev = current.lastQrResult
                                    if (prev != null && prev.rawValue == qr.rawValue && prev.formatName == qr.formatName) {
                                        current
                                    } else {
                                        current.copy(lastQrResult = qr)
                                    }
                                }
                            }
                        )
                    }
                val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
                BindResult(cam, preview, null, null, imageAnalysis, canVideoSnapshot = false)
            }
            CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.PORTRAIT -> {
                val imageCapture = createImageCapture()
                val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                BindResult(cam, preview, imageCapture, null, null, canVideoSnapshot = false)
            }
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun rebindCamera() {
        val provider = cameraProvider ?: return
        val lifecycleOwner = currentLifecycleOwner ?: return
        val previewView = currentPreviewView ?: return

        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        boundCamera = null
        previewUseCase = null
        imageCaptureUseCase = null
        videoCaptureUseCase = null
        imageAnalysisUseCase = null
        _uiState.update { it.copy(isCameraReady = false) }

        val state = _uiState.value
        val baseSelector: CameraSelector = when {
            state.isFrontCamera && state.hasFrontCamera -> CameraSelector.DEFAULT_FRONT_CAMERA
            !state.isFrontCamera && state.hasBackCamera -> CameraSelector.DEFAULT_BACK_CAMERA
            state.hasBackCamera -> CameraSelector.DEFAULT_BACK_CAMERA
            state.hasFrontCamera -> CameraSelector.DEFAULT_FRONT_CAMERA
            else -> {
                val fallbackInfo = provider.availableCameraInfos.firstOrNull()
                if (fallbackInfo != null) {
                    CameraSelector.Builder()
                        .addCameraFilter { infos -> infos.filter { it == fallbackInfo }.ifEmpty { infos.take(1) } }
                        .build()
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
            }
        }

        val extMgr = extensionsManager
        val nightSupported = runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) == true
        }.getOrDefault(false)
        val portraitSupported = runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH) == true
        }.getOrDefault(false)
        val hdrSupported = runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.HDR) == true
        }.getOrDefault(false)

        var effectiveMode = when {
            state.mode == CameraMode.NIGHT && !nightSupported -> CameraMode.PHOTO
            state.mode == CameraMode.PORTRAIT && !portraitSupported -> CameraMode.PHOTO
            else -> state.mode
        }

        var activeExtLabel: String? = null
        val finalSelector = runCatching {
            when {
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
        }.getOrElse {
            activeExtLabel = null
            if (effectiveMode == CameraMode.NIGHT || effectiveMode == CameraMode.PORTRAIT) {
                effectiveMode = CameraMode.PHOTO
            }
            baseSelector
        }

        val effectiveFlash = if (effectiveMode == CameraMode.VIDEO || effectiveMode == CameraMode.QR) {
            if (state.flashOption == FlashOption.TORCH) FlashOption.TORCH else FlashOption.OFF
        } else {
            state.flashOption
        }

        val initialFlashMode = effectiveFlash.toImageCaptureFlashMode()
        val fallbackMode = if (effectiveMode == CameraMode.NIGHT || effectiveMode == CameraMode.PORTRAIT) {
            CameraMode.PHOTO
        } else {
            effectiveMode
        }
        val attempts = buildList {
            add(Triple(finalSelector, effectiveMode, true))
            if (finalSelector != baseSelector) {
                add(Triple(finalSelector, effectiveMode, false))
                add(Triple(baseSelector, fallbackMode, true))
            }
            add(Triple(baseSelector, fallbackMode, false))
        }

        var bindResult: BindResult? = null
        var lastError: Throwable? = null
        for ((index, attempt) in attempts.withIndex()) {
            val (selector, modeToBind, useCustomRes) = attempt
            if (selector == baseSelector && finalSelector != baseSelector) {
                activeExtLabel = null
            }
            effectiveMode = modeToBind
            try {
                bindResult = buildUseCasesAndBind(
                    provider = provider,
                    lifecycleOwner = lifecycleOwner,
                    previewView = previewView,
                    selector = selector,
                    mode = modeToBind,
                    state = state,
                    flashMode = initialFlashMode,
                    useCustomResolution = useCustomRes,
                )
                break
            } catch (t: Throwable) {
                lastError = t
                Log.w(TAG, "Bind attempt $index failed (mode=$modeToBind customRes=$useCustomRes)", t)
            }
        }
        val resolvedBind = bindResult ?: run {
            Log.e(TAG, "Failed to bind camera use cases for mode=$effectiveMode", lastError)
            provider.unbindAll()
            _events.tryEmit(CameraEvent.ToastMessage(R.string.error_camera_unavailable))
            return
        }

        val camera = resolvedBind.camera
        boundCamera = camera
        previewUseCase = resolvedBind.preview
        imageCaptureUseCase = resolvedBind.imageCapture
        videoCaptureUseCase = resolvedBind.videoCapture
        imageAnalysisUseCase = resolvedBind.imageAnalysis

        val info = camera.cameraInfo
        runCatching {
            val camId = Camera2CameraInfo.from(info).cameraId
            Log.d(TAG, "Bound camera id=$camId mode=$effectiveMode ext=$activeExtLabel")
        }

        val hasFlash = info.hasFlashUnit()
        val syncedFlash = if (!hasFlash && effectiveFlash == FlashOption.TORCH) {
            FlashOption.OFF
        } else {
            effectiveFlash
        }
        imageCaptureUseCase?.flashMode = if (hasFlash) {
            syncedFlash.toImageCaptureFlashMode()
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
        val shouldTorch = syncedFlash == FlashOption.TORCH && hasFlash
        camera.cameraControl.enableTorch(shouldTorch)

        val zoomState = info.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1f
        val maxZoom = zoomState?.maxZoomRatio ?: 1f
        val presets = buildZoomPresets(minZoom, maxZoom)

        val expState = info.exposureState
        val expRange = expState.exposureCompensationRange
        val stepRational = expState.exposureCompensationStep
        val expStep = (
            if (stepRational.denominator != 0) {
                stepRational.numerator.toFloat() / stepRational.denominator.toFloat()
            } else {
                0.25f
            }
        ).takeIf { it.isFinite() && it > 0f } ?: 0.25f

        _uiState.update {
            it.copy(
                mode = effectiveMode,
                hasFlashUnit = hasFlash,
                flashOption = syncedFlash,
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
                canTakeVideoSnapshot = resolvedBind.canVideoSnapshot,
                isCameraReady = true,
                lastQrResult = if (effectiveMode == CameraMode.QR) it.lastQrResult else null,
            )
        }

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
        val state = _uiState.value
        if (state.recordingState != RecordingState.IDLE || activeRecording != null || state.isCapturing) return
        if (state.mode == mode) return
        cancelCountdown()

        val nextFlash = if (mode == CameraMode.VIDEO || mode == CameraMode.QR) {
            FlashOption.OFF
        } else {
            preferences.flashOption
        }
        val nextFront = if (mode == CameraMode.QR && state.hasBackCamera) {
            false
        } else {
            state.isFrontCamera
        }

        _uiState.update {
            it.copy(
                mode = mode,
                isFrontCamera = nextFront,
                flashOption = nextFlash,
                lastQrResult = null,
            )
        }
        rebindCamera()
    }

    fun flipCamera() {
        val state = _uiState.value
        if (state.recordingState != RecordingState.IDLE || activeRecording != null || state.isCapturing) return
        if (!state.hasFrontCamera || !state.hasBackCamera) return
        cancelCountdown()

        val nextFront = !state.isFrontCamera
        val nextFlash = if (state.flashOption == FlashOption.TORCH) {
            if (state.mode == CameraMode.VIDEO || state.mode == CameraMode.QR) {
                FlashOption.OFF
            } else {
                preferences.flashOption
            }
        } else {
            state.flashOption
        }

        _uiState.update {
            it.copy(
                isFrontCamera = nextFront,
                flashOption = nextFlash,
            )
        }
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
        if (state.mode != CameraMode.VIDEO && state.mode != CameraMode.QR && next != FlashOption.TORCH) {
            preferences.flashOption = next
        }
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
        if (_uiState.value.mode != CameraMode.VIDEO &&
            _uiState.value.recordingState == RecordingState.IDLE &&
            activeRecording == null
        ) {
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
        if (_uiState.value.mode == CameraMode.VIDEO &&
            _uiState.value.recordingState == RecordingState.IDLE &&
            activeRecording == null
        ) {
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
        if (_uiState.value.recordingState == RecordingState.IDLE && activeRecording == null) {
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
        if (_uiState.value.mode == CameraMode.PHOTO &&
            _uiState.value.recordingState == RecordingState.IDLE &&
            activeRecording == null
        ) {
            rebindCamera()
        }
    }

    fun setZoomRatio(ratio: Float) {
        if (!ratio.isFinite()) return
        val camera = boundCamera ?: return
        val state = _uiState.value
        if (state.maxZoomRatio <= state.minZoomRatio) return
        val clamped = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        _uiState.update { it.copy(zoomRatio = clamped) }
        camera.cameraControl.setZoomRatio(clamped)
    }

    fun scaleZoomBy(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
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
        if (!state.isCameraReady) return
        when (state.mode) {
            CameraMode.VIDEO -> {
                if (activeRecording == null && state.recordingState == RecordingState.IDLE) {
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

    fun onActivityStop() {
        cancelCountdown()
        if (activeRecording != null) {
            activeRecording?.stop()
        }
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
        val state = _uiState.value
        if (state.recordingState == RecordingState.IDLE || state.isCapturing) return
        capturePhotoNow(isSnapshot = true)
    }

    private fun playSoundSafe(soundType: Int) {
        runCatching { mediaActionSound.play(soundType) }
    }

    private fun capturePhotoNow(isSnapshot: Boolean = false) {
        val imageCapture = imageCaptureUseCase ?: return
        val state = _uiState.value
        if (state.isCapturing) return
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
                playSoundSafe(MediaActionSound.SHUTTER_CLICK)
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
            playSoundSafe(MediaActionSound.SHUTTER_CLICK)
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
                            secureSessionMedia.add(SecureMediaRef(savedUri, isVideo = false))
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
        if (activeRecording != null || _uiState.value.recordingState != RecordingState.IDLE) return

        val state = _uiState.value
        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val videoLocation = if (state.saveLocation) getLastKnownLocation() else null

        val basePending = if (state.launchPurpose == LaunchPurpose.VIDEO_CAPTURE_INTENT) {
            val tempFile = File(context.cacheDir, "avium_video_${System.currentTimeMillis()}.mp4")
            pendingVideoTempFile = tempFile
            val optsBuilder = FileOutputOptions.Builder(tempFile).apply {
                if (videoLocation != null) setLocation(videoLocation)
                if (videoDurationLimitSec > 0) setDurationLimitMillis(videoDurationLimitSec * 1000L)
                if (videoSizeLimitBytes > 0L) setFileSizeLimit(videoSizeLimitBytes)
            }
            videoCapture.output.prepareRecording(context, optsBuilder.build())
        } else {
            pendingVideoTempFile = null
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_$timestamp")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Camera")
            }
            val optsBuilder = MediaStoreOutputOptions.Builder(
                context.contentResolver,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ).setContentValues(contentValues).apply {
                if (videoLocation != null) setLocation(videoLocation)
            }
            videoCapture.output.prepareRecording(context, optsBuilder.build())
        }

        val pending = if (hasAudioPermission) {
            runCatching { basePending.withAudioEnabled() }.getOrElse {
                Log.w(TAG, "Audio unavailable for recording; continuing muted", it)
                basePending
            }
        } else {
            basePending
        }

        if (state.shutterSound) {
            playSoundSafe(MediaActionSound.START_VIDEO_RECORDING)
        }

        try {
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
                        if (_uiState.value.shutterSound) {
                            playSoundSafe(MediaActionSound.STOP_VIDEO_RECORDING)
                        }

                        val tempFile = pendingVideoTempFile
                        pendingVideoTempFile = null
                        val hasValidIntentFile = tempFile != null && tempFile.exists() && tempFile.length() > 0L
                        val savedUri = event.outputResults.outputUri
                        val hasValidOutput = if (tempFile != null) hasValidIntentFile else savedUri != Uri.EMPTY
                        val acceptableLimitOrStop = when (event.error) {
                            VideoRecordEvent.Finalize.ERROR_NONE,
                            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
                            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
                            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> true
                            else -> false
                        }

                        if (event.hasError() && !(acceptableLimitOrStop && hasValidOutput)) {
                            Log.e(TAG, "Video recording error=${event.error}", event.cause)
                            tempFile?.delete()
                            _events.tryEmit(CameraEvent.ToastMessage(R.string.error_video_failed))
                        } else if (hasValidIntentFile && tempFile != null) {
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
                        } else if (savedUri != Uri.EMPTY) {
                            if (_uiState.value.isSecureMode) {
                                secureSessionMedia.add(SecureMediaRef(savedUri, isVideo = true))
                            }
                            scope.launch {
                                val thumb = galleryRepository.loadThumbnailForUri(savedUri, isVideo = true)
                                if (thumb != null) {
                                    _uiState.update { it.copy(latestMedia = thumb) }
                                }
                            }
                        } else {
                            tempFile?.delete()
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start video recording", t)
            activeRecording = null
            pendingVideoTempFile?.delete()
            pendingVideoTempFile = null
            _uiState.update {
                it.copy(
                    recordingState = RecordingState.IDLE,
                    recordingDurationMs = 0L,
                )
            }
            _events.tryEmit(CameraEvent.ToastMessage(R.string.error_video_failed))
        }
    }

    fun togglePauseResumeRecording() {
        val rec = activeRecording ?: return
        runCatching {
            when (_uiState.value.recordingState) {
                RecordingState.RECORDING -> rec.pause()
                RecordingState.PAUSED -> rec.resume()
                RecordingState.IDLE -> Unit
            }
        }
    }

    fun stopVideoRecording() {
        runCatching { activeRecording?.stop() }
    }

    fun discardPendingCapture() {
        _uiState.value.pendingIntentCapture?.file?.delete()
        _uiState.update { it.copy(pendingIntentCapture = null) }
    }

    fun refreshGalleryThumbnail() {
        val state = _uiState.value
        if (state.launchPurpose != LaunchPurpose.STANDARD) return
        if (state.isSecureMode) {
            val latestSecure = secureSessionMedia.lastOrNull() ?: run {
                _uiState.update { it.copy(latestMedia = null) }
                return
            }
            scope.launch {
                val thumb = galleryRepository.loadThumbnailForUri(
                    latestSecure.uri,
                    isVideo = latestSecure.isVideo,
                )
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

    fun release(deletePendingCapture: Boolean = true) {
        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        cancelCountdown()
        activeRecording?.stop()
        activeRecording = null
        if (deletePendingCapture) {
            _uiState.value.pendingIntentCapture?.file?.delete()
            pendingVideoTempFile?.delete()
            pendingVideoTempFile = null
        }
        cameraProvider?.unbindAll()
        runCatching { mediaActionSound.release() }
        analysisExecutor.shutdown()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AviumCameraEngine"
    }
}
