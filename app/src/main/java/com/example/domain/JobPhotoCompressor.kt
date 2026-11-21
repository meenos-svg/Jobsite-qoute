package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import com.example.data.CloudDocIds
import com.example.data.ProjectPhotoEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressedJobPhotoResult(
    val localFilePath: String,
    val jpegBytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    val sizeBytes: Long,
    val thumbnailBase64: String
)

/**
 * Client-side photo compression & path utilities for job-site photo attachments and Gemini AI
 * multimodal scope extraction.
 *
 * Enforces max 1024px on the longest side and JPEG quality 75 (0.75), stepping quality down
 * gracefully if a high-detail photo still exceeds ~250 KB so uploads and AI payloads stay fast
 * on mobile networks.
 */
object JobPhotoCompressor {

    const val MAX_LONGEST_SIDE_PX: Int = 1024
    const val MAX_WIDTH_PX: Int = MAX_LONGEST_SIDE_PX
    const val MAX_HEIGHT_GUARD_PX: Int = MAX_LONGEST_SIDE_PX
    const val JPEG_QUALITY: Int = 75 // 0.75 quality
    const val MAX_TARGET_BYTES_PER_PHOTO: Int = 250_000 // ~250 KB cap per photo
    const val THUMBNAIL_MAX_WIDTH_PX: Int = 360
    const val THUMBNAIL_JPEG_QUALITY: Int = 62
    const val MAX_THUMBNAIL_BASE64_CHARS: Int = 72_000

    /**
     * Pure-Kotlin dimension calculator ensuring the longest side (width OR height) never exceeds
     * [maxLongestSidePx] while preserving aspect ratio and never upscaling smaller images.
     */
    fun computeScaledDimensions(
        originalWidth: Int,
        originalHeight: Int,
        maxWidthPx: Int = MAX_LONGEST_SIDE_PX,
        maxHeightGuardPx: Int = MAX_HEIGHT_GUARD_PX
    ): Pair<Int, Int> {
        if (originalWidth <= 0 || originalHeight <= 0) return 0 to 0
        var targetW = originalWidth.toDouble()
        var targetH = originalHeight.toDouble()

        if (targetW > maxWidthPx) {
            val scale = maxWidthPx.toDouble() / targetW
            targetW = maxWidthPx.toDouble()
            targetH *= scale
        }
        if (targetH > maxHeightGuardPx) {
            val scale = maxHeightGuardPx.toDouble() / targetH
            targetH = maxHeightGuardPx.toDouble()
            targetW *= scale
        }

        return targetW.roundToInt().coerceAtLeast(1) to targetH.roundToInt().coerceAtLeast(1)
    }

