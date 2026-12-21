/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.util.EnumMap
import java.util.Locale

class QrCodeAnalyzer(
    private val analyzeIntervalMs: Long = DEFAULT_ANALYZE_INTERVAL_MS,
    private val isPaused: () -> Boolean = { false },
    private val onQrDetected: (QrScanResult) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = createReader()

    @Volatile
    private var lastAnalyzeTimeMs = 0L

    override fun analyze(image: ImageProxy) {
        try {
            if (isPaused()) return
            val now = System.currentTimeMillis()
            if (now - lastAnalyzeTimeMs < analyzeIntervalMs) return
            lastAnalyzeTimeMs = now

            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0 || image.planes.isEmpty()) return

            val yPlane = image.planes[0]
            val yBytes = extractTightYPlane(yPlane, width, height)
            if (yBytes.size < width * height) return

            val result = decodeBuffer(yBytes, width, height)
                ?: decodeBuffer(rotate90Clockwise(yBytes, width, height), height, width)

            if (result != null && result.text.isNotBlank() && !isPaused()) {
                onQrDetected(parseQrPayload(result.text, result.barcodeFormat.name))
            }
        } catch (_: Throwable) {
            // Ignore transient frame errors
        } finally {
            image.close()
        }
    }

    private fun extractTightYPlane(plane: ImageProxy.PlaneProxy, width: Int, height: Int): ByteArray {
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (rowStride <= 0 || pixelStride <= 0) return ByteArray(0)

        val buffer = plane.buffer
        buffer.rewind()

        if (pixelStride == 1 && rowStride == width) {
            val bytes = ByteArray(width * height)
            buffer.get(bytes, 0, minOf(bytes.size, buffer.remaining()))
            return bytes
        }

        val out = ByteArray(width * height)
        val rowData = ByteArray(rowStride)
        for (row in 0 until height) {
            val remaining = buffer.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            buffer.get(rowData, 0, toRead)
            val dstOffset = row * width
            if (pixelStride == 1) {
                System.arraycopy(rowData, 0, out, dstOffset, minOf(width, toRead))
            } else {
                for (col in 0 until width) {
                    val srcIdx = col * pixelStride
                    if (srcIdx < toRead) {
                        out[dstOffset + col] = rowData[srcIdx]
                    }
                }
            }
        }
        return out
    }

    private fun decodeBuffer(data: ByteArray, width: Int, height: Int): com.google.zxing.Result? {
        return try {
            val source = PlanarYUVLuminanceSource(
                data,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            reader.decodeWithState(bitmap)
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }

    private fun rotate90Clockwise(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(src.size)
        for (y in 0 until height) {
            val rowOffset = y * width
            val dstCol = height - 1 - y
            for (x in 0 until width) {
                dst[x * height + dstCol] = src[rowOffset + x]
            }
        }
        return dst
    }

    companion object {
        const val DEFAULT_ANALYZE_INTERVAL_MS = 200L
        const val PHOTO_MODE_ANALYZE_INTERVAL_MS = 650L

        private val SUPPORTED_FORMATS = listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.AZTEC,
            BarcodeFormat.PDF_417,
            BarcodeFormat.EAN_13,
            BarcodeFormat.EAN_8,
            BarcodeFormat.UPC_A,
            BarcodeFormat.CODE_128,
            BarcodeFormat.CODE_39,
            BarcodeFormat.ITF,
            BarcodeFormat.CODABAR,
        )

        private fun createReader(): MultiFormatReader = MultiFormatReader().apply {
            val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java)
            hints[DecodeHintType.POSSIBLE_FORMATS] = SUPPORTED_FORMATS
            hints[DecodeHintType.TRY_HARDER] = true
            setHints(hints)
        }

        fun decodeBitmap(bitmap: Bitmap): QrScanResult? {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return null
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val source = RGBLuminanceSource(width, height, pixels)
            val reader = createReader()
            val result = try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            } catch (_: ReaderException) {
                reader.reset()
                try {
                    reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source)))
                } catch (_: ReaderException) {
                    null
                }
            } finally {
                reader.reset()
            }
            val text = result?.text?.takeIf { it.isNotBlank() } ?: return null
            return parseQrPayload(text, result.barcodeFormat.name)
        }

        fun parseQrPayload(raw: String, formatName: String): QrScanResult {
            val trimmed = raw.trim()
            val lower = trimmed.lowercase(Locale.US)
            return when {
                lower.startsWith("http://") || lower.startsWith("https://") -> {
                    QrScanResult(trimmed, formatName, QrContentType.URL)
                }
                lower.startsWith("alipays://") || lower.startsWith("weixin://") || lower.startsWith("wxp://") -> {
                    QrScanResult(trimmed, formatName, QrContentType.APP_URI)
                }
                lower.startsWith("wifi:") -> {
                    val fields = parseWifiFields(trimmed)
                    val ssid = fields["S"]?.takeIf { it.isNotEmpty() }
                    val pass = fields["P"]?.takeIf { it.isNotEmpty() }
                    val security = fields["T"]?.takeIf { it.isNotEmpty() }
                    QrScanResult(
                        rawValue = trimmed,
                        formatName = formatName,
                        type = QrContentType.WIFI,
                        wifiSsid = ssid,
                        wifiPassword = pass,
                        wifiSecurity = security,
                    )
                }
                lower.startsWith("mailto:") -> {
                    QrScanResult(trimmed, formatName, QrContentType.EMAIL)
                }
                lower.startsWith("tel:") -> {
                    QrScanResult(trimmed, formatName, QrContentType.PHONE)
                }
                lower.startsWith("smsto:") || lower.startsWith("sms:") -> {
                    val (number, body) = parseSmsPayload(trimmed)
                    QrScanResult(
                        rawValue = trimmed,
                        formatName = formatName,
                        type = QrContentType.SMS,
                        smsNumber = number,
                        smsBody = body,
                    )
                }
                lower.startsWith("begin:vcard") || lower.startsWith("mecard:") -> {
                    val (name, phone) = parseContactPayload(trimmed)
                    QrScanResult(
                        rawValue = trimmed,
                        formatName = formatName,
                        type = QrContentType.CONTACT,
                        contactName = name,
                        contactPhone = phone,
                    )
                }
                lower.startsWith("geo:") -> {
                    QrScanResult(trimmed, formatName, QrContentType.GEO)
                }
                else -> QrScanResult(trimmed, formatName, QrContentType.TEXT)
            }
        }

        private fun parseSmsPayload(payload: String): Pair<String?, String?> {
            val lower = payload.lowercase(Locale.US)
            if (lower.startsWith("smsto:")) {
                val rest = payload.substring(6)
                val colon = rest.indexOf(':')
                return if (colon >= 0) {
                    rest.substring(0, colon).trim().takeIf { it.isNotEmpty() } to
                        rest.substring(colon + 1).takeIf { it.isNotEmpty() }
                } else {
                    rest.trim().takeIf { it.isNotEmpty() } to null
                }
            }
            val uri = runCatching { Uri.parse(payload) }.getOrNull()
            val number = uri?.schemeSpecificPart?.substringBefore('?')?.trim()?.takeIf { it.isNotEmpty() }
            val body = runCatching { uri?.getQueryParameter("body") }.getOrNull()?.takeIf { it.isNotEmpty() }
            return number to body
        }

        private fun parseContactPayload(payload: String): Pair<String?, String?> {
            var name: String? = null
            var phone: String? = null
            if (payload.startsWith("MECARD:", ignoreCase = true)) {
                val body = payload.substring(7)
                body.split(';').forEach { part ->
                    val idx = part.indexOf(':')
                    if (idx > 0) {
                        val key = part.substring(0, idx).trim().uppercase(Locale.US)
                        val value = part.substring(idx + 1).trim()
                        if (key == "N" && name == null && value.isNotEmpty()) {
                            name = value.replace(",", " ").trim()
                        } else if (key == "TEL" && phone == null && value.isNotEmpty()) {
                            phone = value
                        }
                    }
                }
            } else {
                payload.lines().forEach { line ->
                    val trimmedLine = line.trim()
                    val upper = trimmedLine.uppercase(Locale.US)
                    val colon = trimmedLine.indexOf(':')
                    if (colon > 0) {
                        val value = trimmedLine.substring(colon + 1).trim()
                        when {
                            (upper.startsWith("FN:") || upper.startsWith("FN;")) && value.isNotEmpty() -> {
                                name = value
                            }
                            (upper.startsWith("N:") || upper.startsWith("N;")) && name == null && value.isNotEmpty() -> {
                                name = value.split(';').filter { it.isNotBlank() }.joinToString(" ")
                            }
                            (upper.startsWith("TEL:") || upper.startsWith("TEL;")) && phone == null && value.isNotEmpty() -> {
                                phone = value
                            }
                        }
                    }
                }
            }
            return name to phone
        }

        private fun parseWifiFields(payload: String): Map<String, String> {
            val result = mutableMapOf<String, String>()
            var i = 5 // Skip "WIFI:"
            val len = payload.length
            while (i < len) {
                while (i < len && payload[i] == ';') i++
                if (i >= len) break

                val keyStart = i
                var colonIdx = -1
                while (i < len && payload[i] != ';') {
                    if (payload[i] == ':' && colonIdx < 0) {
                        colonIdx = i
                        i++
                        break
                    }
                    i++
                }
                if (colonIdx < 0) {
                    continue
                }

                val key = payload.substring(keyStart, colonIdx).trim().uppercase(Locale.US)
                val valueBuilder = StringBuilder()
                while (i < len) {
                    val ch = payload[i]
                    if (ch == '\\' && i + 1 < len) {
                        valueBuilder.append(payload[i + 1])
                        i += 2
                    } else if (ch == ';') {
                        i++
                        break
                    } else {
                        valueBuilder.append(ch)
                        i++
                    }
                }
                if (key.isNotEmpty() && !result.containsKey(key)) {
                    result[key] = valueBuilder.toString()
                }
            }
            return result
        }
    }
}
