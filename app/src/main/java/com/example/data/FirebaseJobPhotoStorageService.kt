package com.example.data

import android.util.Log
import com.example.domain.JobPhotoCompressor
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.io.File

private const val PHOTO_STORAGE_TAG = "JobPhotoStorage"

data class PhotoStorageUploadOutcome(
    val storagePath: String,
    val downloadUrl: String?,
    val uploadedToStorage: Boolean,
    val diagnosticMessage: String? = null
)

/**
 * Handles compressed job-site photo uploads and cleanup in Firebase Storage under
 * `companies/{companyId}/jobs/{jobId}/photos/{photoId}.jpg`.
 */
class FirebaseJobPhotoStorageService {

    private fun storageOrNull(): FirebaseStorage? = runCatching {
        FirebaseStorage.getInstance()
    }.onFailure { err ->
        Log.w(PHOTO_STORAGE_TAG, "Firebase Storage unavailable: ${err.message}")
    }.getOrNull()

    suspend fun uploadCompressedPhoto(
        companyId: String,
        estimateLocalId: Long,
        photoDocId: String,
        jpegBytes: ByteArray,
        uploadedByUid: String,
        uploadedByName: String,
        lineItemLocalId: Long?,
        caption: String
    ): PhotoStorageUploadOutcome {
        val storagePath = JobPhotoCompressor.buildFirebaseStoragePath(
            companyId = companyId,
            estimateLocalId = estimateLocalId,
            photoDocId = photoDocId
        )
        val storage = storageOrNull() ?: return PhotoStorageUploadOutcome(
            storagePath = storagePath,
            downloadUrl = null,
            uploadedToStorage = false,
            diagnosticMessage = "Firebase Storage is not initialized on this project."
        )

        return try {
            val ref = storage.reference.child(storagePath)
            val metadata = StorageMetadata.Builder()
                .setContentType("image/jpeg")
                .setCustomMetadata("companyId", companyId.take(128))
                .setCustomMetadata("jobId", CloudDocIds.activeJobDocId(estimateLocalId))
                .setCustomMetadata("uploadedByUid", uploadedByUid.take(128))
                .setCustomMetadata("uploadedByName", uploadedByName.take(120))
                .apply {
                    if (lineItemLocalId != null) {
                        setCustomMetadata("lineItemLocalId", lineItemLocalId.toString())
                    }
                    if (caption.isNotBlank()) {
                        setCustomMetadata("caption", caption.trim().take(240))
                    }
                }
                .build()

            ref.putBytes(jpegBytes, metadata).await()
            val downloadUrl = ref.downloadUrl.await().toString()
            PhotoStorageUploadOutcome(
                storagePath = storagePath,
                downloadUrl = downloadUrl,
                uploadedToStorage = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(PHOTO_STORAGE_TAG, "Firebase Storage upload skipped/failed at $storagePath: ${e.message}")
            PhotoStorageUploadOutcome(
                storagePath = storagePath,
                downloadUrl = null,
                uploadedToStorage = false,
                diagnosticMessage = e.localizedMessage ?: "Firebase Storage upload unavailable"
            )
        }
    }

    suspend fun uploadCompressedPhotoFile(
        companyId: String,
        estimateLocalId: Long,
        photoDocId: String,
        localFilePath: String,
        uploadedByUid: String,
        uploadedByName: String,
        lineItemLocalId: Long?,
        caption: String
    ): PhotoStorageUploadOutcome {
        val file = File(localFilePath)
        val bytes = if (file.exists() && file.isFile && file.length() > 0L) {
            JobPhotoCompressor.readCompressedBytesFromFile(localFilePath)
        } else null
        if (bytes == null) {
            val path = JobPhotoCompressor.buildFirebaseStoragePath(companyId, estimateLocalId, photoDocId)
            return PhotoStorageUploadOutcome(
                storagePath = path,
                downloadUrl = null,
                uploadedToStorage = false,
                diagnosticMessage = "Local photo file not found for upload."
            )
        }
        return uploadCompressedPhoto(
            companyId = companyId,
            estimateLocalId = estimateLocalId,
            photoDocId = photoDocId,
            jpegBytes = bytes,
            uploadedByUid = uploadedByUid,
            uploadedByName = uploadedByName,
            lineItemLocalId = lineItemLocalId,
            caption = caption
        )
    }

    suspend fun deletePhoto(storagePath: String) {
        if (storagePath.isBlank()) return
        val storage = storageOrNull() ?: return
        try {
            storage.reference.child(storagePath).delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(PHOTO_STORAGE_TAG, "Firebase Storage delete ignored for $storagePath: ${e.message}")
        }
    }
}