    /**
     * Canonical Firebase Storage object path:
     * `companies/{companyId}/jobs/{jobId}/photos/{photoId}.jpg`
     */
    fun buildFirebaseStoragePath(
        companyId: String,
        estimateLocalId: Long,
        photoDocId: String
    ): String {
        val safeCompany = companyId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val jobId = CloudDocIds.activeJobDocId(estimateLocalId)
        val safePhoto = photoDocId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "photo" }
        return "companies/$safeCompany/jobs/$jobId/photos/$safePhoto.jpg"
    }

    /**
     * Resolves the best available Coil image model for a [ProjectPhotoEntity]:
     * 1. Local compressed JPEG file on disk (zero latency & offline-ready)
     * 2. Firebase Storage HTTPS downloadUrl (full cloud image synced across crew)
     * 3. Compact Base64 JPEG preview bytes synced in Firestore (resilient fallback)
     */
    fun resolveImageModel(photo: ProjectPhotoEntity): Any? {
        if (photo.filePath.isNotBlank()) {
            val localFile = File(photo.filePath)
            if (localFile.exists() && localFile.isFile && localFile.length() > 0L) {
                return localFile
            }
        }
        if (photo.downloadUrl.isNotBlank()) {
            return photo.downloadUrl
        }
        if (photo.thumbnailBase64.isNotBlank()) {
            return runCatching {
                Base64.decode(photo.thumbnailBase64, Base64.DEFAULT)
            }.getOrNull()
        }
        return null
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
            else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }

    /**
     * Decodes [uri] with EXIF orientation correction, scales down to max 1024px on its longest side,
     * compresses as JPEG at quality 75 (0.75) capped under ~250 KB, saves to
     * `filesDir/project_gallery_photos`, and generates a compact Base64 preview thumbnail.
     */
    fun compressAndSaveFromUri(
        context: Context,
        uri: Uri,
        estimateId: Long,
        remotePhotoId: String
    ): CompressedJobPhotoResult? = runCatching {
        val rotationDegrees = readExifRotationDegrees(context, uri)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@runCatching null

        val sampleSize = calculateInSampleSize(
            width = boundsOpts.outWidth,
            height = boundsOpts.outHeight,
            targetMax = MAX_LONGEST_SIDE_PX
        )
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@runCatching null

        val finalBitmap = orientAndScaleBitmap(decoded, rotationDegrees, MAX_LONGEST_SIDE_PX)
        val jpegBytes = compressBitmapToJpegUnderLimit(
            bitmap = finalBitmap,
            initialQuality = JPEG_QUALITY,
            maxBytes = MAX_TARGET_BYTES_PER_PHOTO
        )

        val dir = File(context.filesDir, "project_gallery_photos").apply { mkdirs() }
        val safeName = remotePhotoId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "photo" }
        val outFile = File(dir, "job_${estimateId}_${safeName}.jpg")
        FileOutputStream(outFile).use { fos ->
            fos.write(jpegBytes)
        }

        val thumbBase64 = buildCompactThumbnailBase64(finalBitmap)
        val finalW = finalBitmap.width
        val finalH = finalBitmap.height
        finalBitmap.recycle()

        CompressedJobPhotoResult(
            localFilePath = outFile.absolutePath,
            jpegBytes = jpegBytes,
            widthPx = finalW,
            heightPx = finalH,
            sizeBytes = jpegBytes.size.toLong(),
            thumbnailBase64 = thumbBase64
        )
    }.getOrNull()

    /**
     * Resizes and compresses a local photo file to max 1024px on its longest side at 0.75 JPEG
     * quality (and <= ~250 KB) before encoding for Gemini multimodal scope extraction.
     */
    fun compressFileForAi(
        filePath: String,
        maxLongestSidePx: Int = MAX_LONGEST_SIDE_PX,
        quality: Int = JPEG_QUALITY,
        maxBytes: Int = MAX_TARGET_BYTES_PER_PHOTO
    ): ByteArray? = runCatching {
        val file = File(filePath)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return@runCatching null

        val rotationDegrees = readExifRotationDegreesFromFile(file)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@runCatching null

        val sampleSize = calculateInSampleSize(
            width = boundsOpts.outWidth,
            height = boundsOpts.outHeight,
            targetMax = maxLongestSidePx
        )
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@runCatching null

        val finalBitmap = orientAndScaleBitmap(decoded, rotationDegrees, maxLongestSidePx)
        try {
            compressBitmapToJpegUnderLimit(
                bitmap = finalBitmap,
                initialQuality = quality,
                maxBytes = maxBytes
            )
        } finally {
            finalBitmap.recycle()
        }
    }.getOrNull()

    /**
     * Resizes and compresses raw photo bytes (e.g. downloaded from Firebase Storage or decoded
     * from a synced thumbnail) to max 1024px on the longest side at 0.75 JPEG quality (<= ~250 KB).
     */
    fun compressBytesForAi(
        rawBytes: ByteArray,
        maxLongestSidePx: Int = MAX_LONGEST_SIDE_PX,
        quality: Int = JPEG_QUALITY,
        maxBytes: Int = MAX_TARGET_BYTES_PER_PHOTO
    ): ByteArray? = runCatching {
        if (rawBytes.isEmpty()) return@runCatching null
        val rotationDegrees = readExifRotationDegreesFromBytes(rawBytes)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@runCatching null

        val sampleSize = calculateInSampleSize(
            width = boundsOpts.outWidth,
            height = boundsOpts.outHeight,
            targetMax = maxLongestSidePx
        )
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return@runCatching null

        val finalBitmap = orientAndScaleBitmap(decoded, rotationDegrees, maxLongestSidePx)
        try {
            compressBitmapToJpegUnderLimit(
                bitmap = finalBitmap,
                initialQuality = quality,
                maxBytes = maxBytes
            )
        } finally {
            finalBitmap.recycle()
        }
    }.getOrNull()

    /**
     * Compresses [bitmap] to JPEG starting at [initialQuality] (0.75 / 75) and gently stepping
     * down only if an unusually dense image still exceeds [maxBytes] (~250 KB).
     */
    fun compressBitmapToJpegUnderLimit(
        bitmap: Bitmap,
        initialQuality: Int = JPEG_QUALITY,
        maxBytes: Int = MAX_TARGET_BYTES_PER_PHOTO
    ): ByteArray {
        var quality = initialQuality.coerceIn(40, 95)
        var latestBytes = ByteArray(0)
        while (quality >= 45) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            latestBytes = out.toByteArray()
            if (latestBytes.size <= maxBytes || quality <= 45) {
                return latestBytes
            }
            quality -= 10
        }
        return latestBytes
    }

    /**
     * Reads an already-compressed local photo file for cloud upload retry or re-sync.
     */
    fun readCompressedBytesFromFile(filePath: String): ByteArray? = runCatching {
        val file = File(filePath)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return@runCatching null
        if (file.length() > 8L * 1024L * 1024L) return@runCatching null
        file.readBytes()
    }.getOrNull()

    private fun orientAndScaleBitmap(
        decoded: Bitmap,
        rotationDegrees: Float,
        maxLongestSidePx: Int
    ): Bitmap {
        val upright = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated != decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }

        val (targetW, targetH) = computeScaledDimensions(
            originalWidth = upright.width,
            originalHeight = upright.height,
            maxWidthPx = maxLongestSidePx,
            maxHeightGuardPx = maxLongestSidePx
        )
        return if (targetW > 0 && targetH > 0 && (targetW != upright.width || targetH != upright.height)) {
            val scaled = Bitmap.createScaledBitmap(upright, targetW, targetH, true)
            if (scaled != upright) upright.recycle()
            scaled
        } else {
            upright
        }
    }

    private fun buildCompactThumbnailBase64(source: Bitmap): String {
        val (thumbW, thumbH) = computeScaledDimensions(
            originalWidth = source.width,
            originalHeight = source.height,
            maxWidthPx = THUMBNAIL_MAX_WIDTH_PX,
            maxHeightGuardPx = THUMBNAIL_MAX_WIDTH_PX
        )
        val thumbBitmap = if (thumbW != source.width || thumbH != source.height) {
            Bitmap.createScaledBitmap(source, thumbW, thumbH, true)
        } else {
            source
        }
        return try {
            var quality = THUMBNAIL_JPEG_QUALITY
            var encoded = ""
            while (quality >= 30) {
                val out = ByteArrayOutputStream()
                thumbBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                if (b64.length <= MAX_THUMBNAIL_BASE64_CHARS) {
                    encoded = b64
                    break
                }
                quality -= 12
            }
            encoded
        } finally {
            if (thumbBitmap != source) {
                thumbBitmap.recycle()
            }
        }
    }

    private fun readExifRotationDegrees(context: Context, uri: Uri): Float = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            parseExifOrientation(ExifInterface(stream))
        } ?: 0f
    }.getOrDefault(0f)

    private fun readExifRotationDegreesFromFile(file: File): Float = runCatching {
        parseExifOrientation(ExifInterface(file.absolutePath))
    }.getOrDefault(0f)

    private fun readExifRotationDegreesFromBytes(bytes: ByteArray): Float = runCatching {
        ByteArrayInputStream(bytes).use { stream ->
            parseExifOrientation(ExifInterface(stream))
        }
    }.getOrDefault(0f)

    private fun parseExifOrientation(exif: ExifInterface): Float =
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }

    private fun calculateInSampleSize(width: Int, height: Int, targetMax: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while (largest / inSampleSize > targetMax * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }
}
