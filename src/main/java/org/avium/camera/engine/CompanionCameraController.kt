/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.location.Location
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.TextureView
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Keeps a secondary physical lens (e.g. ultrawide) preloaded via Camera2 concurrently alongside
 * the primary CameraX session so continuous zoom across the 1.0x boundary switches streams in
 * zero milliseconds without unbinding or stuttering.
 *
 * If the underlying HAL cannot open both cameras concurrently, [onConcurrentUnavailable] fires
 * cleanly so [CameraEngine] falls back to sequential lens switching.
 */
class CompanionCameraController(
    private val context: Context,
    private val onFirstFrameReady: (String) -> Unit,
    private val onConcurrentUnavailable: (String) -> Unit,
    private val onReportedZoomRatio: (Float) -> Unit = {},
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val lock = Any()

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var workerExecutor: Executor? = null

    private var textureView: TextureView? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null

    private var targetCameraId: String? = null
    private var targetAspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3
    private var isForegroundActive: Boolean = false
    private var isStarted: Boolean = false

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var jpegReader: ImageReader? = null

    private var sensorOrientation: Int = 90
    private var activeArraySize: Rect = Rect(0, 0, 4000, 3000)
    private var minZoom: Float = 1f
    private var maxZoom: Float = 8f
    private var currentZoom: Float = 1f
    private var currentExposureIndex: Int = 0
    private var exposureRange: Range<Int> = Range(0, 0)
    private var hasFlashUnit: Boolean = false
    private var torchEnabled: Boolean = false
    private var aeAfLocked: Boolean = false
    private var activeAfRegions: Array<MeteringRectangle>? = null
    private var activeAeRegions: Array<MeteringRectangle>? = null
    // Always run at full preview FPS (never drop to 15fps standby) so crossing 1.0x downward never
    // triggers a CamX AE/frame-duration re-convergence stall.
    private var activeFpsRange: Range<Int> = Range(15, 30)

    private var previewSize: Size = Size(1600, 1200)
    private var firstFrameNotifiedForId: String? = null
    private var sessionToken: Long = 0L

    @Volatile
    private var isStreamingReady: Boolean = false

    @Volatile
    private var reportZoomResults: Boolean = false

    @Volatile
    private var lastReportedNativeZoom: Float = 1f

    private val repeatingUpdateScheduled = AtomicBoolean(false)
    private val repeatingUpdateRunnable = Runnable {
        repeatingUpdateScheduled.set(false)
        updateRepeatingRequestLocked()
    }

    private val previewCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            val z = result.get(CaptureResult.CONTROL_ZOOM_RATIO)
            if (z != null && z.isFinite()) {
                lastReportedNativeZoom = z
                if (reportZoomResults) {
                    onReportedZoomRatio(z)
                }
            }
            if (!isStreamingReady) {
                val camId = synchronized(lock) { targetCameraId } ?: return
                isStreamingReady = true
                if (firstFrameNotifiedForId != camId) {
                    firstFrameNotifiedForId = camId
                    onFirstFrameReady(camId)
                }
                if (!reportZoomResults) {
                    // Drop per-frame CaptureCallback at rest to eliminate steady-state Binder IPC
                    scheduleRepeatingUpdate()
                }
            }
        }
    }

    private var pendingPhotoCallback: ((ByteArray?) -> Unit)? = null

    private val surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
            Log.d(TAG, "Companion SurfaceTexture available ${width}x${height}")
            synchronized(lock) {
                surfaceTexture = st
            }
            applyTextureTransform(width, height)
            postWorker {
                val dev = synchronized(lock) { cameraDevice }
                val camId = synchronized(lock) { targetCameraId }
                if (dev != null && camId != null && synchronized(lock) { isStarted && captureSession == null }) {
                    createSessionLocked(dev, camId)
                }
            }
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
            applyTextureTransform(width, height)
        }

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            Log.d(TAG, "Companion SurfaceTexture destroyed")
            synchronized(lock) {
                if (surfaceTexture === st) {
                    surfaceTexture = null
                }
            }
            postWorker { closeSessionOnlyLocked() }
            return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
            val camId = synchronized(lock) { targetCameraId } ?: return
            if (!isStreamingReady && synchronized(lock) { captureSession != null }) {
                isStreamingReady = true
                if (firstFrameNotifiedForId != camId) {
                    firstFrameNotifiedForId = camId
                    onFirstFrameReady(camId)
                }
            }
        }
    }

    fun attachTextureView(tv: TextureView) {
        synchronized(lock) {
            if (textureView === tv) return
            textureView?.surfaceTextureListener = null
            textureView = tv
            tv.surfaceTextureListener = surfaceTextureListener
            if (tv.isAvailable) {
                surfaceTexture = tv.surfaceTexture
            }
        }
        if (tv.isAvailable && tv.width > 0 && tv.height > 0) {
            applyTextureTransform(tv.width, tv.height)
            postWorker {
                val dev = synchronized(lock) { cameraDevice }
                val camId = synchronized(lock) { targetCameraId }
                if (dev != null && camId != null && synchronized(lock) { isStarted && captureSession == null }) {
                    createSessionLocked(dev, camId)
                }
            }
        }
    }

    fun isReadyFor(cameraId: String): Boolean {
        return synchronized(lock) {
            isStarted &&
                targetCameraId == cameraId &&
                cameraDevice != null &&
                captureSession != null &&
                isStreamingReady
        }
    }

    fun isOpenOrOpeningFor(cameraId: String): Boolean {
        return synchronized(lock) {
            isStarted && targetCameraId == cameraId
        }
    }

    fun getSensorOrientation(): Int = synchronized(lock) { sensorOrientation }

    fun getCurrentZoom(): Float = synchronized(lock) { currentZoom }

    fun getLastReportedNativeZoom(): Float = lastReportedNativeZoom

    fun setReportZoomResults(enabled: Boolean) {
        if (reportZoomResults == enabled) return
        if (enabled) {
            // Clear stale value from previous idle period so waiters only accept a FRESH CaptureResult
            lastReportedNativeZoom = Float.NaN
        }
        reportZoomResults = enabled
        scheduleRepeatingUpdate()
    }

    fun startPreload(
        cameraId: String,
        aspectRatio: AspectRatioOption,
        initialZoom: Float = 1f,
        foreground: Boolean = false,
    ) {
        ensureWorker()
        val needsRestart: Boolean
        synchronized(lock) {
            val sameCamera = isStarted && targetCameraId == cameraId && targetAspectRatio == aspectRatio
            if (sameCamera) {
                isForegroundActive = foreground
                currentZoom = initialZoom.coerceIn(minZoom, maxZoom)
                needsRestart = false
            } else {
                targetCameraId = cameraId
                targetAspectRatio = aspectRatio
                isForegroundActive = foreground
                currentZoom = initialZoom.coerceAtLeast(1f)
                lastReportedNativeZoom = currentZoom
                currentExposureIndex = 0
                aeAfLocked = false
                activeAfRegions = null
                activeAeRegions = null
                torchEnabled = false
                isStarted = true
                isStreamingReady = false
                firstFrameNotifiedForId = null
                sessionToken += 1L
                needsRestart = true
            }
        }
        if (!needsRestart) {
            scheduleRepeatingUpdate()
            return
        }
        val token = synchronized(lock) { sessionToken }
        postWorker {
            closeAllLocked(keepStartedFlag = true)
            if (synchronized(lock) { !isStarted || sessionToken != token }) return@postWorker
            openCameraLocked(cameraId, aspectRatio, token)
        }
    }

    private fun scheduleRepeatingUpdate() {
        val handler = synchronized(lock) { workerHandler } ?: return
        if (repeatingUpdateScheduled.compareAndSet(false, true)) {
            handler.post(repeatingUpdateRunnable)
        }
    }

    fun setForegroundActive(active: Boolean) {
        synchronized(lock) {
            isForegroundActive = active
        }
    }

    fun setNativeZoom(nativeZoom: Float) {
        val changed = synchronized(lock) {
            val clamped = nativeZoom.coerceIn(minZoom, maxZoom)
            if (abs(clamped - currentZoom) < 0.001f) {
                false
            } else {
                currentZoom = clamped
                true
            }
        }
        if (changed) {
            scheduleRepeatingUpdate()
        }
    }

    fun setExposureIndex(index: Int) {
        val changed = synchronized(lock) {
            val clamped = index.coerceIn(exposureRange.lower, exposureRange.upper)
            if (currentExposureIndex == clamped) {
                false
            } else {
                currentExposureIndex = clamped
                true
            }
        }
        if (changed) {
            scheduleRepeatingUpdate()
        }
    }

    fun setTorchEnabled(enabled: Boolean) {
        val changed = synchronized(lock) {
            val next = enabled && hasFlashUnit
            if (torchEnabled == next) {
                false
            } else {
                torchEnabled = next
                true
            }
        }
        if (changed) {
            scheduleRepeatingUpdate()
        }
    }

    fun focusAt(viewX: Float, viewY: Float, viewWidth: Float, viewHeight: Float, lockAeAf: Boolean) {
        if (viewWidth <= 0f || viewHeight <= 0f) return
        postWorker {
            val region = computeMeteringRectangle(viewX, viewY, viewWidth, viewHeight)
            val regions = arrayOf(region)
            synchronized(lock) {
                activeAfRegions = regions
                activeAeRegions = regions
                aeAfLocked = lockAeAf
            }
            val session = synchronized(lock) { captureSession } ?: return@postWorker
            val device = synchronized(lock) { cameraDevice } ?: return@postWorker
            val surface = synchronized(lock) { previewSurface } ?: return@postWorker
            runCatching {
                val triggerBuilder = buildPreviewRequest(device, surface)
                triggerBuilder.set(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    CameraMetadata.CONTROL_AF_TRIGGER_START,
                )
                session.capture(triggerBuilder.build(), null, workerHandler)
                updateRepeatingRequestLocked()
            }.onFailure {
                Log.w(TAG, "Companion focusAt failed", it)
            }
        }
    }

    fun cancelFocusAndUnlock() {
        synchronized(lock) {
            aeAfLocked = false
            activeAfRegions = null
            activeAeRegions = null
            currentExposureIndex = 0
        }
        postWorker {
            val session = synchronized(lock) { captureSession } ?: return@postWorker
            val device = synchronized(lock) { cameraDevice } ?: return@postWorker
            val surface = synchronized(lock) { previewSurface } ?: return@postWorker
            runCatching {
                val cancelBuilder = buildPreviewRequest(device, surface)
                cancelBuilder.set(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    CameraMetadata.CONTROL_AF_TRIGGER_CANCEL,
                )
                session.capture(cancelBuilder.build(), null, workerHandler)
                updateRepeatingRequestLocked()
            }
        }
    }

    fun capturePhoto(
        jpegOrientation: Int,
        flashOption: FlashOption,
        location: Location?,
        onComplete: (ByteArray?) -> Unit,
    ) {
        postWorker {
            val session = synchronized(lock) { captureSession }
            val device = synchronized(lock) { cameraDevice }
            val reader = synchronized(lock) { jpegReader }
            if (session == null || device == null || reader == null) {
                onComplete(null)
                return@postWorker
            }
            synchronized(lock) {
                if (pendingPhotoCallback != null) {
                    onComplete(null)
                    return@postWorker
                }
                pendingPhotoCallback = onComplete
            }
            try {
                val captureBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    applyCommonControls(this, forStillCapture = true, flashOption = flashOption)
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    set(CaptureRequest.JPEG_QUALITY, 95.toByte())
                    if (location != null) {
                        set(CaptureRequest.JPEG_GPS_LOCATION, location)
                    }
                }
                session.capture(
                    captureBuilder.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureFailed(
                            session: CameraCaptureSession,
                            request: CaptureRequest,
                            failure: android.hardware.camera2.CaptureFailure,
                        ) {
                            val cb = synchronized(lock) {
                                val c = pendingPhotoCallback
                                pendingPhotoCallback = null
                                c
                            }
                            cb?.invoke(null)
                        }
                    },
                    workerHandler,
                )
            } catch (t: Throwable) {
                Log.e(TAG, "Companion still capture failed", t)
                val cb = synchronized(lock) {
                    val c = pendingPhotoCallback
                    pendingPhotoCallback = null
                    c
                }
                cb?.invoke(null)
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            isStarted = false
            isForegroundActive = false
            isStreamingReady = false
            firstFrameNotifiedForId = null
            sessionToken += 1L
        }
        postWorker { closeAllLocked(keepStartedFlag = false) }
    }

    fun stopBlocking(timeoutMs: Long = 350L) {
        synchronized(lock) {
            isStarted = false
            isForegroundActive = false
            isStreamingReady = false
            firstFrameNotifiedForId = null
            sessionToken += 1L
        }
        val handler = synchronized(lock) { workerHandler }
        if (handler == null) return
        val latch = java.util.concurrent.CountDownLatch(1)
        handler.post {
            try {
                closeAllLocked(keepStartedFlag = false)
            } finally {
                latch.countDown()
            }
        }
        runCatching { latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    fun release() {
        stopBlocking(400L)
        synchronized(lock) {
            textureView?.surfaceTextureListener = null
            textureView = null
            surfaceTexture = null
            workerThread?.quitSafely()
            workerThread = null
            workerHandler = null
            workerExecutor = null
        }
    }

    private fun ensureWorker() {
        synchronized(lock) {
            if (workerThread != null && workerThread!!.isAlive) return
            val thread = HandlerThread("AviumCompanionCam").apply { start() }
            val handler = Handler(thread.looper)
            workerThread = thread
            workerHandler = handler
            workerExecutor = Executor { runnable -> handler.post(runnable) }
        }
    }

    private fun postWorker(block: () -> Unit) {
        val handler = synchronized(lock) { workerHandler } ?: return
        handler.post(block)
    }

    @SuppressLint("MissingPermission")
    private fun openCameraLocked(cameraId: String, aspectRatio: AspectRatioOption, token: Long) {
        try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val arraySize = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                ?: Rect(0, 0, 4000, 3000)
            val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            val expRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0)
            val flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()

            val chosenActiveFps = fpsRanges
                .filter { it.upper == 30 }
                .minByOrNull { it.lower }
                ?: fpsRanges.firstOrNull { it.upper >= 24 && it.upper <= 30 }
                ?: Range(15, 30)


            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val targetRatioVal = if (aspectRatio == AspectRatioOption.RATIO_16_9) 16f / 9f else 4f / 3f
            val chosenPreview = choosePreviewSize(
                map?.getOutputSizes(SurfaceTexture::class.java).orEmpty(),
                targetRatioVal,
            )
            val chosenJpeg = chooseJpegSize(
                map?.getOutputSizes(ImageFormat.JPEG).orEmpty(),
                targetRatioVal,
            )

            synchronized(lock) {
                sensorOrientation = orientation
                activeArraySize = arraySize
                minZoom = (zoomRange?.lower ?: 1f).coerceAtLeast(0.1f)
                maxZoom = (zoomRange?.upper ?: 8f).coerceAtLeast(minZoom)
                currentZoom = currentZoom.coerceIn(minZoom, maxZoom)
                exposureRange = expRange
                hasFlashUnit = flash
                activeFpsRange = chosenActiveFps
                previewSize = chosenPreview
            }

            val reader = ImageReader.newInstance(chosenJpeg.width, chosenJpeg.height, ImageFormat.JPEG, 2)
            reader.setOnImageAvailableListener(
                { r ->
                    val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                    val bytes = try {
                        val buf = img.planes[0].buffer
                        ByteArray(buf.remaining()).also { buf.get(it) }
                    } catch (t: Throwable) {
                        Log.e(TAG, "Failed reading companion JPEG", t)
                        null
                    } finally {
                        img.close()
                    }
                    val cb = synchronized(lock) {
                        val c = pendingPhotoCallback
                        pendingPhotoCallback = null
                        c
                    }
                    cb?.invoke(bytes)
                },
                workerHandler,
            )
            synchronized(lock) {
                jpegReader?.close()
                jpegReader = reader
            }

            val tv = synchronized(lock) { textureView }
            if (tv != null && tv.width > 0 && tv.height > 0) {
                tv.post { applyTextureTransform(tv.width, tv.height) }
            }

            Log.d(
                TAG,
                "Preloading companion cameraId=$cameraId preview=${chosenPreview.width}x${chosenPreview.height} " +
                    "jpeg=${chosenJpeg.width}x${chosenJpeg.height} fpsActive=$chosenActiveFps",
            )

            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        Log.d(TAG, "Companion onOpened cameraId=$cameraId")
                        val valid = synchronized(lock) {
                            if (!isStarted || sessionToken != token) {
                                false
                            } else {
                                cameraDevice = device
                                true
                            }
                        }
                        if (!valid) {
                            runCatching { device.close() }
                            return
                        }
                        createSessionLocked(device, cameraId)
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        Log.w(TAG, "Companion cameraId=$cameraId disconnected")
                        runCatching { device.close() }
                        synchronized(lock) {
                            if (cameraDevice === device) {
                                cameraDevice = null
                                captureSession = null
                                isStreamingReady = false
                            }
                        }
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        Log.w(TAG, "Companion cameraId=$cameraId error=$error (concurrent unsupported or evicted)")
                        runCatching { device.close() }
                        val shouldNotify = synchronized(lock) {
                            val match = sessionToken == token
                            if (cameraDevice === device) {
                                cameraDevice = null
                                captureSession = null
                                isStreamingReady = false
                            }
                            if (match) {
                                isStarted = false
                            }
                            match
                        }
                        if (shouldNotify) {
                            onConcurrentUnavailable(cameraId)
                        }
                    }
                },
                workerHandler,
            )
        } catch (cae: CameraAccessException) {
            Log.w(TAG, "Companion openCamera($cameraId) rejected: ${cae.reason}", cae)
            synchronized(lock) { isStarted = false }
            onConcurrentUnavailable(cameraId)
        } catch (t: Throwable) {
            Log.w(TAG, "Companion openCamera($cameraId) failed", t)
            synchronized(lock) { isStarted = false }
            onConcurrentUnavailable(cameraId)
        }
    }

    private fun createSessionLocked(device: CameraDevice, cameraId: String) {
        val st = synchronized(lock) { surfaceTexture ?: textureView?.takeIf { it.isAvailable }?.surfaceTexture }
        val reader = synchronized(lock) { jpegReader }
        val pSize = synchronized(lock) { previewSize }
        val token = synchronized(lock) { sessionToken }
        val executor = synchronized(lock) { workerExecutor }
        Log.d(TAG, "createSessionLocked cam=$cameraId st=${st != null} reader=${reader != null} exec=${executor != null}")
        if (st == null || reader == null || executor == null) return

        try {
            st.setDefaultBufferSize(pSize.width, pSize.height)
            val surface = Surface(st)
            synchronized(lock) {
                previewSurface?.release()
                previewSurface = surface
            }

            val tv = synchronized(lock) { textureView }
            if (tv != null && tv.width > 0 && tv.height > 0) {
                tv.post { applyTextureTransform(tv.width, tv.height) }
            }

            val outputs = listOf(
                OutputConfiguration(surface),
                OutputConfiguration(reader.surface),
            )
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputs,
                executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        val valid = synchronized(lock) {
                            if (!isStarted || sessionToken != token || cameraDevice !== device) {
                                false
                            } else {
                                captureSession = session
                                true
                            }
                        }
                        if (!valid) {
                            runCatching { session.close() }
                            return
                        }
                        updateRepeatingRequestLocked()
                        Log.d(TAG, "Companion cameraId=$cameraId session configured & streaming")
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "Companion cameraId=$cameraId session configure failed")
                        val notify = synchronized(lock) {
                            val match = sessionToken == token
                            if (match) isStarted = false
                            match
                        }
                        closeAllLocked(keepStartedFlag = false)
                        if (notify) {
                            onConcurrentUnavailable(cameraId)
                        }
                    }
                },
            )
            device.createCaptureSession(sessionConfig)
        } catch (t: Throwable) {
            Log.w(TAG, "Companion createSession($cameraId) failed", t)
            synchronized(lock) { isStarted = false }
            closeAllLocked(keepStartedFlag = false)
            onConcurrentUnavailable(cameraId)
        }
    }

    private fun buildPreviewRequest(device: CameraDevice, surface: Surface): CaptureRequest.Builder {
        return device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            applyCommonControls(this, forStillCapture = false, flashOption = FlashOption.OFF)
        }
    }

    private fun applyCommonControls(
        builder: CaptureRequest.Builder,
        forStillCapture: Boolean,
        flashOption: FlashOption,
    ) {
        val zoom: Float
        val expIdx: Int
        val torch: Boolean
        val locked: Boolean
        val afRegs: Array<MeteringRectangle>?
        val aeRegs: Array<MeteringRectangle>?
        val fps: Range<Int>
        synchronized(lock) {
            zoom = currentZoom
            expIdx = currentExposureIndex
            torch = torchEnabled
            locked = aeAfLocked
            afRegs = activeAfRegions
            aeRegs = activeAeRegions
            fps = activeFpsRange
        }

        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, expIdx)
        builder.set(CaptureRequest.CONTROL_AE_LOCK, locked)
        builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_AWB_LOCK, locked)
        builder.set(
            CaptureRequest.CONTROL_AF_MODE,
            if (locked) CameraMetadata.CONTROL_AF_MODE_AUTO else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
        )
        if (!forStillCapture) {
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
        }
        if (afRegs != null) {
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, afRegs)
        }
        if (aeRegs != null) {
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, aeRegs)
        }

        if (forStillCapture && hasFlashUnit && !torch) {
            when (flashOption) {
                FlashOption.ON -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                    builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_SINGLE)
                }
                FlashOption.AUTO -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH)
                }
                else -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                    builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
                }
            }
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (torch) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF,
            )
        }
    }

    private fun updateRepeatingRequestLocked() {
        val session = synchronized(lock) { captureSession } ?: return
        val device = synchronized(lock) { cameraDevice } ?: return
        val surface = synchronized(lock) { previewSurface } ?: return
        if (!surface.isValid) return
        runCatching {
            val req = buildPreviewRequest(device, surface).build()
            val cb = if (!isStreamingReady || reportZoomResults) previewCaptureCallback else null
            session.setRepeatingRequest(
                req,
                cb,
                if (cb != null) workerHandler else null,
            )
        }.onFailure {
            Log.w(TAG, "Companion setRepeatingRequest failed", it)
        }
    }

    private fun closeSessionOnlyLocked() {
        repeatingUpdateScheduled.set(false)
        val session = synchronized(lock) {
            val s = captureSession
            captureSession = null
            isStreamingReady = false
            s
        }
        runCatching { session?.close() }
        val surf = synchronized(lock) {
            val s = previewSurface
            previewSurface = null
            s
        }
        runCatching { surf?.release() }
    }

    private fun closeAllLocked(keepStartedFlag: Boolean) {
        val session: CameraCaptureSession?
        val device: CameraDevice?
        val surface: Surface?
        val reader: ImageReader?
        val pendingCb: ((ByteArray?) -> Unit)?
        synchronized(lock) {
            session = captureSession
            captureSession = null
            device = cameraDevice
            cameraDevice = null
            surface = previewSurface
            previewSurface = null
            reader = jpegReader
            jpegReader = null
            pendingCb = pendingPhotoCallback
            pendingPhotoCallback = null
            isStreamingReady = false
            if (!keepStartedFlag) {
                isStarted = false
            }
        }
        pendingCb?.invoke(null)
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { surface?.release() }
        runCatching { reader?.close() }
    }

    private fun applyTextureTransform(viewWidth: Int, viewHeight: Int) {
        if (viewWidth <= 0 || viewHeight <= 0) return
        val tv = synchronized(lock) { textureView } ?: return
        val pSize = synchronized(lock) { previewSize }
        val orient = synchronized(lock) { sensorOrientation }

        // TextureView automatically maps buffer (w x h) stretched to (viewW x viewH) before transform.
        // In portrait (display rotation 0), a back camera with sensorOrientation=90 delivers a landscape
        // buffer whose visual upright dimensions are (pSize.height x pSize.width).
        val isRotated = (orient == 90 || orient == 270)
        val uprightBufW = if (isRotated) pSize.height.toFloat() else pSize.width.toFloat()
        val uprightBufH = if (isRotated) pSize.width.toFloat() else pSize.height.toFloat()

        // FILL_CENTER scale to completely cover the viewfinder without distortion or letterboxing
        val scale = max(viewWidth / uprightBufW, viewHeight / uprightBufH)
        val scaledW = uprightBufW * scale
        val scaledH = uprightBufH * scale

        val matrix = Matrix()
        val cx = viewWidth / 2f
        val cy = viewHeight / 2f
        // Undo TextureView's default stretch to view bounds, then apply FILL_CENTER scale
        matrix.setScale(scaledW / viewWidth, scaledH / viewHeight, cx, cy)
        tv.post { tv.setTransform(matrix) }
    }

    private fun computeMeteringRectangle(
        viewX: Float,
        viewY: Float,
        viewWidth: Float,
        viewHeight: Float,
    ): MeteringRectangle {
        val arr: Rect
        val zoom: Float
        val orient: Int
        synchronized(lock) {
            arr = activeArraySize
            zoom = currentZoom.coerceAtLeast(1f)
            orient = sensorOrientation
        }
        val nx = (viewX / viewWidth).coerceIn(0f, 1f)
        val ny = (viewY / viewHeight).coerceIn(0f, 1f)
        // Map upright portrait view coordinates into sensor coordinates
        val sxNorm: Float
        val syNorm: Float
        when (orient) {
            90 -> {
                sxNorm = ny
                syNorm = 1f - nx
            }
            270 -> {
                sxNorm = 1f - ny
                syNorm = nx
            }
            180 -> {
                sxNorm = 1f - nx
                syNorm = 1f - ny
            }
            else -> {
                sxNorm = nx
                syNorm = ny
            }
        }
        val cropW = arr.width() / zoom
        val cropH = arr.height() / zoom
        val cropLeft = arr.left + (arr.width() - cropW) / 2f
        val cropTop = arr.top + (arr.height() - cropH) / 2f
        val centerX = (cropLeft + sxNorm * cropW).roundToInt()
        val centerY = (cropTop + syNorm * cropH).roundToInt()
        val halfBox = (minOf(cropW, cropH) * 0.08f).roundToInt().coerceAtLeast(48)
        val left = (centerX - halfBox).coerceIn(arr.left, arr.right - 1)
        val top = (centerY - halfBox).coerceIn(arr.top, arr.bottom - 1)
        val right = (centerX + halfBox).coerceIn(left + 1, arr.right)
        val bottom = (centerY + halfBox).coerceIn(top + 1, arr.bottom)
        return MeteringRectangle(
            Rect(left, top, right, bottom),
            MeteringRectangle.METERING_WEIGHT_MAX - 100,
        )
    }

    private fun choosePreviewSize(sizes: Array<out Size>, targetRatio: Float): Size {
        if (sizes.isEmpty()) return Size(1600, 1200)
        val matching = sizes.filter { s ->
            s.width >= 640 && s.height >= 480 && s.width <= 1920 && s.height <= 1440 &&
                abs(s.width.toFloat() / s.height.toFloat() - targetRatio) < 0.08f
        }
        if (matching.isNotEmpty()) {
            return matching.minByOrNull { abs(it.width - 1440) } ?: matching.first()
        }
        return sizes
            .filter { it.width <= 1920 && it.height <= 1440 }
            .minByOrNull { abs(it.width.toFloat() / it.height.toFloat() - targetRatio) }
            ?: sizes.first()
    }

    private fun chooseJpegSize(sizes: Array<out Size>, targetRatio: Float): Size {
        if (sizes.isEmpty()) return Size(4000, 3000)
        val matching = sizes.filter { s ->
            abs(s.width.toFloat() / s.height.toFloat() - targetRatio) < 0.08f
        }
        val pool = matching.ifEmpty { sizes.toList() }
        return pool.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: sizes.first()
    }

    companion object {
        private const val TAG = "AviumCompanionCam"
    }
}
