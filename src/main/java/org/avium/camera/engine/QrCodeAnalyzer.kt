/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.util.EnumMap
import java.util.Locale

class QrCodeAnalyzer(
    private val onQrDetected: (QrScanResult) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java)
        hints[DecodeHintType.POSSIBLE_FORMATS] = listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.AZTEC,
            BarcodeFormat.PDF_417,
            BarcodeFormat.EAN_13,
            BarcodeFormat.EAN_8,
            BarcodeFormat.UPC_A,
            BarcodeFormat.CODE_128,
        )
        hints[DecodeHintType.TRY_HARDER] = true
        setHints(hints)
    }

    @Volatile
    private var lastAnalyzeTimeMs = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastAnalyzeTimeMs < ANALYZE_INTERVAL_MS) return
            lastAnalyzeTimeMs = now

            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0 || image.planes.isEmpty()) return

            val yPlane = image.planes[0]
            val yBytes = extractTightYPlane(yPlane, width, height)
            if (yBytes.size < width * height) return

            val result = decodeBuffer(yBytes, width, height)
                ?: decodeBuffer(rotate90Clockwise(yBytes, width, height), height, width)

            if (result != null && result.text.isNotBlank()) {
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
        private const val ANALYZE_INTERVAL_MS = 220L

        fun parseQrPayload(raw: String, formatName: String): QrScanResult {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true) -> {
                    QrScanResult(trimmed, formatName, QrContentType.URL)
                }
                trimmed.startsWith("WIFI:", ignoreCase = true) -> {
                    val fields = parseWifiFields(trimmed)
                    val ssid = fields["S"]?.takeIf { it.isNotEmpty() }
                    val pass = fields["P"]?.takeIf { it.isNotEmpty() }
                    QrScanResult(
                        rawValue = trimmed,
                        formatName = formatName,
                        type = QrContentType.WIFI,
                        wifiSsid = ssid,
                        wifiPassword = pass,
                    )
                }
                trimmed.startsWith("mailto:", ignoreCase = true) -> {
                    QrScanResult(trimmed, formatName, QrContentType.EMAIL)
                }
                trimmed.startsWith("tel:", ignoreCase = true) -> {
                    QrScanResult(trimmed, formatName, QrContentType.PHONE)
                }
                trimmed.startsWith("geo:", ignoreCase = true) -> {
                    QrScanResult(trimmed, formatName, QrContentType.GEO)
                }
                else -> QrScanResult(trimmed, formatName, QrContentType.TEXT)
            }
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
