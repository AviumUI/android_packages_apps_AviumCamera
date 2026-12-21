/*
 * Copyright (C) 2026 The AviumUI Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.camera.engine

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class GalleryRepository(private val context: Context) {

    suspend fun loadLatestMedia(): MediaThumbnail? = withContext(Dispatchers.IO) {
        val latestImage = queryLatestItem(
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
        )
        val latestVideo = queryLatestItem(
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true,
        )

        val chosen = listOfNotNull(latestImage, latestVideo)
            .maxByOrNull { it.dateAdded } ?: return@withContext null

        loadThumbnailForUri(chosen.uri, chosen.isVideo)
    }

    suspend fun loadThumbnailForUri(uri: Uri, isVideo: Boolean): MediaThumbnail? =
        withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(256, 256), null)
            }.getOrNull() ?: loadThumbnailFallback(uri, isVideo) ?: return@withContext null
            MediaThumbnail(uri = uri, bitmap = bitmap, isVideo = isVideo)
        }

    private fun loadThumbnailFallback(uri: Uri, isVideo: Boolean): Bitmap? {
        return if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            decodeOrientedUriBitmap(uri, maxDimension = 256)
        }
    }

    suspend fun decodeBitmapForQr(uri: Uri, maxDimension: Int = 1600): Bitmap? =
        withContext(Dispatchers.IO) {
            decodeOrientedUriBitmap(uri, maxDimension = maxDimension)
        }

    private fun decodeOrientedUriBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@runCatching null

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { exifStream ->
                    ExifInterface(exifStream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

            applyExifOrientation(raw, orientation)
        }.getOrNull()
    }

    suspend fun decodeOrientedBitmap(file: File, maxDimension: Int = 1920): Bitmap? =
        withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@withContext null

            val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
            val orientation = exif?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            ) ?: ExifInterface.ORIENTATION_NORMAL

            applyExifOrientation(raw, orientation)
        }

    private fun applyExifOrientation(raw: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return raw
        }

        return runCatching {
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated != raw) raw.recycle()
            rotated
        }.getOrDefault(raw)
    }

    suspend fun extractVideoPreview(file: File): Pair<Bitmap?, Long> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            frame to duration
        } catch (_: Throwable) {
            null to 0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun buildGalleryIntent(media: MediaThumbnail, isSecureMode: Boolean = false): Intent? {
        val mime = if (media.isVideo) "video/*" else "image/*"
        val pm = context.packageManager
        if (isSecureMode) {
            val secureCandidate = Intent(ACTION_PROVIDER_REVIEW_SECURE).apply {
                setDataAndType(media.uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return if (secureCandidate.resolveActivity(pm) != null) secureCandidate else null
        }

        val preferredActions = listOf(
            ACTION_CAMERA_REVIEW,
            ACTION_PROVIDER_REVIEW,
            Intent.ACTION_VIEW,
        )
        for (action in preferredActions) {
            val candidate = Intent(action).apply {
                setDataAndType(media.uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (action == Intent.ACTION_VIEW || candidate.resolveActivity(pm) != null) {
                return candidate
            }
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(media.uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        private const val ACTION_CAMERA_REVIEW = "com.android.camera.action.REVIEW"
        private const val ACTION_PROVIDER_REVIEW = "android.provider.action.REVIEW"
        private const val ACTION_PROVIDER_REVIEW_SECURE = "android.provider.action.REVIEW_SECURE"
    }

    private data class MediaEntry(val uri: Uri, val dateAdded: Long, val isVideo: Boolean)

    private fun queryLatestItem(collection: Uri, isVideo: Boolean): MediaEntry? {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        val queryArgs = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.IS_PENDING} = 0",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SORT_COLUMNS,
                arrayOf(MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns._ID),
            )
            putInt(
                ContentResolver.QUERY_ARG_SORT_DIRECTION,
                ContentResolver.QUERY_SORT_DIRECTION_DESCENDING,
            )
            putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
        }
        return runCatching {
            context.contentResolver.query(collection, projection, queryArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    val dateAdded = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED))
                    MediaEntry(ContentUris.withAppendedId(collection, id), dateAdded, isVideo)
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
