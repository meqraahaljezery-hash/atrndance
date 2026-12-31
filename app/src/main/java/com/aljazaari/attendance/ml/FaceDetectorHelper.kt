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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class FaceDetectorHelper : Closeable {

    private val accurateDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()
        FaceDetection.getClient(options)
    }

    private val fastMultiFaceDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.10f)
            .build()
        FaceDetection.getClient(options)
    }

    suspend fun detectFaces(bitmap: Bitmap, highAccuracy: Boolean): List<Face> {
        val detector = if (highAccuracy) accurateDetector else fastMultiFaceDetector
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

    fun imageProxyToUprightBitmap(imageProxy: ImageProxy, isFrontCamera: Boolean): Bitmap {
        val rawBitmap = imageProxy.toBitmap()
        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val matrix = Matrix()

        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (isFrontCamera) {
            matrix.postScale(-1f, 1f)
        }

        val transformed = Bitmap.createBitmap(
            rawBitmap,
            0,
            0,
            rawBitmap.width,
            rawBitmap.height,
            matrix,
            true
        )
        if (transformed !== rawBitmap) {
            rawBitmap.recycle()
        }
        return transformed
    }

    fun cropFaceBitmap(
        source: Bitmap,
        boundingBox: Rect,
        marginRatio: Float = 0.08f
    ): Bitmap? {
        val padX = (boundingBox.width() * marginRatio).toInt()
        val padY = (boundingBox.height() * marginRatio).toInt()

        val left = (boundingBox.left - padX).coerceIn(0, source.width - 1)
        val top = (boundingBox.top - padY).coerceIn(0, source.height - 1)
        val right = (boundingBox.right + padX).coerceIn(left + 1, source.width)
        val bottom = (boundingBox.bottom + padY).coerceIn(top + 1, source.height)

        val width = right - left
        val height = bottom - top

        if (width < 40 || height < 40) {
            return null
        }

        return Bitmap.createBitmap(source, left, top, width, height)
    }

    override fun close() {
        accurateDetector.close()
        fastMultiFaceDetector.close()
    }
}
