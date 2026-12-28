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
import android.graphics.Bitmap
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
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import androidx.camera.camera2.interop.Camera2Interop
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
import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.animation.PathInterpolator
import kotlin.math.exp
import kotlin.math.ln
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

    private data class PhysicalLensEntry(
        val cameraId: String,
        val selector: CameraSelector,
        val equivalentRatio: Float,
        val exactRatio: Float,
        val nativeMinZoom: Float,
        val nativeMaxZoom: Float,
    )

    private data class FacingLensPlan(
        val logicalCameraId: String? = null,
        val logicalSelector: CameraSelector? = null,
        val mainPhysicalCameraId: String? = null,
        val mainPhysicalSelector: CameraSelector? = null,
        val discreteLenses: List<PhysicalLensEntry> = emptyList(),
    )

    private var currentLifecycleOwner: LifecycleOwner? = null
    private var currentPhysicalZoomRatios: List<Float> = emptyList()
    private var backLensPlan: FacingLensPlan = FacingLensPlan()
    private var frontLensPlan: FacingLensPlan = FacingLensPlan()
    private var isUsingDiscreteLenses: Boolean = false
    private var activeDiscreteLenses: List<PhysicalLensEntry> = emptyList()
    private var activeDiscreteLens: PhysicalLensEntry? = null
    private data class CachedCameraCaps(
        val nightSupported: Boolean,
        val portraitSupported: Boolean,
        val hdrSupported: Boolean,
        val is60FpsSupported: Boolean,
        val supportedVideoQualities: List<VideoQualityOption>,
    )

    private val cameraCapsCache = HashMap<String, CachedCameraCaps>()
    private var activeDiscreteCameraId: String? = null
    private var pendingDiscreteNativeZoom: Float? = null
    private var companionLensEntry: PhysicalLensEntry? = null
    private var concurrentPrewarmUnsupported: Boolean = false
    private var companionPreloadJob: Job? = null
    private var pendingCompanionTargetZoom: Float? = null
    private var visualHandoffJob: Job? = null
    private var pendingVisualCompanionTarget: Boolean? = null
    private var logicalCompanionActive: Boolean = false
    private var lastAppliedMainNativeZoom: Float = Float.NaN
    private var lastAppliedCompanionNativeZoom: Float = Float.NaN
    @Volatile
    private var actualMainNativeZoom: Float = 1.0f
    @Volatile
    private var actualCompanionNativeZoom: Float = 1.0f
    private var pendingMainZoomToSend: Float = Float.NaN
    private var lastSentMainZoomMs: Long = 0L
    private var mainZoomFlushJob: Job? = null
    private val mainSessionCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            val z = result.get(CaptureResult.CONTROL_ZOOM_RATIO)
            if (z != null && z.isFinite()) {
                actualMainNativeZoom = z
                if (pendingVisualCompanionTarget == true && z <= MAIN_HANDOFF_READY_ZOOM) {
                    scope.launch { completeVisualHandoffIfTarget(true) }
                }
            }
        }
    }
    private var lastUserZoomSetTimeMs: Long = 0L
    private var zoomAnimator: ValueAnimator? = null
    private var lastPresetCacheKey: Triple<Float, Float, List<Float>>? = null
    private var lastPresetCacheValue: List<ZoomPreset> = emptyList()
    private var pendingStartVideoAfterRebind: Boolean = false
    private val companionController: CompanionCameraController = CompanionCameraController(
        context = context,
        onFirstFrameReady = { readyCamId ->
            scope.launch {
                val lens = companionLensEntry
                val pendingZoom = pendingCompanionTargetZoom
                if (lens != null && lens.cameraId == readyCamId && pendingZoom != null) {
                    pendingCompanionTargetZoom = null
                    val nativeTarget = (pendingZoom / lens.exactRatio)
                        .coerceIn(lens.nativeMinZoom, lens.nativeMaxZoom)
                    companionController.setNativeZoom(nativeTarget)
                    companionController.setForegroundActive(true)
                    logicalCompanionActive = true
                    cancelVisualHandoff()
                    _uiState.update {
                        it.copy(
                            zoomRatio = pendingZoom,
                            isCompanionPreviewActive = true,
                        )
                    }
                }
            }
        },
        onReportedZoomRatio = { uwNativeZoom ->
            actualCompanionNativeZoom = uwNativeZoom
            val compLens = companionLensEntry
            if (pendingVisualCompanionTarget == false && compLens != null) {
                val virtualZ = uwNativeZoom * compLens.exactRatio
                if (virtualZ >= COMPANION_HANDOFF_READY_VIRTUAL_ZOOM) {
                    scope.launch { completeVisualHandoffIfTarget(false) }
                }
            }
        },
        onConcurrentUnavailable = { failedCamId ->
            scope.launch {
                Log.w(TAG, "Concurrent preload unavailable for cameraId=$failedCamId; falling back to sequential switch")
                concurrentPrewarmUnsupported = true
                val pendingZoom = pendingCompanionTargetZoom
                pendingCompanionTargetZoom = null
                cancelVisualHandoff()
                logicalCompanionActive = false
                if (_uiState.value.isCompanionPreviewActive) {
                    _uiState.update { it.copy(isCompanionPreviewActive = false) }
                }
                if (pendingZoom != null) {
                    setZoomRatio(pendingZoom)
                }
            }
        },
    )
    private var smoothRebindJob: Job? = null
    private var lensTransitionWatchdogJob: Job? = null
    private var lensTransitionToken: Long = 0L
    private var awaitingStreamResumeForToken: Long = 0L
    private var sawStreamIdleDuringTransition: Boolean = false
    private var observedStreamStateLiveData: LiveData<PreviewView.StreamState>? = null
    private val streamStateObserver = Observer<PreviewView.StreamState> { streamState ->
        val pendingToken = awaitingStreamResumeForToken
        if (pendingToken == 0L) return@Observer
        when (streamState) {
            PreviewView.StreamState.IDLE -> {
                sawStreamIdleDuringTransition = true
            }
            PreviewView.StreamState.STREAMING -> {
                if (sawStreamIdleDuringTransition && _uiState.value.isCameraReady) {
                    finishLensTransitionAfterFirstFrame(pendingToken)
                }
            }
        }
    }
    private var observedZoomLiveData: LiveData<ZoomState>? = null
    private fun computeDiscreteZoomWindow(
        activeLens: PhysicalLensEntry,
        lenses: List<PhysicalLensEntry>,
        nativeMin: Float,
        nativeMax: Float,
        lockToActiveLens: Boolean,
    ): Triple<Float, Float, List<Float>> {
        return if (lockToActiveLens) {
            val minZ = (activeLens.exactRatio * nativeMin).coerceAtLeast(0.1f)
            val maxZ = (activeLens.exactRatio * nativeMax).coerceAtLeast(minZ)
            val ratios = listOf(activeLens.exactRatio)
            Triple(minZ, maxZ, ratios)
        } else {
            val minZ = lenses.first().exactRatio
            val maxZ = lenses.maxOf { it.exactRatio * it.nativeMaxZoom }
                .coerceAtLeast(activeLens.exactRatio * nativeMax)
            Triple(minZ, maxZ, lenses.map { it.exactRatio })
        }
    }

    private fun refreshDiscreteZoomWindow(lockToActiveLens: Boolean) {
        if (!isUsingDiscreteLenses) return
        val activeLens = activeDiscreteLens ?: return
        val lenses = activeDiscreteLenses
        if (lenses.isEmpty()) return
        val zs = boundCamera?.cameraInfo?.zoomState?.value
        val nativeMin = zs?.minZoomRatio ?: activeLens.nativeMinZoom
        val nativeMax = zs?.maxZoomRatio ?: activeLens.nativeMaxZoom
        val nativeZoom = zs?.zoomRatio ?: 1f
        val (minZ, maxZ, ratios) = computeDiscreteZoomWindow(
            activeLens = activeLens,
            lenses = lenses,
            nativeMin = nativeMin,
            nativeMax = nativeMax,
            lockToActiveLens = lockToActiveLens,
        )
        val clamped = (nativeZoom * activeLens.equivalentRatio).coerceIn(minZ, maxZ)
        _uiState.update {
            it.copy(
                zoomRatio = clamped,
                minZoomRatio = minZ,
                maxZoomRatio = maxZ,
                zoomPresets = buildZoomPresets(minZ, maxZ, ratios),
            )
        }
    }

    private fun getCachedZoomPresets(minZ: Float, maxZ: Float, ratios: List<Float>): List<ZoomPreset> {
        val key = Triple(minZ, maxZ, ratios)
        if (lastPresetCacheKey == key && lastPresetCacheValue.isNotEmpty()) {
            return lastPresetCacheValue
        }
        val built = buildZoomPresets(minZ, maxZ, ratios)
        lastPresetCacheKey = key
        lastPresetCacheValue = built
        return built
    }

    private fun cancelZoomAnimation() {
        zoomAnimator?.let { anim ->
            if (anim.isRunning) anim.cancel()
        }
        zoomAnimator = null
    }

    private val zoomObserver = Observer<ZoomState> { zs ->
        val recentlyDrivenByUser = zoomAnimator?.isRunning == true ||
            (SystemClock.uptimeMillis() - lastUserZoomSetTimeMs) < 420L
        if (isUsingDiscreteLenses) {
            val activeLens = activeDiscreteLens
            val lenses = activeDiscreteLenses
            if (activeLens != null && lenses.isNotEmpty()) {
                if (logicalCompanionActive || _uiState.value.isCompanionPreviewActive || pendingCompanionTargetZoom != null) {
                    return@Observer
                }
                val lockToActive = _uiState.value.recordingState != RecordingState.IDLE || activeRecording != null
                val (virtualMin, virtualMax, ratios) = computeDiscreteZoomWindow(
                    activeLens = activeLens,
                    lenses = lenses,
                    nativeMin = zs.minZoomRatio,
                    nativeMax = zs.maxZoomRatio,
                    lockToActiveLens = lockToActive,
                )
                val presets = getCachedZoomPresets(virtualMin, virtualMax, ratios)
                val virtualZoom = (zs.zoomRatio * activeLens.exactRatio).coerceIn(virtualMin, virtualMax)
                _uiState.update { st ->
                    val nextZoom = if (recentlyDrivenByUser) st.zoomRatio else virtualZoom
                    if (st.zoomRatio == nextZoom &&
                        st.minZoomRatio == virtualMin &&
                        st.maxZoomRatio == virtualMax &&
                        st.zoomPresets === presets
                    ) {
                        st
                    } else {
                        st.copy(
                            zoomRatio = nextZoom,
                            minZoomRatio = virtualMin,
                            maxZoomRatio = virtualMax,
                            zoomPresets = presets,
                        )
                    }
                }
                return@Observer
            }
        }
        val presets = getCachedZoomPresets(zs.minZoomRatio, zs.maxZoomRatio, currentPhysicalZoomRatios)
        _uiState.update { st ->
            val nextZoom = if (recentlyDrivenByUser) st.zoomRatio else zs.zoomRatio
            if (st.zoomRatio == nextZoom &&
                st.minZoomRatio == zs.minZoomRatio &&
                st.maxZoomRatio == zs.maxZoomRatio &&
                st.zoomPresets === presets
            ) {
                st
            } else {
                st.copy(
                    zoomRatio = nextZoom,
                    minZoomRatio = zs.minZoomRatio,
                    maxZoomRatio = zs.maxZoomRatio,
                    zoomPresets = presets,
                )
            }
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
        observedStreamStateLiveData?.removeObserver(streamStateObserver)
        currentLifecycleOwner = lifecycleOwner
        currentPreviewView = previewView
        observedStreamStateLiveData = previewView.previewStreamState
        previewView.previewStreamState.observe(lifecycleOwner, streamStateObserver)
        scope.launch {
            ensureInitialized()
            if (currentPreviewView !== previewView || _uiState.value.pendingIntentCapture != null) {
                return@launch
            }
            rebindCamera()
            refreshGalleryThumbnail()
        }
    }

    fun detachPreviewIfCurrent(previewView: PreviewView) {
        if (currentPreviewView === previewView) {
            unbindPreview()
        }
    }

    fun unbindPreview() {
        cancelZoomAnimation()
        cancelVisualHandoff()
        clearLensTransitionImmediately()
        mainZoomFlushJob?.cancel()
        mainZoomFlushJob = null
        companionPreloadJob?.cancel()
        companionPreloadJob = null
        stopCompanionPreview(blocking = false)
        observedStreamStateLiveData?.removeObserver(streamStateObserver)
        observedStreamStateLiveData = null
        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        dismissScreenFlash()
        dismissPhotoQrHint(suppressSameCode = false)
        unregisterLightSensor()
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        cancelCountdown()
        previewUseCase?.surfaceProvider = null
        imageAnalysisUseCase?.clearAnalyzer()
        cameraProvider?.unbindAll()
        boundCamera = null
        previewUseCase = null
        imageCaptureUseCase = null
        videoCaptureUseCase = null
        imageAnalysisUseCase = null
        currentLifecycleOwner = null
        currentPreviewView = null
        _uiState.update {
            it.copy(
                isCameraReady = false,
                isSwitchingLens = false,
                isAeAfLocked = false,
            )
        }
    }

    fun attachCompanionTextureView(textureView: TextureView) {
        companionController.attachTextureView(textureView)
    }

    private fun cancelVisualHandoff() {
        visualHandoffJob?.cancel()
        visualHandoffJob = null
        pendingVisualCompanionTarget = null
        companionController.setReportZoomResults(false)
    }

    private fun completeVisualHandoffIfTarget(showCompanion: Boolean) {
        if (pendingVisualCompanionTarget != showCompanion) return
        visualHandoffJob?.cancel()
        visualHandoffJob = null
        pendingVisualCompanionTarget = null
        companionController.setReportZoomResults(false)
        _uiState.update {
            if (it.isCompanionPreviewActive == showCompanion) it
            else it.copy(isCompanionPreviewActive = showCompanion)
        }
    }

    /**
     * Gates the visual layer crossfade on the outgoing camera's REAL CaptureResult.CONTROL_ZOOM_RATIO
     * reaching the ~1.0x boundary (with a short safety timeout fallback).
     */
    private fun scheduleVisualCompanionState(showCompanion: Boolean, immediate: Boolean = false) {
        logicalCompanionActive = showCompanion
        if (immediate) {
            cancelVisualHandoff()
            if (_uiState.value.isCompanionPreviewActive != showCompanion) {
                _uiState.update { it.copy(isCompanionPreviewActive = showCompanion) }
            }
            return
        }
        if (_uiState.value.isCompanionPreviewActive == showCompanion) {
            cancelVisualHandoff()
            return
        }
        if (pendingVisualCompanionTarget == showCompanion && visualHandoffJob?.isActive == true) {
            return
        }
        visualHandoffJob?.cancel()
        pendingVisualCompanionTarget = showCompanion
        companionController.setReportZoomResults(!showCompanion)

        val compLens = companionLensEntry
        val alreadyAtBoundary = if (showCompanion) {
            actualMainNativeZoom <= MAIN_HANDOFF_READY_ZOOM
        } else {
            val reportedUw = companionController.getLastReportedNativeZoom()
            !reportedUw.isNaN() &&
                ((compLens?.exactRatio ?: 0.664f) * reportedUw) >= COMPANION_HANDOFF_READY_VIRTUAL_ZOOM
        }

        visualHandoffJob = scope.launch {
            if (alreadyAtBoundary) {
                delay(COMPANION_HANDOFF_NEAR_BOUNDARY_DELAY_MS)
                completeVisualHandoffIfTarget(showCompanion)
            } else {
                delay(COMPANION_HANDOFF_WATCHDOG_MS)
                completeVisualHandoffIfTarget(showCompanion)
            }
        }
    }

    /**
     * Coalesces 120Hz CameraX setZoomRatio calls strictly by ~30fps frame cadence (28ms) without
     * blocking on CameraX's ListenableFuture (which waits ~150-200ms for CaptureResult completion).
     * Keeps CameraX's executor queue completely empty while streaming smooth 30fps zoom updates.
     */
    private fun submitMainNativeZoom(camera: Camera, targetNative: Float, force: Boolean = false) {
        if (!force && !lastAppliedMainNativeZoom.isNaN() &&
            abs(lastAppliedMainNativeZoom - targetNative) < 0.001f
        ) {
            return
        }
        lastAppliedMainNativeZoom = targetNative
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastSentMainZoomMs
        if (!force && elapsed < MAIN_ZOOM_MIN_INTERVAL_MS) {
            pendingMainZoomToSend = targetNative
            if (mainZoomFlushJob?.isActive != true) {
                val waitMs = (MAIN_ZOOM_MIN_INTERVAL_MS - elapsed).coerceAtLeast(1L)
                mainZoomFlushJob = scope.launch {
                    delay(waitMs)
                    val next = pendingMainZoomToSend
                    val cam = boundCamera
                    if (!next.isNaN() && cam === camera) {
                        pendingMainZoomToSend = Float.NaN
                        lastSentMainZoomMs = SystemClock.uptimeMillis()
                        cam.cameraControl.setZoomRatio(next)
                    }
                }
            }
            return
        }
        pendingMainZoomToSend = Float.NaN
        mainZoomFlushJob?.cancel()
        lastSentMainZoomMs = now
        camera.cameraControl.setZoomRatio(targetNative)
    }

    private fun stopCompanionPreview(blocking: Boolean = false) {
        cancelVisualHandoff()
        logicalCompanionActive = false
        companionPreloadJob?.cancel()
        companionPreloadJob = null
        pendingCompanionTargetZoom = null
        companionLensEntry = null
        lastAppliedCompanionNativeZoom = Float.NaN
        if (_uiState.value.isCompanionPreviewActive) {
            _uiState.update { it.copy(isCompanionPreviewActive = false) }
        }
        if (blocking) {
            companionController.stopBlocking()
        } else {
            companionController.stop()
        }
    }

    private fun scheduleCompanionPreload(
        uwLens: PhysicalLensEntry,
        aspectRatio: AspectRatioOption,
        delayMs: Long = 120L,
    ) {
        if (concurrentPrewarmUnsupported) return
        companionLensEntry = uwLens
        companionPreloadJob?.cancel()
        companionPreloadJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            val st = _uiState.value
            if (concurrentPrewarmUnsupported ||
                st.isFrontCamera ||
                st.pendingIntentCapture != null ||
                st.recordingState != RecordingState.IDLE ||
                activeRecording != null ||
                (st.mode != CameraMode.PHOTO && st.mode != CameraMode.VIDEO)
            ) {
                return@launch
            }
            val effectiveAspect = if (st.mode == CameraMode.VIDEO) AspectRatioOption.RATIO_16_9 else aspectRatio
            // Pre-park companion ultrawide at exact 1.0x equivalent FOV so the very first downward
            // crossing from 1.0x displays an already FOV-matched 30fps frame with zero jump.
            val initialUwZoom = if (st.isCompanionPreviewActive) {
                (st.zoomRatio / uwLens.exactRatio).coerceIn(uwLens.nativeMinZoom, uwLens.nativeMaxZoom)
            } else {
                (1.0f / uwLens.exactRatio).coerceIn(uwLens.nativeMinZoom, uwLens.nativeMaxZoom)
            }
            lastAppliedCompanionNativeZoom = initialUwZoom
            companionController.startPreload(
                cameraId = uwLens.cameraId,
                aspectRatio = effectiveAspect,
                initialZoom = initialUwZoom,
                foreground = st.isCompanionPreviewActive,
            )
        }
    }

    private fun captureTransitionBitmap(previewView: PreviewView): Bitmap? {
        return runCatching {
            val raw = previewView.bitmap ?: return null
            if (raw.width <= 0 || raw.height <= 0) {
                raw.recycle()
                return null
            }
            val targetW = (raw.width / 3).coerceIn(160, 420)
            val targetH = (raw.height * targetW / raw.width).coerceAtLeast(160)
            val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
            if (scaled !== raw) {
                raw.recycle()
            }
            scaled
        }.getOrNull()
    }

    private fun finishLensTransitionAfterFirstFrame(token: Long) {
        if (awaitingStreamResumeForToken != token) return
        awaitingStreamResumeForToken = 0L
        sawStreamIdleDuringTransition = false
        lensTransitionWatchdogJob?.cancel()
        lensTransitionWatchdogJob = null
        scope.launch {
            // Give SurfaceView one vsync to composite the first new camera frame underneath
            delay(24L)
            if (lensTransitionToken == token) {
                _uiState.update {
                    it.copy(
                        isSwitchingLens = false,
                        lensTransitionSnapshot = null,
                    )
                }
            }
        }
    }

    private fun clearLensTransitionImmediately() {
        smoothRebindJob?.cancel()
        smoothRebindJob = null
        lensTransitionWatchdogJob?.cancel()
        lensTransitionWatchdogJob = null
        awaitingStreamResumeForToken = 0L
        sawStreamIdleDuringTransition = false
        if (_uiState.value.isSwitchingLens || _uiState.value.lensTransitionSnapshot != null) {
            _uiState.update {
                it.copy(
                    isSwitchingLens = false,
                    lensTransitionSnapshot = null,
                )
            }
        }
    }

    private fun requestSmoothRebind(isZoomingOut: Boolean, keepZoomUiResponsive: Boolean = true) {
        val previewView = currentPreviewView
        if (previewView == null || cameraProvider == null || currentLifecycleOwner == null) {
            rebindCamera()
            return
        }
        val token = ++lensTransitionToken
        smoothRebindJob?.cancel()
        lensTransitionWatchdogJob?.cancel()
        awaitingStreamResumeForToken = token
        sawStreamIdleDuringTransition = false

        // Reuse existing snapshot if already mid-transition during rapid taps
        val snapshotBitmap = _uiState.value.lensTransitionSnapshot?.bitmap ?: captureTransitionBitmap(previewView)
        if (snapshotBitmap != null) {
            _uiState.update {
                it.copy(
                    isSwitchingLens = true,
                    lensTransitionSnapshot = LensTransitionSnapshot(
                        bitmap = snapshotBitmap,
                        isZoomingOut = isZoomingOut,
                        token = token,
                    ),
                )
            }
        } else {
            _uiState.update { it.copy(isSwitchingLens = true) }
        }

        // Wait one UI frame so the blurred freeze overlay is composited on screen before unbindAll()
        smoothRebindJob = scope.launch {
            delay(16L)
            if (lensTransitionToken != token) return@launch
            rebindCamera(isLensSwitch = true)
            if (lensTransitionToken != token) return@launch

            // Fallback watchdog in case StreamState does not cycle through IDLE on some HALs
            lensTransitionWatchdogJob = scope.launch {
                val waitMs = if (sawStreamIdleDuringTransition) 520L else 260L
                delay(waitMs)
                if (awaitingStreamResumeForToken == token) {
                    finishLensTransitionAfterFirstFrame(token)
                }
            }
            if (sawStreamIdleDuringTransition &&
                previewView.previewStreamState.value == PreviewView.StreamState.STREAMING
            ) {
                finishLensTransitionAfterFirstFrame(token)
            }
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
        activeDiscreteCameraId = null
        pendingDiscreteNativeZoom = null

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
            cameraCapsCache.clear()
            refreshExtensionCapabilities(provider, mgr)
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun selectorForCameraId(cameraId: String, lensFacing: Int? = null): CameraSelector {
        val builder = CameraSelector.Builder()
        if (lensFacing != null) {
            builder.requireLensFacing(lensFacing)
        }
        return builder.addCameraFilter { infos ->
            val matched = infos.filter { info ->
                runCatching { Camera2CameraInfo.from(info).cameraId == cameraId }.getOrDefault(false)
            }
            matched.ifEmpty { infos.take(1) }
        }.build()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildFacingLensPlan(provider: ProcessCameraProvider, lensFacing: Int): FacingLensPlan {
        data class CameraCandidate(
            val cameraId: String,
            val info: CameraInfo,
            val isLogical: Boolean,
            val minZoom: Float,
            val maxZoom: Float,
            val fovFactor: Float?,
            val pixelCount: Long,
            val physicalCount: Int,
            val hasFlash: Boolean,
            val isAutofocus: Boolean,
        )

        val candidates = provider.availableCameraInfos.mapNotNull { info ->
            if (info.lensFacing != lensFacing) return@mapNotNull null
            val cam2 = runCatching { Camera2CameraInfo.from(info) }.getOrNull() ?: return@mapNotNull null
            val camId = cam2.cameraId
            val caps = runCatching {
                cam2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            }.getOrNull()
            if (caps != null) {
                val backwardCompat = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
                val isMonochrome = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME)
                val isDepthOnly = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT) && !backwardCompat
                if (!backwardCompat || isMonochrome || isDepthOnly) return@mapNotNull null
            }

            val isLogicalCap = caps?.contains(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
            ) == true
            val physCount = runCatching { info.physicalCameraInfos.size }.getOrDefault(0)
            val isLogical = isLogicalCap || physCount > 1

            val zoomRange = runCatching {
                cam2.getCameraCharacteristic(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            }.getOrNull()
            val zs = info.zoomState.value
            val minZoom = (zoomRange?.lower ?: zs?.minZoomRatio ?: 1f)
                .takeIf { it.isFinite() && it > 0.05f } ?: 1f
            val maxZoom = (zoomRange?.upper ?: zs?.maxZoomRatio ?: 1f)
                .takeIf { it.isFinite() && it >= minZoom } ?: minZoom

            val focal = runCatching {
                cam2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.firstOrNull()
            }.getOrNull()?.takeIf { it.isFinite() && it > 0f }
            val sensorW = runCatching {
                cam2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width
            }.getOrNull()?.takeIf { it.isFinite() && it > 0f }
            val fovFactor = if (focal != null && sensorW != null) focal / sensorW else null

            val pixelSize = runCatching {
                cam2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            }.getOrNull()
            val pixelCount = if (pixelSize != null) {
                pixelSize.width.toLong() * pixelSize.height.toLong()
            } else {
                0L
            }
            val minFocusDist = runCatching {
                cam2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
            }.getOrNull() ?: 0f

            CameraCandidate(
                cameraId = camId,
                info = info,
                isLogical = isLogical,
                minZoom = minZoom,
                maxZoom = maxZoom,
                fovFactor = fovFactor,
                pixelCount = pixelCount,
                physicalCount = physCount,
                hasFlash = info.hasFlashUnit(),
                isAutofocus = minFocusDist > 0f,
            )
        }

        if (candidates.isEmpty()) return FacingLensPlan()

        val defaultCam = candidates.first()
        val mainPhysical = if (!defaultCam.isLogical) {
            defaultCam
        } else {
            candidates.firstOrNull { !it.isLogical && it.fovFactor != null && defaultCam.fovFactor != null && abs(it.fovFactor - defaultCam.fovFactor) < 0.1f }
                ?: candidates.firstOrNull { !it.isLogical }
                ?: defaultCam
        }

        // Only trust a logical multi-camera when it is the primary default camera (e.g. camera "0"
        // on Pixel/standard AOSP multi-cam HALs). Vendor auxiliary logical IDs (such as QTI/OEM SAT
        // combo cameras at ID >= 2) often require proprietary session parameters and crash standard
        // Camera2/CameraX sessions; on those devices we switch between discrete physical lenses instead.
        val bestLogical = defaultCam.takeIf { it.isLogical && it.minZoom < 0.95f }

        // Build discrete physical lenses list for devices without a wide logical camera (or fallback)
        val baseFov = mainPhysical.fovFactor
        val minAcceptablePixels = if (mainPhysical.pixelCount >= 4_000_000L) {
            4_000_000L
        } else {
            (mainPhysical.pixelCount / 4L).coerceAtLeast(1_000_000L)
        }
        val discreteCandidates = mutableListOf<Pair<PhysicalLensEntry, Long>>()
        discreteCandidates.add(
            PhysicalLensEntry(
                cameraId = mainPhysical.cameraId,
                selector = selectorForCameraId(mainPhysical.cameraId, lensFacing),
                equivalentRatio = 1.0f,
                exactRatio = 1.0f,
                nativeMinZoom = mainPhysical.minZoom.coerceAtLeast(0.1f),
                nativeMaxZoom = mainPhysical.maxZoom.coerceAtLeast(1.0f),
            ) to mainPhysical.pixelCount
        )

        if (baseFov != null && baseFov > 0f) {
            for (cand in candidates) {
                if (cand.cameraId == mainPhysical.cameraId || cand.isLogical) continue
                val fov = cand.fovFactor ?: continue
                if (cand.pixelCount > 0L && cand.pixelCount < minAcceptablePixels) continue
                val rawRatio = fov / baseFov
                if (!rawRatio.isFinite()) continue
                val isUltrawide = rawRatio in 0.25f..0.85f
                val isTelephoto = rawRatio in 1.65f..15.0f
                if (!isUltrawide && !isTelephoto) continue
                val roundedRatio = ((rawRatio * 10f).roundToInt() / 10f).coerceIn(0.3f, 15.0f)
                discreteCandidates.add(
                    PhysicalLensEntry(
                        cameraId = cand.cameraId,
                        selector = selectorForCameraId(cand.cameraId, lensFacing),
                        equivalentRatio = roundedRatio,
                        exactRatio = rawRatio.coerceIn(0.25f, 15.0f),
                        nativeMinZoom = cand.minZoom.coerceAtLeast(0.1f),
                        nativeMaxZoom = cand.maxZoom.coerceAtLeast(1.0f),
                    ) to cand.pixelCount
                )
            }
        }

        // Deduplicate discrete lenses with very similar focal ratios, keeping higher resolution
        val dedupedDiscrete = mutableListOf<Pair<PhysicalLensEntry, Long>>()
        for (pair in discreteCandidates.sortedWith(compareBy<Pair<PhysicalLensEntry, Long>> { it.first.equivalentRatio }.thenByDescending { it.second })) {
            val existingIdx = dedupedDiscrete.indexOfFirst { abs(it.first.equivalentRatio - pair.first.equivalentRatio) < 0.18f }
            if (existingIdx < 0) {
                dedupedDiscrete.add(pair)
            } else if (pair.first.cameraId == mainPhysical.cameraId ||
                (dedupedDiscrete[existingIdx].first.cameraId != mainPhysical.cameraId && pair.second > dedupedDiscrete[existingIdx].second)
            ) {
                dedupedDiscrete[existingIdx] = pair
            }
        }

        val finalDiscrete = dedupedDiscrete.map { it.first }.sortedBy { it.equivalentRatio }
        Log.d(
            TAG,
            "LensPlan facing=$lensFacing logical=${bestLogical?.cameraId} " +
                "logicalRange=${bestLogical?.let { "${it.minZoom}..${it.maxZoom}" }} " +
                "mainPhys=${mainPhysical.cameraId} " +
                "discrete=${finalDiscrete.joinToString { "${it.cameraId}@${it.equivalentRatio}x" }}"
        )

        return FacingLensPlan(
            logicalCameraId = bestLogical?.cameraId,
            logicalSelector = bestLogical?.let { selectorForCameraId(it.cameraId, lensFacing) },
            mainPhysicalCameraId = mainPhysical.cameraId,
            mainPhysicalSelector = selectorForCameraId(mainPhysical.cameraId, lensFacing),
            discreteLenses = finalDiscrete,
        )
    }

    private fun activePlanFor(state: CameraUiState): FacingLensPlan {
        return when {
            state.isFrontCamera && state.hasFrontCamera -> frontLensPlan
            !state.isFrontCamera && state.hasBackCamera -> backLensPlan
            state.hasBackCamera -> backLensPlan
            state.hasFrontCamera -> frontLensPlan
            else -> FacingLensPlan()
        }
    }

    private fun resolveBaseSelector(
        provider: ProcessCameraProvider,
        state: CameraUiState,
        preferDiscreteCameraId: String? = null,
    ): CameraSelector {
        val plan = activePlanFor(state)
        if (state.mode == CameraMode.QR) {
            return plan.mainPhysicalSelector
                ?: plan.logicalSelector
                ?: CameraSelector.DEFAULT_BACK_CAMERA
        }
        if (preferDiscreteCameraId != null) {
            val matched = plan.discreteLenses.firstOrNull { it.cameraId == preferDiscreteCameraId }
            if (matched != null) return matched.selector
        }
        if (plan.logicalSelector != null) {
            return plan.logicalSelector
        }
        if (plan.discreteLenses.size > 1) {
            val chosen = plan.discreteLenses.firstOrNull { it.cameraId == activeDiscreteCameraId }
                ?: plan.discreteLenses.firstOrNull { abs(it.equivalentRatio - 1.0f) < 0.05f }
                ?: plan.discreteLenses.first()
            return chosen.selector
        }
        return when {
            plan.mainPhysicalSelector != null -> plan.mainPhysicalSelector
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
        backLensPlan = if (hasBack) buildFacingLensPlan(provider, CameraSelector.LENS_FACING_BACK) else FacingLensPlan()
        frontLensPlan = if (hasFront) buildFacingLensPlan(provider, CameraSelector.LENS_FACING_FRONT) else FacingLensPlan()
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
        @Suppress("OPT_IN_USAGE")
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(mainSessionCaptureCallback)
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
    private fun rebindCamera(isLensSwitch: Boolean = false) {
        cancelZoomAnimation()
        cancelVisualHandoff()
        logicalCompanionActive = false
        lastAppliedMainNativeZoom = Float.NaN
        actualMainNativeZoom = 1.0f
        pendingMainZoomToSend = Float.NaN
        mainZoomFlushJob?.cancel()
        mainZoomFlushJob = null
        if (_uiState.value.pendingIntentCapture != null) return
        val provider = cameraProvider ?: return
        val lifecycleOwner = currentLifecycleOwner ?: return
        val previewView = currentPreviewView ?: return

        if (!isLensSwitch) {
            clearLensTransitionImmediately()
        }
        val stateBeforeStop = _uiState.value
        val planBeforeStop = activePlanFor(stateBeforeStop)
        val mainId = planBeforeStop.mainPhysicalCameraId
        val targetDiscreteId = activeDiscreteCameraId ?: mainId
        val keepCompanionAlive = !concurrentPrewarmUnsupported &&
            !stateBeforeStop.isFrontCamera &&
            (stateBeforeStop.mode == CameraMode.PHOTO || stateBeforeStop.mode == CameraMode.VIDEO) &&
            targetDiscreteId == mainId &&
            companionLensEntry != null &&
            companionController.isOpenOrOpeningFor(companionLensEntry!!.cameraId)
        if (!keepCompanionAlive) {
            stopCompanionPreview(blocking = true)
        }

        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        dismissScreenFlash()
        dismissPhotoQrHint(suppressSameCode = false)
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        previewUseCase?.surfaceProvider = null
        imageAnalysisUseCase?.clearAnalyzer()
        boundCamera = null
        previewUseCase = null
        imageCaptureUseCase = null
        videoCaptureUseCase = null
        imageAnalysisUseCase = null
        _uiState.update {
            it.copy(
                isCameraReady = false,
                isSwitchingLens = isLensSwitch,
                isAeAfLocked = false,
            )
        }

        val state = _uiState.value
        val plan = activePlanFor(state)
        val wantsDiscrete = state.mode != CameraMode.QR &&
            plan.logicalSelector == null &&
            plan.discreteLenses.size > 1
        val baseSelector = resolveBaseSelector(
            provider,
            state,
            preferDiscreteCameraId = if (wantsDiscrete) activeDiscreteCameraId else null,
        )
        val fallbackPhysicalSelector = plan.mainPhysicalSelector

        val targetCamId = runCatching {
            baseSelector.filter(provider.availableCameraInfos).firstOrNull()?.let {
                Camera2CameraInfo.from(it).cameraId
            }
        }.getOrNull()
        val cachedBeforeBind = targetCamId?.let { cameraCapsCache[it] }
        val extMgr = extensionsManager
        val nightSupported = cachedBeforeBind?.nightSupported ?: runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) == true
        }.getOrDefault(false)
        val portraitSupported = cachedBeforeBind?.portraitSupported ?: runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH) == true
        }.getOrDefault(false)
        val hdrSupported = cachedBeforeBind?.hdrSupported ?: runCatching {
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
            if (fallbackPhysicalSelector != null && fallbackPhysicalSelector != baseSelector) {
                add(Triple(fallbackPhysicalSelector, fallbackMode, true))
                add(Triple(fallbackPhysicalSelector, fallbackMode, false))
            }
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
            clearLensTransitionImmediately()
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
        val boundCamId = runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull()
        Log.d(TAG, "Bound camera id=$boundCamId mode=$effectiveMode ext=$activeExtLabel")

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
        val nativeMinZoom = zoomState?.minZoomRatio ?: 1f
        val nativeMaxZoom = zoomState?.maxZoomRatio ?: 1f
        val nativeZoom = zoomState?.zoomRatio ?: 1f

        val matchedDiscrete = if (effectiveMode != CameraMode.QR &&
            plan.discreteLenses.size > 1 &&
            nativeMinZoom >= 0.95f &&
            boundCamId != null
        ) {
            plan.discreteLenses.firstOrNull { it.cameraId == boundCamId }
        } else {
            null
        }

        val initialZoomRatio: Float
        val minZoom: Float
        val maxZoom: Float
        if (matchedDiscrete != null) {
            isUsingDiscreteLenses = true
            activeDiscreteLenses = plan.discreteLenses
            activeDiscreteLens = matchedDiscrete
            activeDiscreteCameraId = matchedDiscrete.cameraId
            val targetNative = pendingDiscreteNativeZoom?.coerceIn(nativeMinZoom, nativeMaxZoom)
            pendingDiscreteNativeZoom = null
            if (targetNative != null && abs(targetNative - nativeZoom) > 0.01f) {
                camera.cameraControl.setZoomRatio(targetNative)
            }
            val effectiveNative = targetNative ?: nativeZoom
            minZoom = plan.discreteLenses.first().exactRatio
            maxZoom = plan.discreteLenses.maxOf { it.exactRatio * it.nativeMaxZoom }
                .coerceAtLeast(matchedDiscrete.exactRatio * nativeMaxZoom)
            initialZoomRatio = (effectiveNative * matchedDiscrete.exactRatio).coerceIn(minZoom, maxZoom)
            currentPhysicalZoomRatios = plan.discreteLenses.map { it.exactRatio }
        } else {
            isUsingDiscreteLenses = false
            activeDiscreteLenses = emptyList()
            activeDiscreteLens = null
            pendingDiscreteNativeZoom = null
            minZoom = nativeMinZoom
            maxZoom = nativeMaxZoom
            initialZoomRatio = nativeZoom
            currentPhysicalZoomRatios = detectPhysicalZoomRatios(info)
        }
        val presets = buildZoomPresets(minZoom, maxZoom, currentPhysicalZoomRatios)
        val cachedAfterBind = boundCamId?.let { cameraCapsCache[it] }
        val is60FpsSupported = cachedAfterBind?.is60FpsSupported ?: supports60Fps(info)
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

        val supportedQualities = cachedAfterBind?.supportedVideoQualities ?: run {
            val rawSupportedQualities = runCatching {
                Recorder.getVideoCapabilities(info).getSupportedQualities(DynamicRange.SDR)
            }.getOrNull().orEmpty()
            VideoQualityOption.entries.filter { opt ->
                rawSupportedQualities.contains(opt.cameraQuality)
            }.ifEmpty { listOf(VideoQualityOption.HD, VideoQualityOption.FHD) }
        }
        if (boundCamId != null && cachedAfterBind == null) {
            cameraCapsCache[boundCamId] = CachedCameraCaps(
                nightSupported = nightSupported,
                portraitSupported = portraitSupported,
                hdrSupported = hdrSupported,
                is60FpsSupported = is60FpsSupported,
                supportedVideoQualities = supportedQualities,
            )
        }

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
                zoomRatio = initialZoomRatio,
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

        // Preload ultrawide companion camera in background for 0ms continuous zoom handoff
        val uwCandidate = if (isUsingDiscreteLenses &&
            !state.isFrontCamera &&
            (effectiveMode == CameraMode.PHOTO || effectiveMode == CameraMode.VIDEO) &&
            boundCamId == plan.mainPhysicalCameraId &&
            !pendingStartVideoAfterRebind
        ) {
            plan.discreteLenses.firstOrNull { it.cameraId != boundCamId && it.exactRatio < 0.95f }
        } else {
            null
        }
        if (uwCandidate != null && !concurrentPrewarmUnsupported) {
            scheduleCompanionPreload(
                uwLens = uwCandidate,
                aspectRatio = state.aspectRatio,
                delayMs = if (companionController.isReadyFor(uwCandidate.cameraId)) 0L else 120L,
            )
        } else if (uwCandidate == null) {
            stopCompanionPreview(blocking = false)
        }

        if (pendingStartVideoAfterRebind && effectiveMode == CameraMode.VIDEO) {
            pendingStartVideoAfterRebind = false
            scope.launch {
                delay(40L)
                if (_uiState.value.mode == CameraMode.VIDEO && activeRecording == null) {
                    startVideoRecording()
                }
            }
        }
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
            val useMinBound = abs(opticalUw - safeMin) < 0.16f
            val targetRatio = if (useMinBound) {
                safeMin
            } else {
                ((opticalUw * 10f).roundToInt() / 10f).coerceIn(safeMin, 0.88f)
            }
            candidates.add(ZoomPreset(targetRatio, formatZoomPresetLabel(targetRatio)))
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

        activeDiscreteCameraId = null
        pendingDiscreteNativeZoom = null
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

        activeDiscreteCameraId = null
        pendingDiscreteNativeZoom = null
        _uiState.update {
            it.copy(
                isFrontCamera = nextFront,
                flashOption = nextFlash,
                isAeAfLocked = false,
                exposureIndex = 0,
            )
        }
        requestSmoothRebind(isZoomingOut = false)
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
            if (state.isCompanionPreviewActive) {
                companionController.setTorchEnabled(next == FlashOption.TORCH)
            } else {
                boundCamera?.cameraControl?.enableTorch(next == FlashOption.TORCH)
            }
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
            val wasCompanion = _uiState.value.isCompanionPreviewActive
            val savedZoom = _uiState.value.zoomRatio
            stopCompanionPreview(blocking = true)
            rebindCamera()
            if (wasCompanion) {
                pendingCompanionTargetZoom = savedZoom
            }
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

    /**
     * Smoothly animates zoom to a preset target (e.g. tapping 0.7x / 1x / 2x / 5x) in logarithmic
     * zoom space, matching OPPO Camera's ZoomAnimatorUtil curve while cancelling immediately if
     * the user starts dragging or pinching.
     */
    fun animateZoomTo(targetRatio: Float) {
        if (!targetRatio.isFinite()) return
        val state = _uiState.value
        if (state.maxZoomRatio <= state.minZoomRatio) return
        val clampedTarget = targetRatio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        val startRatio = state.zoomRatio.coerceIn(state.minZoomRatio, state.maxZoomRatio)

        // If we are on single-lens fallback and crossing a lens boundary, switch directly without
        // stepping through rebinds mid-animation.
        val compLens = companionLensEntry
        val hasDualStream = compLens != null &&
            !concurrentPrewarmUnsupported &&
            companionController.isReadyFor(compLens.cameraId) &&
            state.recordingState == RecordingState.IDLE &&
            activeRecording == null
        if (isUsingDiscreteLenses && !hasDualStream) {
            val curLens = activeDiscreteLens
            if (curLens != null && (clampedTarget < curLens.exactRatio - 0.05f)) {
                setZoomRatio(clampedTarget)
                return
            }
        }

        if (abs(clampedTarget - startRatio) < 0.015f) {
            setZoomRatio(clampedTarget)
            return
        }

        cancelZoomAnimation()
        val lnStart = ln(startRatio.coerceAtLeast(0.1f).toDouble())
        val lnEnd = ln(clampedTarget.coerceAtLeast(0.1f).toDouble())
        val logDist = abs(lnEnd - lnStart)
        val crossesToMain = hasDualStream && startRatio < 0.995f && clampedTarget >= 0.995f

        // Pre-enable live CaptureResult tracking on the companion camera at t=0 when zooming up
        // across 1.0x so fresh HAL feedback is already flowing when the curve crosses 1.0x.
        if (crossesToMain) {
            companionController.setReportZoomResults(true)
        }

        // Single continuous logarithmic S-curve with zero pause at 1.0x:
        // At t_cross, the incoming camera immediately continues along the SAME curve while the
        // visual layer handoff waits for the outgoing camera's real CaptureResult to reach ~1.0x.
        // Because both HAL pipelines share ~2-frame latency, the incoming camera's post-1.0x frames
        // arrive on screen right as the outgoing camera finishes displaying 1.0x — continuous flow!
        val animDurationMs = (230L + (logDist * 85.0).toLong()).coerceIn(250L, 400L)
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = animDurationMs
            interpolator = ZOOM_PRESET_INTERPOLATOR
            addUpdateListener { va ->
                val frac = (va.animatedValue as Float).toDouble()
                val z = if (frac >= 0.999) clampedTarget else exp(lnStart + (lnEnd - lnStart) * frac).toFloat()
                applyZoomRatioInternal(z, fromAnimator = true)
            }
        }
        zoomAnimator = anim
        anim.start()
    }

    fun setZoomRatio(ratio: Float) {
        cancelZoomAnimation()
        applyZoomRatioInternal(ratio, fromAnimator = false)
    }

    private fun applyZoomRatioInternal(ratio: Float, fromAnimator: Boolean) {
        if (!ratio.isFinite()) return
        val camera = boundCamera ?: return
        val state = _uiState.value
        if (state.maxZoomRatio <= state.minZoomRatio) return
        val clamped = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        lastUserZoomSetTimeMs = SystemClock.uptimeMillis()

        if (isUsingDiscreteLenses) {
            val lenses = activeDiscreteLenses
            val currentLens = activeDiscreteLens
            if (lenses.size > 1 && currentLens != null) {
                // Fast-path: 0ms concurrent dual-stream handoff between main (1.0x+) and preloaded ultrawide (< 1.0x)
                val compLens = companionLensEntry
                val canUseCompanion = compLens != null &&
                    !concurrentPrewarmUnsupported &&
                    state.recordingState == RecordingState.IDLE &&
                    activeRecording == null &&
                    currentLens.exactRatio >= 0.95f &&
                    compLens.exactRatio < 0.95f &&
                    (state.mode == CameraMode.PHOTO || state.mode == CameraMode.VIDEO)
                if (canUseCompanion && compLens != null) {
                    val wantsUltrawide = clamped < 0.995f
                    if (wantsUltrawide) {
                        val uwNative = (clamped / compLens.exactRatio)
                            .coerceIn(compLens.nativeMinZoom, compLens.nativeMaxZoom)
                        val effectiveVirtual = (uwNative * compLens.exactRatio)
                            .coerceIn(state.minZoomRatio, 0.994f)
                        if (lastAppliedCompanionNativeZoom.isNaN() ||
                            abs(lastAppliedCompanionNativeZoom - uwNative) >= 0.001f
                        ) {
                            lastAppliedCompanionNativeZoom = uwNative
                            companionController.setNativeZoom(uwNative)
                        }
                        if (companionController.isReadyFor(compLens.cameraId)) {
                            pendingCompanionTargetZoom = null
                            companionController.setForegroundActive(true)
                            // Edge-triggered: park primary camera at 1.0x ONCE via coalesced dispatch
                            val needsBoundaryFlush = lastAppliedMainNativeZoom.isNaN() ||
                                abs(lastAppliedMainNativeZoom - currentLens.nativeMinZoom) >= 0.001f
                            if (needsBoundaryFlush) {
                                submitMainNativeZoom(camera, currentLens.nativeMinZoom, force = true)
                            }
                            _uiState.update { it.copy(zoomRatio = effectiveVirtual) }
                            scheduleVisualCompanionState(showCompanion = true, immediate = false)
                            return
                        } else {
                            // Companion still warming up in the first ~150ms after cold start
                            pendingCompanionTargetZoom = effectiveVirtual
                            if (!companionController.isOpenOrOpeningFor(compLens.cameraId)) {
                                scheduleCompanionPreload(
                                    uwLens = compLens,
                                    aspectRatio = state.aspectRatio,
                                    delayMs = 0L,
                                )
                            }
                            companionController.setForegroundActive(true)
                            _uiState.update { it.copy(zoomRatio = effectiveVirtual) }
                            return
                        }
                    } else {
                        // Zooming >= 1.0x: instant 0ms switch back to primary camera stream
                        pendingCompanionTargetZoom = null
                        val mainNative = (clamped / currentLens.exactRatio)
                            .coerceIn(currentLens.nativeMinZoom, currentLens.nativeMaxZoom)
                        val effectiveVirtual = (mainNative * currentLens.exactRatio)
                            .coerceIn(1.0f, state.maxZoomRatio)
                        submitMainNativeZoom(camera, mainNative)
                        // Edge-triggered: park companion at exact 1.0x FOV boundary ONCE (not 120Hz!)
                        val boundaryUwZoom = (1.0f / compLens.exactRatio)
                            .coerceIn(compLens.nativeMinZoom, compLens.nativeMaxZoom)
                        if (lastAppliedCompanionNativeZoom.isNaN() ||
                            abs(lastAppliedCompanionNativeZoom - boundaryUwZoom) >= 0.002f
                        ) {
                            lastAppliedCompanionNativeZoom = boundaryUwZoom
                            companionController.setNativeZoom(boundaryUwZoom)
                        }
                        companionController.setForegroundActive(false)
                        _uiState.update { it.copy(zoomRatio = effectiveVirtual) }
                        scheduleVisualCompanionState(showCompanion = false, immediate = false)
                        return
                    }
                }

                // Fallback path for devices without concurrent camera support (or during/after single-lens rebind)
                val canSwitchLens = state.recordingState == RecordingState.IDLE &&
                    activeRecording == null &&
                    !state.isCapturing &&
                    !isWaitingForExposure
                val targetLens = if (canSwitchLens) {
                    val exactPresetHit = lenses.firstOrNull { abs(clamped - it.exactRatio) <= 0.04f }
                    if (exactPresetHit != null) {
                        exactPresetHit
                    } else if (clamped < currentLens.exactRatio) {
                        val lower = lenses.lastOrNull { it.exactRatio < currentLens.exactRatio }
                        if (lower != null && clamped <= currentLens.exactRatio - 0.12f) {
                            lenses.lastOrNull { clamped >= it.exactRatio - 0.03f } ?: lower
                        } else {
                            currentLens
                        }
                    } else {
                        val higher = lenses.firstOrNull { it.exactRatio > currentLens.exactRatio }
                        if (higher != null && clamped >= higher.exactRatio - 0.03f) {
                            lenses.lastOrNull { clamped >= it.exactRatio - 0.03f } ?: higher
                        } else {
                            currentLens
                        }
                    }
                } else {
                    currentLens
                }
                val nativeTarget = (clamped / targetLens.exactRatio)
                    .coerceIn(targetLens.nativeMinZoom, targetLens.nativeMaxZoom)
                if (targetLens.cameraId != currentLens.cameraId) {
                    val zoomingOut = targetLens.exactRatio < currentLens.exactRatio
                    activeDiscreteCameraId = targetLens.cameraId
                    pendingDiscreteNativeZoom = nativeTarget
                    _uiState.update { it.copy(zoomRatio = clamped) }
                    requestSmoothRebind(isZoomingOut = zoomingOut)
                    return
                }
                val effectiveVirtual = (nativeTarget * currentLens.exactRatio)
                    .coerceIn(state.minZoomRatio, state.maxZoomRatio)
                _uiState.update { it.copy(zoomRatio = effectiveVirtual) }
                submitMainNativeZoom(camera, nativeTarget)
                return
            }
        }

        _uiState.update { it.copy(zoomRatio = clamped) }
        submitMainNativeZoom(camera, clamped)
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
        if (state.isCompanionPreviewActive) {
            companionController.setExposureIndex(clamped)
        }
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
            if (state.isCompanionPreviewActive) {
                companionController.setExposureIndex(0)
            }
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
        if (_uiState.value.isCompanionPreviewActive) {
            companionController.focusAt(
                x, y, previewView.width.toFloat(), previewView.height.toFloat(), lockAeAf = false,
            )
        } else {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
            )
                .setAutoCancelDuration(FOCUS_AUTO_CANCEL_SECONDS, TimeUnit.SECONDS)
                .build()
            camera.cameraControl.startFocusAndMetering(action)
        }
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
        if (_uiState.value.isCompanionPreviewActive) {
            companionController.focusAt(
                x, y, previewView.width.toFloat(), previewView.height.toFloat(), lockAeAf = true,
            )
        } else {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
            )
                .disableAutoCancel()
                .build()
            camera.cameraControl.startFocusAndMetering(action)
        }
        _uiState.update { it.copy(isAeAfLocked = true) }
    }

    fun unlockAeAf() {
        focusAutoCancelJob?.cancel()
        focusAutoCancelJob = null
        boundCamera?.cameraControl?.cancelFocusAndMetering()
        if (_uiState.value.isCompanionPreviewActive) {
            companionController.cancelFocusAndUnlock()
        }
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
        val st = _uiState.value
        val plan = activePlanFor(st)
        if (isUsingDiscreteLenses &&
            !st.isFrontCamera &&
            st.recordingState == RecordingState.IDLE &&
            activeRecording == null &&
            (st.mode == CameraMode.PHOTO || st.mode == CameraMode.VIDEO)
        ) {
            val uw = plan.discreteLenses.firstOrNull { it.cameraId != plan.mainPhysicalCameraId && it.exactRatio < 0.95f }
            if (uw != null && !companionController.isOpenOrOpeningFor(uw.cameraId)) {
                scheduleCompanionPreload(uw, st.aspectRatio, delayMs = 150L)
            }
        }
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
        stopCompanionPreview(blocking = false)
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

    private fun capturePhotoFromCompanion(state: CameraUiState, isIntentPhoto: Boolean) {
        inFlightCaptures += 1
        isWaitingForExposure = true
        if (isIntentPhoto) {
            isIntentCaptureInFlight = true
        }
        syncCapturingState()

        if (state.shutterSound) {
            playSoundSafe(MediaActionSound.SHUTTER_CLICK)
        }
        _events.tryEmit(CameraEvent.ShutterFlash)

        val deviceDegrees = when (currentRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val jpegOrientation = (companionController.getSensorOrientation() - deviceDegrees + 360) % 360
        val location = if (state.saveLocation) getLastKnownLocation() else null

        companionController.capturePhoto(
            jpegOrientation = jpegOrientation,
            flashOption = state.flashOption,
            location = location,
        ) { bytes ->
            scope.launch {
                if (bytes == null || bytes.isEmpty()) {
                    inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                    isWaitingForExposure = false
                    if (isIntentPhoto) isIntentCaptureInFlight = false
                    syncCapturingState()
                    _events.tryEmit(CameraEvent.ToastMessage(R.string.error_capture_failed))
                    return@launch
                }

                if (isIntentPhoto) {
                    val savedFile = withContext(Dispatchers.IO) {
                        runCatching {
                            val tempFile = File(context.cacheDir, "avium_capture_${System.currentTimeMillis()}.jpg")
                            tempFile.writeBytes(bytes)
                            tempFile
                        }.getOrNull()
                    }
                    inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                    isWaitingForExposure = false
                    isIntentCaptureInFlight = false
                    if (savedFile != null) {
                        val bmp = galleryRepository.decodeOrientedBitmap(savedFile)
                        _uiState.update {
                            it.copy(
                                isCapturing = false,
                                pendingIntentCapture = PendingIntentCapture(
                                    file = savedFile,
                                    isVideo = false,
                                    previewBitmap = bmp,
                                ),
                            )
                        }
                    } else {
                        syncCapturingState()
                        _events.tryEmit(CameraEvent.ToastMessage(R.string.error_capture_failed))
                    }
                    return@launch
                }

                val savedUri = withContext(Dispatchers.IO) {
                    runCatching {
                        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
                        val cv = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_$timestamp")
                            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Camera")
                        }
                        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                            ?: return@runCatching null
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(bytes)
                        } ?: run {
                            context.contentResolver.delete(uri, null, null)
                            return@runCatching null
                        }
                        uri
                    }.getOrNull()
                }
                inFlightCaptures = (inFlightCaptures - 1).coerceAtLeast(0)
                isWaitingForExposure = false
                syncCapturingState()
                if (savedUri != null) {
                    if (_uiState.value.isSecureMode) {
                        secureSessionMedia.add(SecureMediaRef(savedUri, isVideo = false))
                    }
                    val thumb = galleryRepository.loadThumbnailForUri(savedUri, isVideo = false)
                    if (thumb != null) {
                        _uiState.update { it.copy(latestMedia = thumb) }
                    }
                } else {
                    _events.tryEmit(CameraEvent.ToastMessage(R.string.error_capture_failed))
                }
            }
        }
    }

    private fun capturePhotoNow(isSnapshot: Boolean = false) {
        val state = _uiState.value
        val isIntentPhoto = !isSnapshot && state.launchPurpose == LaunchPurpose.IMAGE_CAPTURE_INTENT
        if (isIntentPhoto && (isIntentCaptureInFlight || inFlightCaptures > 0)) return
        if (!isIntentPhoto && (isWaitingForExposure || inFlightCaptures >= MAX_IN_FLIGHT_CAPTURES)) return

        if (!isSnapshot && (logicalCompanionActive || state.isCompanionPreviewActive) && companionLensEntry != null &&
            companionController.isReadyFor(companionLensEntry!!.cameraId)
        ) {
            capturePhotoFromCompanion(state, isIntentPhoto)
            return
        }

        val imageCapture = imageCaptureUseCase ?: return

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
        if (activeRecording != null || _uiState.value.recordingState != RecordingState.IDLE) return

        val state = _uiState.value
        if (state.isCompanionPreviewActive) {
            val compLens = companionLensEntry
            if (compLens != null) {
                val targetNative = (state.zoomRatio / compLens.exactRatio)
                    .coerceIn(compLens.nativeMinZoom, compLens.nativeMaxZoom)
                pendingStartVideoAfterRebind = true
                activeDiscreteCameraId = compLens.cameraId
                pendingDiscreteNativeZoom = targetNative
                stopCompanionPreview(blocking = true)
                requestSmoothRebind(isZoomingOut = true)
                return
            }
        } else {
            // Release standby companion camera while recording on main lens to save power/thermals
            stopCompanionPreview(blocking = false)
        }

        val videoCapture = videoCaptureUseCase ?: return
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
                        refreshDiscreteZoomWindow(lockToActiveLens = true)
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
                        refreshDiscreteZoomWindow(lockToActiveLens = false)
                        val stAfterVid = _uiState.value
                        val planAfterVid = activePlanFor(stAfterVid)
                        if (isUsingDiscreteLenses && !stAfterVid.isFrontCamera && !concurrentPrewarmUnsupported) {
                            if (activeDiscreteCameraId != planAfterVid.mainPhysicalCameraId &&
                                planAfterVid.mainPhysicalCameraId != null
                            ) {
                                // Recorded on ultrawide via CameraX; keep ultrawide active until user switches back
                            } else {
                                val uw = planAfterVid.discreteLenses.firstOrNull {
                                    it.cameraId != planAfterVid.mainPhysicalCameraId && it.exactRatio < 0.95f
                                }
                                if (uw != null) {
                                    scheduleCompanionPreload(uw, AspectRatioOption.RATIO_16_9, delayMs = 200L)
                                }
                            }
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
        cancelZoomAnimation()
        cancelVisualHandoff()
        clearLensTransitionImmediately()
        mainZoomFlushJob?.cancel()
        mainZoomFlushJob = null
        companionPreloadJob?.cancel()
        companionPreloadJob = null
        companionController.release()
        observedStreamStateLiveData?.removeObserver(streamStateObserver)
        observedStreamStateLiveData = null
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
        previewUseCase?.surfaceProvider = null
        imageAnalysisUseCase?.clearAnalyzer()
        cameraProvider?.unbindAll()
        boundCamera = null
        previewUseCase = null
        imageCaptureUseCase = null
        videoCaptureUseCase = null
        imageAnalysisUseCase = null
        currentLifecycleOwner = null
        currentPreviewView = null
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
        private const val MAIN_ZOOM_MIN_INTERVAL_MS = 28L
        private const val MAIN_HANDOFF_READY_ZOOM = 1.08f
        private const val COMPANION_HANDOFF_READY_VIRTUAL_ZOOM = 0.94f
        private const val COMPANION_HANDOFF_NEAR_BOUNDARY_DELAY_MS = 35L
        private const val COMPANION_HANDOFF_WATCHDOG_MS = 220L
        private val ZOOM_PRESET_INTERPOLATOR = PathInterpolator(0.32f, 0f, 0.2f, 1f)
    }
}
