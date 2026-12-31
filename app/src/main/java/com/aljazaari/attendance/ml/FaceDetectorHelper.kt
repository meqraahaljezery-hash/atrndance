
package com.aljazaari.attendance.ml

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class FaceDetectorHelper : Closeable {

    private val closed = AtomicBoolean(false)

    private val accurateDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(
                FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE
            )
            .setLandmarkMode(
                FaceDetectorOptions.LANDMARK_MODE_NONE
            )
            .setClassificationMode(
                FaceDetectorOptions.CLASSIFICATION_MODE_NONE
            )
            .setMinFaceSize(0.15f)
            .build()

        FaceDetection.getClient(options)
    }

    private val fastMultiFaceDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(
                FaceDetectorOptions.PERFORMANCE_MODE_FAST
            )
            .setLandmarkMode(
                FaceDetectorOptions.LANDMARK_MODE_NONE
            )
            .setClassificationMode(
                FaceDetectorOptions.CLASSIFICATION_MODE_NONE
            )
            .setMinFaceSize(0.10f)
            .build()

        FaceDetection.getClient(options)
    }

    suspend fun detectFaces(
        bitmap: Bitmap,
        highAccuracy: Boolean
    ): List<Face> {

        check(!closed.get()) {
            "FaceDetectorHelper has been closed"
        }

        val detector = if (highAccuracy) {
            accurateDetector
        } else {
            fastMultiFaceDetector
        }

        val inputImage = InputImage.fromBitmap(bitmap, 0)

        return suspendCancellableCoroutine { continuation ->

            detector.process(inputImage)
                .addOnSuccessListener { faces ->

                    if (continuation.isActive) {
                        continuation.resume(faces)
                    }
                }
                .addOnFailureListener { exception ->

                    if (continuation.isActive) {
                        continuation.resumeWithException(exception)
                    }
                }
        }
    }

    fun imageProxyToUprightBitmap(
        imageProxy: ImageProxy,
        isFrontCamera: Boolean
    ): Bitmap {

        val rawBitmap = imageProxy.toBitmap()

        val rotationDegrees =
            imageProxy.imageInfo.rotationDegrees

        if (rotationDegrees == 0 && !isFrontCamera) {
            return rawBitmap
        }

        val matrix = Matrix()

        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }

        if (isFrontCamera) {
            matrix.postScale(-1f, 1f)
        }

        return try {

            Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                matrix,
                false
            ).also { transformed ->

                if (transformed !== rawBitmap) {
                    rawBitmap.recycle()
                }
            }

        } catch (e: Exception) {

            if (!rawBitmap.isRecycled) {
                rawBitmap.recycle()
            }

            throw e
        }
    }

    fun cropFaceBitmap(
        source: Bitmap,
        boundingBox: Rect,
        marginRatio: Float = 0.08f
    ): Bitmap? {

        if (source.isRecycled || source.width <= 0 || source.height <= 0) {
            return null
        }

        val padX =
            (boundingBox.width() * marginRatio).toInt()

        val padY =
            (boundingBox.height() * marginRatio).toInt()

        val left = (boundingBox.left - padX)
            .coerceIn(0, source.width - 1)

        val top = (boundingBox.top - padY)
            .coerceIn(0, source.height - 1)

        val right = (boundingBox.right + padX)
            .coerceIn(left + 1, source.width)

        val bottom = (boundingBox.bottom + padY)
            .coerceIn(top + 1, source.height)

        val width = right - left
        val height = bottom - top

        if (width < 40 || height < 40) {
            return null
        }

        return try {
            Bitmap.createBitmap(
                source,
                left,
                top,
                width,
                height
            )
        } catch (_: Exception) {
            null
        }
    }

    override fun close() {

        if (!closed.compareAndSet(false, true)) {
            return
        }

        if (accurateDetectorInitialized()) {
            accurateDetector.close()
        }

        if (fastDetectorInitialized()) {
            fastMultiFaceDetector.close()
        }
    }

    private fun accurateDetectorInitialized(): Boolean {
        return try {
            accurateDetector
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun fastDetectorInitialized(): Boolean {
        return try {
            fastMultiFaceDetector
            true
        } catch (_: Exception) {
            false
        }
    }
}
