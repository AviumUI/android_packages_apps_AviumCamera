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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.location.Location
import android.location.LocationManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withContext
import org.avium.camera.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

sealed interface CameraEvent {
    data object ShutterFlash : CameraEvent
    data class ToastMessage(val resId: Int) : CameraEvent
    data object QrScannedHaptic : CameraEvent
    data object RequestMicPermission : CameraEvent
}

class CameraEngine(
    private val context: Context,
    initialMode: CameraMode,
    launchPurpose: LaunchPurpose,
    isSecureMode: Boolean,
    initialFrontCamera: Boolean = false,
    private var videoDurationLimitSec: Int = 0,
    private var videoSizeLimitBytes: Long = 0L,
    overrideVideoQuality: VideoQualityOption? = null,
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

    private val sanitizedInitialMode = if (isSecureMode && initialMode == CameraMode.QR) {
        CameraMode.PHOTO
    } else {
        initialMode
    }

    private val initialFlash = if (sanitizedInitialMode == CameraMode.VIDEO || sanitizedInitialMode == CameraMode.QR) {
        FlashOption.OFF
    } else {
        preferences.flashOption
    }

    private val _uiState = MutableStateFlow(
        CameraUiState(
            mode = sanitizedInitialMode,
            isFrontCamera = initialFrontCamera && sanitizedInitialMode != CameraMode.QR,
            flashOption = initialFlash,
            timerOption = preferences.timerOption,
            aspectRatio = preferences.aspectRatio,
            videoQuality = overrideVideoQuality ?: preferences.videoQuality,
            videoFps = preferences.videoFps,
            capturePriority = preferences.capturePriority,
            showGrid = preferences.showGrid,
            shutterSound = preferences.shutterSound,
            mirrorSelfie = preferences.mirrorSelfie,
            saveLocation = preferences.saveLocation,
            hdrEnabled = preferences.hdrEnabled,
            autoQrInPhotoMode = preferences.autoQrInPhotoMode,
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
    private var currentPhysicalZoomRatios: List<Float> = emptyList()
    private var observedZoomLiveData: LiveData<ZoomState>? = null
    private val zoomObserver = Observer<ZoomState> { zs ->
        _uiState.update {
            it.copy(
                zoomRatio = zs.zoomRatio,
                minZoomRatio = zs.minZoomRatio,
                maxZoomRatio = zs.maxZoomRatio,
                zoomPresets = buildZoomPresets(zs.minZoomRatio, zs.maxZoomRatio, currentPhysicalZoomRatios),
            )
        }
    }
    private var currentPreviewView: PreviewView? = null
    private var countdownJob: Job? = null
    private var focusAutoCancelJob: Job? = null
    private var photoQrAutoHideJob: Job? = null
    private var suppressedPhotoQrValue: String? = null
    private var suppressedPhotoQrUntilMs: Long = 0L
    private var screenFlashJob: Job? = null
    private var screenFlashWatchdogJob: Job? = null
    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    @Volatile
    private var ambientLux: Float? = null
    private var lightSensorRegistered = false
    private val lightSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val lux = event?.values?.firstOrNull() ?: return
            if (lux.isFinite() && lux >= 0f) {
                ambientLux = lux
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    private var currentRotation: Int = Surface.ROTATION_0
    private var extensionsProbeStarted = false
    private var promptedMicThisSession = false
    private var inFlightCaptures = 0
    private var isWaitingForExposure = false
    private var isIntentCaptureInFlight = false
    private var hasVideoQualityOverride = overrideVideoQuality != null

    private data class SecureMediaRef(val uri: Uri, val isVideo: Boolean)
    private val secureSessionMedia = mutableListOf<SecureMediaRef>()

    private data class BindResult(
        val camera: Camera,
        val preview: Preview,
        val imageCapture: ImageCapture?,
        val videoCapture: VideoCapture<Recorder>?,
        val imageAnalysis: ImageAnalysis?,
        val canVideoSnapshot: Boolean,
        val boundVideoFps: Int = 30,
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
        overrideVideoQuality: VideoQualityOption? = null,
    ) {
        cancelCountdown()
        activeRecording?.stop()
        discardPendingCapture()
        videoDurationLimitSec = durationLimitSec
        videoSizeLimitBytes = sizeLimitBytes
        hasVideoQualityOverride = overrideVideoQuality != null

        if (newSecureMode) {
            secureSessionMedia.clear()
        }

        val sanitizedMode = if (newSecureMode && newMode == CameraMode.QR) {
            CameraMode.PHOTO
        } else {
            newMode
        }

        val nextFlash = if (sanitizedMode == CameraMode.VIDEO || sanitizedMode == CameraMode.QR) {
            FlashOption.OFF
        } else {
            preferences.flashOption
        }

        _uiState.update { state ->
            val useFront = when {
                sanitizedMode == CameraMode.QR && state.hasBackCamera -> false
                preferFrontCamera == true && state.hasFrontCamera -> true
                preferFrontCamera == false && state.hasBackCamera -> false
                else -> state.isFrontCamera
            }
            state.copy(
                mode = sanitizedMode,
                isFrontCamera = useFront,
                flashOption = nextFlash,
                videoQuality = overrideVideoQuality ?: preferences.videoQuality,
                launchPurpose = newLaunchPurpose,
                isSecureMode = newSecureMode,
                isAeAfLocked = false,
                exposureIndex = 0,
                lastQrResult = null,
                photoQrHint = null,
                latestMedia = if (newSecureMode || newLaunchPurpose != LaunchPurpose.STANDARD) null else state.latestMedia,
            )
        }
        dismissPhotoQrHint(suppressSameCode = false)

        if (currentLifecycleOwner != null && currentPreviewView != null && cameraProvider != null) {
            rebindCamera()
            refreshGalleryThumbnail()
        }
    }

    fun clearSecureSession() {
        cancelCountdown()
        dismissScreenFlash()
        dismissPhotoQrHint(suppressSameCode = false)
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        activeRecording?.stop()
        discardPendingCapture()
        secureSessionMedia.clear()
        _uiState.update {
            it.copy(
                latestMedia = null,
                isAeAfLocked = false,
                exposureIndex = 0,
                lastQrResult = null,
                photoQrHint = null,
            )
        }
    }

    fun syncLocationPermission(hasPermission: Boolean) {
        if (!hasPermission && _uiState.value.saveLocation) {
            preferences.saveLocation = false
            _uiState.update { it.copy(saveLocation = false) }
        }
    }

    fun updateDeviceRotation(surfaceRotation: Int) {
        if (currentRotation == surfaceRotation) return
        currentRotation = surfaceRotation
        imageCaptureUseCase?.targetRotation = surfaceRotation
        videoCaptureUseCase?.targetRotation = surfaceRotation
        imageAnalysisUseCase?.targetRotation = surfaceRotation
        _uiState.update { it.copy(deviceRotation = surfaceRotation) }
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
        updateAvailableCameras(provider)
        probeExtensionsAsync(provider)
    }

    private fun probeExtensionsAsync(provider: ProcessCameraProvider) {
        if (extensionsManager != null || extensionsProbeStarted) return
        extensionsProbeStarted = true
        scope.launch {
            val mgr = runCatching {
                ExtensionsManager.getInstanceAsync(context, provider).await()
            }.getOrNull() ?: return@launch
            extensionsManager = mgr
            refreshExtensionCapabilities(provider, mgr)
        }
    }

    private fun resolveBaseSelector(provider: ProcessCameraProvider, state: CameraUiState): CameraSelector {
        return when {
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
    }

    private fun refreshExtensionCapabilities(provider: ProcessCameraProvider, extMgr: ExtensionsManager) {
        val state = _uiState.value
        val baseSelector = resolveBaseSelector(provider, state)
        val nightSupported = runCatching {
            extMgr.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT)
        }.getOrDefault(false)
        val portraitSupported = runCatching {
            extMgr.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH)
        }.getOrDefault(false)
        val hdrSupported = runCatching {
            extMgr.isExtensionAvailable(baseSelector, ExtensionMode.HDR)
        }.getOrDefault(false)

        _uiState.update {
            it.copy(
                isNightSupported = nightSupported,
                isPortraitSupported = portraitSupported,
                isHdrSupported = hdrSupported,
            )
        }

        val updated = _uiState.value
        if (updated.mode == CameraMode.PHOTO &&
            updated.hdrEnabled &&
            hdrSupported &&
            updated.activeExtensionLabel == null &&
            updated.recordingState == RecordingState.IDLE &&
            activeRecording == null &&
            !isWaitingForExposure &&
            currentLifecycleOwner != null &&
            currentPreviewView != null
        ) {
            rebindCamera()
        }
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
                val matchedInfo = runCatching {
                    selector.filter(provider.availableCameraInfos).firstOrNull()
                }.getOrNull()
                val eisSupported = useCustomResolution && matchedInfo?.let {
                    runCatching { Recorder.getVideoCapabilities(it).isStabilizationSupported() }.getOrDefault(false)
                } == true
                val wants60Fps = useCustomResolution &&
                    preferences.videoFps >= 60 &&
                    matchedInfo != null &&
                    supports60Fps(matchedInfo)

                fun createVideoCapture(target60Fps: Boolean): VideoCapture<Recorder> {
                    val builder = VideoCapture.Builder(recorder)
                        .setTargetRotation(currentRotation)
                    if (eisSupported) {
                        builder.setVideoStabilizationEnabled(true)
                    }
                    if (target60Fps) {
                        builder.setTargetFrameRate(Range(60, 60))
                    }
                    return builder.build()
                }

                if (wants60Fps) {
                    val videoCapture60 = createVideoCapture(target60Fps = true)
                    val snapshot60 = createImageCapture()
                    val bound60 = try {
                        val cam = provider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            videoCapture60,
                            snapshot60,
                        )
                        BindResult(cam, preview, snapshot60, videoCapture60, null, canVideoSnapshot = true, boundVideoFps = 60)
                    } catch (_: Throwable) {
                        provider.unbindAll()
                        try {
                            val cam = provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                videoCapture60,
                            )
                            BindResult(cam, preview, null, videoCapture60, null, canVideoSnapshot = false, boundVideoFps = 60)
                        } catch (t60: Throwable) {
                            Log.w(TAG, "60fps video bind failed; falling back to 30fps", t60)
                            provider.unbindAll()
                            null
                        }
                    }
                    if (bound60 != null) return bound60
                }

                val videoCapture30 = createVideoCapture(target60Fps = false)
                val snapshotCapture = createImageCapture()
                try {
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        videoCapture30,
                        snapshotCapture,
                    )
                    BindResult(cam, preview, snapshotCapture, videoCapture30, null, canVideoSnapshot = true, boundVideoFps = 30)
                } catch (_: Throwable) {
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        videoCapture30,
                    )
                    BindResult(cam, preview, null, videoCapture30, null, canVideoSnapshot = false, boundVideoFps = 30)
                }
            }
            CameraMode.QR -> {
                val analysisBuilder = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(currentRotation)
                if (useCustomResolution) {
                    val qrResolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()
                    analysisBuilder.setResolutionSelector(qrResolutionSelector)
                }
                val imageAnalysis = analysisBuilder.build().apply {
                    setAnalyzer(
                        analysisExecutor,
                        QrCodeAnalyzer(
                            isPaused = { _uiState.value.lastQrResult != null },
                        ) { qr ->
                            var accepted = false
                            _uiState.update { current ->
                                if (current.lastQrResult != null) {
                                    current
                                } else {
                                    accepted = true
                                    current.copy(lastQrResult = qr)
                                }
                            }
                            if (accepted) {
                                _events.tryEmit(CameraEvent.QrScannedHaptic)
                            }
                        },
                    )
                }
                val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
                BindResult(cam, preview, null, null, imageAnalysis, canVideoSnapshot = false)
            }
            CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.PORTRAIT -> {
                val imageCapture = createImageCapture()
                val shouldAttachPhotoQr = mode == CameraMode.PHOTO &&
                    state.autoQrInPhotoMode &&
                    !state.isSecureMode
                if (shouldAttachPhotoQr) {
                    val analysisBuilder = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetRotation(currentRotation)
                    if (useCustomResolution) {
                        val photoQrResSelector = ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(960, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                                ),
                            )
                            .build()
                        analysisBuilder.setResolutionSelector(photoQrResSelector)
                    }
                    val photoQrAnalysis = analysisBuilder.build().apply {
                        setAnalyzer(
                            analysisExecutor,
                            QrCodeAnalyzer(
                                analyzeIntervalMs = QrCodeAnalyzer.PHOTO_MODE_ANALYZE_INTERVAL_MS,
                                isPaused = {
                                    val st = _uiState.value
                                    st.isCapturing || st.mode != CameraMode.PHOTO || !st.autoQrInPhotoMode || st.isSecureMode
                                },
                            ) { qr ->
                                scope.launch { onPhotoQrDetected(qr) }
                            },
                        )
                    }
                    try {
                        val cam = provider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            imageCapture,
                            photoQrAnalysis,
                        )
                        BindResult(cam, preview, imageCapture, null, photoQrAnalysis, canVideoSnapshot = false)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Photo QR ImageAnalysis bind failed; falling back to Preview+ImageCapture", t)
                        provider.unbindAll()
                        val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                        BindResult(cam, preview, imageCapture, null, null, canVideoSnapshot = false)
                    }
                } else {
                    val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                    BindResult(cam, preview, imageCapture, null, null, canVideoSnapshot = false)
                }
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
        dismissScreenFlash()
        dismissPhotoQrHint(suppressSameCode = false)
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        boundCamera = null
        previewUseCase = null
        imageCaptureUseCase = null
        videoCaptureUseCase = null
        imageAnalysisUseCase = null
        _uiState.update { it.copy(isCameraReady = false, isAeAfLocked = false) }

        val state = _uiState.value
        val baseSelector = resolveBaseSelector(provider, state)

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
        currentPhysicalZoomRatios = detectPhysicalZoomRatios(info)
        val presets = buildZoomPresets(minZoom, maxZoom, currentPhysicalZoomRatios)
        val is60FpsSupported = supports60Fps(info)
        val effectiveVideoFps = when {
            !is60FpsSupported -> 30
            effectiveMode == CameraMode.VIDEO -> resolvedBind.boundVideoFps
            else -> preferences.videoFps
        }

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
        if (expState.isExposureCompensationSupported && expState.exposureCompensationIndex != 0) {
            camera.cameraControl.setExposureCompensationIndex(0)
        }

        val rawSupportedQualities = runCatching {
            Recorder.getVideoCapabilities(info).getSupportedQualities(DynamicRange.SDR)
        }.getOrNull().orEmpty()
        val supportedQualities = VideoQualityOption.entries.filter { opt ->
            rawSupportedQualities.contains(opt.cameraQuality)
        }.ifEmpty { listOf(VideoQualityOption.HD, VideoQualityOption.FHD) }

        val effectiveVideoQuality = if (state.videoQuality in supportedQualities) {
            state.videoQuality
        } else if (VideoQualityOption.FHD in supportedQualities) {
            VideoQualityOption.FHD
        } else {
            supportedQualities.last()
        }
        if (!hasVideoQualityOverride && effectiveVideoQuality != state.videoQuality) {
            preferences.videoQuality = effectiveVideoQuality
        }

        _uiState.update {
            it.copy(
                mode = effectiveMode,
                hasFlashUnit = hasFlash,
                flashOption = syncedFlash,
                videoQuality = effectiveVideoQuality,
                supportedVideoQualities = supportedQualities,
                videoFps = effectiveVideoFps,
                is60FpsSupported = is60FpsSupported,
                isNightSupported = nightSupported,
                isPortraitSupported = portraitSupported,
                isHdrSupported = hdrSupported,
                activeExtensionLabel = activeExtLabel,
                zoomRatio = zoomState?.zoomRatio ?: 1f,
                minZoomRatio = minZoom,
                maxZoomRatio = maxZoom,
                zoomPresets = presets,
                isExposureSupported = expState.isExposureCompensationSupported,
                exposureIndex = 0,
                exposureMin = expRange.lower,
                exposureMax = expRange.upper,
                exposureStep = expStep,
                isAeAfLocked = false,
                canTakeVideoSnapshot = resolvedBind.canVideoSnapshot,
                isCameraReady = true,
                lastQrResult = if (effectiveMode == CameraMode.QR) it.lastQrResult else null,
                photoQrHint = null,
            )
        }

        updateLightSensorMonitoring()
        observedZoomLiveData = info.zoomState
        info.zoomState.observe(lifecycleOwner, zoomObserver)
    }

    private fun supports60Fps(info: CameraInfo): Boolean {
        return runCatching {
            info.supportedFrameRateRanges.any { range ->
                range.upper >= 60 && range.lower <= 60
            }
        }.getOrDefault(false)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun detectPhysicalZoomRatios(info: CameraInfo): List<Float> {
        return runCatching {
            val physicalInfos = info.physicalCameraInfos
            if (physicalInfos.size <= 1) return@runCatching emptyList()

            val intrinsicCandidates = mutableListOf<Float>()
            val focalEntries = mutableListOf<Triple<Float, Float?, Float?>>()
            for (phys in physicalInfos) {
                val intrinsic = runCatching { phys.intrinsicZoomRatio }.getOrDefault(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
                if (intrinsic != CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN && intrinsic.isFinite() && intrinsic > 0.1f) {
                    intrinsicCandidates.add(intrinsic)
                }
                val cam2 = runCatching { Camera2CameraInfo.from(phys) }.getOrNull()
                val focal = cam2?.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.firstOrNull()
                    ?.takeIf { it.isFinite() && it > 0f }
                val sensorW = cam2?.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                    ?.width
                    ?.takeIf { it.isFinite() && it > 0f }
                if (focal != null) {
                    val intrVal = intrinsic.takeIf {
                        it != CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN && it.isFinite() && it > 0.1f
                    }
                    focalEntries.add(Triple(focal, sensorW, intrVal))
                }
            }

            if (intrinsicCandidates.size >= 2) {
                return@runCatching intrinsicCandidates.sorted()
            }
            if (focalEntries.size < 2) return@runCatching emptyList()

            val logicalFocal = runCatching {
                Camera2CameraInfo.from(info)
                    .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.firstOrNull()
                    ?.takeIf { it.isFinite() && it > 0f }
            }.getOrNull()

            val primaryEntry = focalEntries.minByOrNull { (focal, _, intr) ->
                when {
                    intr != null -> abs(intr - 1f)
                    logicalFocal != null -> abs(focal - logicalFocal)
                    else -> abs(focal - 4.5f)
                }
            } ?: return@runCatching emptyList()

            val primaryFocal = primaryEntry.first
            val primarySensorW = primaryEntry.second
            focalEntries.mapNotNull { (focal, sensorW, _) ->
                val ratio = if (primarySensorW != null && sensorW != null && sensorW > 0f) {
                    (focal / primaryFocal) * (primarySensorW / sensorW)
                } else {
                    focal / primaryFocal
                }
                ratio.takeIf { it.isFinite() && it in 0.25f..20f }
            }.sorted()
        }.getOrDefault(emptyList())
    }

    private fun formatZoomPresetLabel(ratio: Float): String {
        val roundedInt = ratio.roundToInt()
        return if (abs(ratio - roundedInt.toFloat()) < 0.06f && roundedInt >= 1) {
            "${roundedInt}x"
        } else {
            val oneDecimal = (ratio * 10f).roundToInt() / 10f
            String.format(Locale.US, "%.1fx", oneDecimal)
        }
    }

    private fun buildZoomPresets(
        minZoom: Float,
        maxZoom: Float,
        physicalRatios: List<Float> = emptyList(),
    ): List<ZoomPreset> {
        val candidates = mutableListOf<ZoomPreset>()
        val safeMin = minZoom.coerceAtLeast(0.1f)
        val safeMax = maxZoom.coerceAtLeast(safeMin)

        if (safeMin < 0.9f) {
            val opticalUw = physicalRatios
                .firstOrNull { it in safeMin..0.88f }
                ?.coerceIn(safeMin, 0.88f)
                ?: safeMin
            val roundedUw = ((opticalUw * 10f).roundToInt() / 10f).coerceIn(safeMin, 0.88f)
            val targetRatio = if (abs(roundedUw - safeMin) < 0.08f) safeMin else roundedUw
            candidates.add(ZoomPreset(targetRatio, formatZoomPresetLabel(roundedUw)))
        }

        val oneX = 1.0f.coerceIn(safeMin, safeMax)
        candidates.add(ZoomPreset(oneX, "1x"))

        val opticalTele = physicalRatios
            .filter { it >= 1.7f && it <= safeMax + 0.05f }
            .map { ((it * 10f).roundToInt() / 10f).coerceIn(safeMin, safeMax) }

        val standardSteps = buildList {
            if (safeMax >= 2.0f) add(2.0f)
            if (safeMax >= 3.0f && safeMax < 5.0f) add(3.0f)
            if (safeMax >= 5.0f) add(5.0f)
            if (safeMax >= 10.0f) add(10.0f)
        }

        val teleTargets = mutableListOf<Float>()
        for (opt in opticalTele) {
            if (teleTargets.none { abs(it - opt) < 0.45f }) {
                teleTargets.add(opt)
            }
        }
        for (step in standardSteps) {
            if (teleTargets.none { abs(it - step) < 0.45f }) {
                teleTargets.add(step)
            }
        }
        teleTargets.sorted().forEach { r ->
            candidates.add(ZoomPreset(r, formatZoomPresetLabel(r)))
        }

        val deduped = mutableListOf<ZoomPreset>()
        for (preset in candidates.sortedBy { it.ratio }) {
            if (deduped.none { abs(it.ratio - preset.ratio) < 0.25f }) {
                deduped.add(preset)
            }
        }
        return if (deduped.size <= 5) {
            deduped
        } else {
            val keep = mutableListOf<ZoomPreset>()
            deduped.firstOrNull { it.ratio < 0.95f }?.let(keep::add)
            deduped.firstOrNull { abs(it.ratio - 1f) < 0.1f }?.let(keep::add)
            val remaining = deduped.filter { it !in keep }
            val slots = (5 - keep.size).coerceAtLeast(0)
            if (remaining.size <= slots) {
                keep.addAll(remaining)
            } else if (slots > 0) {
                keep.add(remaining.first())
                if (slots >= 3) {
                    keep.add(remaining[remaining.size / 2])
                }
                if (slots >= 2) {
                    keep.add(remaining.last())
                }
            }
            keep.distinctBy { it.label }.sortedBy { it.ratio }
        }
    }

    fun selectMode(mode: CameraMode) {
        val state = _uiState.value
        if (state.isSecureMode && mode == CameraMode.QR) return
        if (state.recordingState != RecordingState.IDLE || activeRecording != null || isWaitingForExposure) return
        if (state.mode == mode) return
        cancelCountdown()

        if (mode == CameraMode.VIDEO && !state.isSecureMode && !promptedMicThisSession) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                promptedMicThisSession = true
                _events.tryEmit(CameraEvent.RequestMicPermission)
            }
        }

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
                isAeAfLocked = false,
                exposureIndex = 0,
                lastQrResult = null,
            )
        }
        rebindCamera()
    }

    fun flipCamera() {
        val state = _uiState.value
        if (state.recordingState != RecordingState.IDLE || activeRecording != null || isWaitingForExposure) return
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
                isAeAfLocked = false,
                exposureIndex = 0,
            )
        }
        rebindCamera()
    }

    fun cycleFlash() {
        val state = _uiState.value
        if (!state.isFlashAvailable) return
        val next = when {
            state.canUseScreenFlash -> {
                when (state.flashOption) {
                    FlashOption.OFF -> FlashOption.AUTO
                    FlashOption.AUTO -> FlashOption.ON
                    FlashOption.ON, FlashOption.TORCH -> FlashOption.OFF
                }
            }
            state.mode == CameraMode.VIDEO || state.mode == CameraMode.QR -> {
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
        if (state.hasFlashUnit) {
            imageCaptureUseCase?.flashMode = next.toImageCaptureFlashMode()
            boundCamera?.cameraControl?.enableTorch(next == FlashOption.TORCH)
        } else {
            imageCaptureUseCase?.flashMode = ImageCapture.FLASH_MODE_OFF
        }
        updateLightSensorMonitoring()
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
        val supported = _uiState.value.supportedVideoQualities
        if (supported.isNotEmpty() && quality !in supported) return
        if (_uiState.value.videoQuality == quality) return
        hasVideoQualityOverride = false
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
        val state = _uiState.value
        val supported = state.supportedVideoQualities.ifEmpty { VideoQualityOption.entries }
        val idx = supported.indexOf(state.videoQuality)
        val next = supported[(idx + 1) % supported.size]
        setVideoQuality(next)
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

    fun setVideoFps(fps: Int) {
        val normalized = if (fps >= 60) 60 else 30
        if (normalized == 60 && !_uiState.value.is60FpsSupported) return
        if (_uiState.value.videoFps == normalized) return
        preferences.videoFps = normalized
        _uiState.update { it.copy(videoFps = normalized) }
        if (_uiState.value.mode == CameraMode.VIDEO &&
            _uiState.value.recordingState == RecordingState.IDLE &&
            activeRecording == null
        ) {
            rebindCamera()
        }
    }

    fun setAutoQrInPhotoMode(enabled: Boolean) {
        if (_uiState.value.autoQrInPhotoMode == enabled) return
        preferences.autoQrInPhotoMode = enabled
        if (!enabled) {
            dismissPhotoQrHint(suppressSameCode = false)
        }
        _uiState.update {
            it.copy(
                autoQrInPhotoMode = enabled,
                photoQrHint = if (enabled) it.photoQrHint else null,
            )
        }
        if (_uiState.value.mode == CameraMode.PHOTO &&
            !_uiState.value.isSecureMode &&
            _uiState.value.recordingState == RecordingState.IDLE &&
            activeRecording == null
        ) {
            rebindCamera()
        }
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
        if (!state.isAeAfLocked) {
            focusAutoCancelJob?.cancel()
            if (clamped != 0) {
                focusAutoCancelJob = scope.launch {
                    delay(EV_AUTO_RESET_AFTER_DRAG_MS)
                    if (!_uiState.value.isAeAfLocked) {
                        resetExposure()
                    }
                }
            }
        }
    }

    fun resetExposure() {
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        val state = _uiState.value
        if (state.isExposureSupported) {
            boundCamera?.cameraControl?.setExposureCompensationIndex(0)
        }
        if (state.exposureIndex != 0) {
            _uiState.update { it.copy(exposureIndex = 0) }
        }
    }

    fun focusAt(x: Float, y: Float) {
        val previewView = currentPreviewView ?: return
        val camera = boundCamera ?: return
        focusAutoCancelJob?.cancel()
        if (_uiState.value.isAeAfLocked) {
            _uiState.update { it.copy(isAeAfLocked = false) }
        }
        resetExposure()
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .setAutoCancelDuration(FOCUS_AUTO_CANCEL_SECONDS, TimeUnit.SECONDS)
            .build()
        camera.cameraControl.startFocusAndMetering(action)
        focusAutoCancelJob = scope.launch {
            delay(FOCUS_AUTO_CANCEL_SECONDS * 1000L)
            if (!_uiState.value.isAeAfLocked) {
                resetExposure()
            }
        }
    }

    fun lockAeAfAt(x: Float, y: Float) {
        val previewView = currentPreviewView ?: return
        val camera = boundCamera ?: return
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .disableAutoCancel()
            .build()
        camera.cameraControl.startFocusAndMetering(action)
        _uiState.update { it.copy(isAeAfLocked = true) }
    }

    fun unlockAeAf() {
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        boundCamera?.cameraControl?.cancelFocusAndMetering()
        _uiState.update { it.copy(isAeAfLocked = false) }
        resetExposure()
    }

    fun dismissQrResult() {
        _uiState.update { it.copy(lastQrResult = null) }
    }

    private fun onPhotoQrDetected(qr: QrScanResult) {
        val state = _uiState.value
        if (state.mode != CameraMode.PHOTO || !state.autoQrInPhotoMode || state.isSecureMode) return
        val now = System.currentTimeMillis()
        if (qr.rawValue == suppressedPhotoQrValue && now < suppressedPhotoQrUntilMs) return

        val isNewDetection = state.photoQrHint?.rawValue != qr.rawValue
        _uiState.update { it.copy(photoQrHint = qr) }
        if (isNewDetection) {
            _events.tryEmit(CameraEvent.QrScannedHaptic)
        }
        photoQrAutoHideJob?.cancel()
        photoQrAutoHideJob = scope.launch {
            delay(PHOTO_QR_AUTO_HIDE_MS)
            _uiState.update { it.copy(photoQrHint = null) }
        }
    }

    fun dismissPhotoQrHint(suppressSameCode: Boolean = true) {
        photoQrAutoHideJob?.cancel()
        photoQrAutoHideJob = null
        val currentRaw = _uiState.value.photoQrHint?.rawValue
        if (suppressSameCode && currentRaw != null) {
            suppressedPhotoQrValue = currentRaw
            suppressedPhotoQrUntilMs = System.currentTimeMillis() + PHOTO_QR_SUPPRESS_MS
        }
        if (_uiState.value.photoQrHint != null) {
            _uiState.update { it.copy(photoQrHint = null) }
        }
    }

    private fun updateLightSensorMonitoring() {
        val state = _uiState.value
        val shouldMonitor = state.canUseScreenFlash && state.flashOption == FlashOption.AUTO
        if (shouldMonitor && !lightSensorRegistered) {
            val lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
            if (lightSensor != null) {
                lightSensorRegistered = runCatching {
                    sensorManager?.registerListener(
                        lightSensorListener,
                        lightSensor,
                        SensorManager.SENSOR_DELAY_NORMAL,
                    ) == true
                }.getOrDefault(false)
            }
        } else if (!shouldMonitor && lightSensorRegistered) {
            unregisterLightSensor()
        }
    }

    private fun unregisterLightSensor() {
        if (!lightSensorRegistered) return
        lightSensorRegistered = false
        runCatching { sensorManager?.unregisterListener(lightSensorListener) }
    }

    private fun dismissScreenFlash() {
        screenFlashJob?.cancel()
        screenFlashJob = null
        screenFlashWatchdogJob?.cancel()
        screenFlashWatchdogJob = null
        if (_uiState.value.isScreenFlashActive) {
            _uiState.update { it.copy(isScreenFlashActive = false) }
        }
    }

    fun scanQrFromUri(uri: Uri) {
        scope.launch {
            val bitmap = galleryRepository.decodeBitmapForQr(uri)
            if (bitmap == null) {
                _events.tryEmit(CameraEvent.ToastMessage(R.string.qr_not_found))
                return@launch
            }
            val result = withContext(Dispatchers.Default) {
                try {
                    QrCodeAnalyzer.decodeBitmap(bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
            if (result != null) {
                _uiState.update { it.copy(lastQrResult = result) }
                _events.tryEmit(CameraEvent.QrScannedHaptic)
            } else {
                _events.tryEmit(CameraEvent.ToastMessage(R.string.qr_not_found))
            }
        }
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

    fun onActivityResume() {
        updateLightSensorMonitoring()
    }

    fun onActivityStop() {
        cancelCountdown()
        dismissScreenFlash()
        dismissPhotoQrHint(suppressSameCode = false)
        unregisterLightSensor()
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        if (_uiState.value.isAeAfLocked || _uiState.value.exposureIndex != 0) {
            _uiState.update { it.copy(isAeAfLocked = false, exposureIndex = 0) }
        }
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

    private fun syncCapturingState() {
        val blocked = isIntentCaptureInFlight || isWaitingForExposure || inFlightCaptures >= MAX_IN_FLIGHT_CAPTURES
        if (_uiState.value.isCapturing != blocked) {
            _uiState.update { it.copy(isCapturing = blocked) }
        }
    }

    private fun capturePhotoNow(isSnapshot: Boolean = false) {
        val imageCapture = imageCaptureUseCase ?: return
        val state = _uiState.value
        val isIntentPhoto = !isSnapshot && state.launchPurpose == LaunchPurpose.IMAGE_CAPTURE_INTENT
        if (isIntentPhoto && (isIntentCaptureInFlight || inFlightCaptures > 0)) return
        if (!isIntentPhoto && (isWaitingForExposure || inFlightCaptures >= MAX_IN_FLIGHT_CAPTURES)) return

        inFlightCaptures += 1
        isWaitingForExposure = true
        if (isIntentPhoto) {
            isIntentCaptureInFlight = true
        }
        syncCapturingState()

        val lux = ambientLux
        val shouldUseScreenFlash = !isSnapshot && state.canUseScreenFlash && (
            state.flashOption == FlashOption.ON ||
                (state.flashOption == FlashOption.AUTO && (lux == null || lux < SCREEN_FLASH_AUTO_LUX_THRESHOLD))
            )

        if (shouldUseScreenFlash) {
            screenFlashJob?.cancel()
            screenFlashWatchdogJob?.cancel()
            _uiState.update { it.copy(isScreenFlashActive = true) }
            screenFlashWatchdogJob = scope.launch {
                delay(SCREEN_FLASH_WATCHDOG_MS)
                dismissScreenFlash()
            }
            screenFlashJob = scope.launch {
                try {
                    delay(SCREEN_FLASH_PRE_CAPTURE_MS)
                } catch (ce: CancellationException) {
                    inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                    isWaitingForExposure = false
                    if (isIntentPhoto) {
                        isIntentCaptureInFlight = false
                    }
                    syncCapturingState()
                    _uiState.update { it.copy(isScreenFlashActive = false) }
                    throw ce
                }
                val activeCapture = imageCaptureUseCase
                if (activeCapture == null) {
                    inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                    isWaitingForExposure = false
                    if (isIntentPhoto) {
                        isIntentCaptureInFlight = false
                    }
                    syncCapturingState()
                    dismissScreenFlash()
                    return@launch
                }
                executeImageCapture(
                    imageCapture = activeCapture,
                    state = state,
                    isSnapshot = isSnapshot,
                    isIntentPhoto = isIntentPhoto,
                    usedScreenFlash = true,
                )
            }
            return
        }

        executeImageCapture(
            imageCapture = imageCapture,
            state = state,
            isSnapshot = isSnapshot,
            isIntentPhoto = isIntentPhoto,
            usedScreenFlash = false,
        )
    }

    private fun executeImageCapture(
        imageCapture: ImageCapture,
        state: CameraUiState,
        isSnapshot: Boolean,
        isIntentPhoto: Boolean,
        usedScreenFlash: Boolean,
    ) {
        val metadata = ImageCapture.Metadata().apply {
            isReversedHorizontal = state.isFrontCamera && state.mirrorSelfie
            if (state.saveLocation) {
                location = getLastKnownLocation()
            }
        }

        val shouldPlayShutterSound = state.shutterSound
        var feedbackTriggered = false
        fun triggerExposureFeedback() {
            if (feedbackTriggered) return
            feedbackTriggered = true
            if (shouldPlayShutterSound) {
                playSoundSafe(MediaActionSound.SHUTTER_CLICK)
            }
            if (!usedScreenFlash) {
                _events.tryEmit(CameraEvent.ShutterFlash)
            }
        }

        if (isIntentPhoto) {
            val tempFile = File(context.cacheDir, "avium_capture_${System.currentTimeMillis()}.jpg")
            val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile)
                .setMetadata(metadata)
                .build()

            imageCapture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onCaptureStarted() {
                        triggerExposureFeedback()
                        if (usedScreenFlash) dismissScreenFlash()
                        isWaitingForExposure = false
                        syncCapturingState()
                    }

                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        triggerExposureFeedback()
                        if (usedScreenFlash) dismissScreenFlash()
                        scope.launch {
                            val bmp = galleryRepository.decodeOrientedBitmap(tempFile)
                            inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                            isWaitingForExposure = false
                            isIntentCaptureInFlight = false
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
                        if (usedScreenFlash) dismissScreenFlash()
                        tempFile.delete()
                        inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                        isWaitingForExposure = false
                        isIntentCaptureInFlight = false
                        syncCapturingState()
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

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onCaptureStarted() {
                    triggerExposureFeedback()
                    if (usedScreenFlash) dismissScreenFlash()
                    isWaitingForExposure = false
                    syncCapturingState()
                }

                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    triggerExposureFeedback()
                    if (usedScreenFlash) dismissScreenFlash()
                    inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                    isWaitingForExposure = false
                    syncCapturingState()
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
                    if (usedScreenFlash) dismissScreenFlash()
                    inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                    isWaitingForExposure = false
                    syncCapturingState()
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
                _events.tryEmit(CameraEvent.ToastMessage(R.string.toast_video_muted_no_mic))
                basePending
            }
        } else {
            _events.tryEmit(CameraEvent.ToastMessage(R.string.toast_video_muted_no_mic))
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
                        val isInsufficientStorage = event.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE
                        if (isInsufficientStorage) {
                            _events.tryEmit(CameraEvent.ToastMessage(R.string.error_insufficient_storage))
                        }
                        val acceptableLimitOrStop = when (event.error) {
                            VideoRecordEvent.Finalize.ERROR_NONE,
                            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
                            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
                            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE,
                            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> true
                            else -> false
                        }

                        if (event.hasError() && !(acceptableLimitOrStop && hasValidOutput)) {
                            Log.e(TAG, "Video recording error=${event.error}", event.cause)
                            tempFile?.delete()
                            if (!isInsufficientStorage) {
                                _events.tryEmit(CameraEvent.ToastMessage(R.string.error_video_failed))
                            }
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
        val now = System.currentTimeMillis()
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            val ageMs = now - loc.time
            if (loc.time <= 0L || ageMs > MAX_LOCATION_AGE_MS || ageMs < -60_000L) continue
            if (best == null) {
                best = loc
            } else {
                val timeDelta = loc.time - best.time
                val isSignificantlyNewer = timeDelta > LOCATION_SIGNIFICANT_DELTA_MS
                val isNotSignificantlyOlder = timeDelta >= -LOCATION_SIGNIFICANT_DELTA_MS
                val isMoreAccurate = loc.accuracy < best.accuracy
                if (isSignificantlyNewer || (isNotSignificantlyOlder && isMoreAccurate)) {
                    best = loc
                }
            }
        }
        return best
    }

    fun release(deletePendingCapture: Boolean = true) {
        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        dismissScreenFlash()
        dismissPhotoQrHint(suppressSameCode = false)
        unregisterLightSensor()
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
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
        private const val MAX_IN_FLIGHT_CAPTURES = 3
        private const val FOCUS_AUTO_CANCEL_SECONDS = 5L
        private const val EV_AUTO_RESET_AFTER_DRAG_MS = 10_000L
        private const val MAX_LOCATION_AGE_MS = 15L * 60L * 1000L
        private const val LOCATION_SIGNIFICANT_DELTA_MS = 2L * 60L * 1000L
        private const val PHOTO_QR_AUTO_HIDE_MS = 4_500L
        private const val PHOTO_QR_SUPPRESS_MS = 6_000L
        private const val SCREEN_FLASH_PRE_CAPTURE_MS = 180L
        private const val SCREEN_FLASH_WATCHDOG_MS = 3_500L
        private const val SCREEN_FLASH_AUTO_LUX_THRESHOLD = 40f
    }
}
