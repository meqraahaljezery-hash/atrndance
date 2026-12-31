package com.aljazaari.attendance.ml

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.sqrt

class FaceEmbeddingExtractor(context: Context) : Closeable {

    private val inferenceLock = Any()
    private var interpreter: Interpreter? = null

    private var inputWidth: Int = DEFAULT_INPUT_SIZE
    private var inputHeight: Int = DEFAULT_INPUT_SIZE
    private var embeddingDim: Int = EMBEDDING_DIMENSION

    var loadError: String? = null
        private set

    val isReady: Boolean
        get() = interpreter != null

    init {
        try {
            val modelBuffer = loadModelFile(context, MODEL_FILE_NAME)
            val options = Interpreter.Options().apply {
                setNumThreads(4)
            }
            val tflite = Interpreter(modelBuffer, options)

            val inputTensor = tflite.getInputTensor(0)
            val inputShape = inputTensor.shape()
            if (inputTensor.dataType() != DataType.FLOAT32) {
                tflite.close()
                throw IllegalStateException("النموذج يجب أن يقبل مدخلات من نوع FLOAT32")
            }
            if (inputShape.size != 4 || inputShape[3] != 3) {
                tflite.close()
                throw IllegalStateException("شكل مدخلات النموذج غير مدعوم: ${inputShape.contentToString()}")
            }
            inputHeight = inputShape[1]
            inputWidth = inputShape[2]

            val outputTensor = tflite.getOutputTensor(0)
            val outputShape = outputTensor.shape()
            if (outputShape.size != 2 || outputShape[1] <= 0) {
                tflite.close()
                throw IllegalStateException("شكل مخرجات النموذج غير مدعوم: ${outputShape.contentToString()}")
            }
            embeddingDim = outputShape[1]
            if (embeddingDim != EMBEDDING_DIMENSION) {
                tflite.close()
                throw IllegalStateException(
                    "بُعد المتجه في النموذج ($embeddingDim) لا يطابق المطلوب ($EMBEDDING_DIMENSION)"
                )
            }

            interpreter = tflite
            loadError = null
        } catch (e: Exception) {
            interpreter = null
            loadError = e.localizedMessage ?: "تعذر تحميل نموذج MobileFaceNet.tflite من مجلد assets"
        }
    }

    private fun loadModelFile(context: Context, assetName: String): MappedByteBuffer {
        context.assets.openFd(assetName).use { fileDescriptor ->
            FileInputStream(fileDescriptor.fileDescriptor).use { inputStream ->
                val fileChannel = inputStream.channel
                return fileChannel.map(
                    FileChannel.MapMode.READ_ONLY,
                    fileDescriptor.startOffset,
                    fileDescriptor.declaredLength
                )
            }
        }
    }

    fun extractEmbedding(faceBitmap: Bitmap): Result<FloatArray> {
        val activeInterpreter = interpreter
            ?: return Result.failure(
                IllegalStateException(
                    loadError ?: "نموذج MobileFaceNet.tflite غير محمّل"
                )
            )

        return runCatching {
            val resized = if (faceBitmap.width == inputWidth && faceBitmap.height == inputHeight) {
                faceBitmap
            } else {
                Bitmap.createScaledBitmap(faceBitmap, inputWidth, inputHeight, true)
            }

            val inputBuffer = convertBitmapToFloatBuffer(resized)
            if (resized !== faceBitmap) {
                resized.recycle()
            }

            val output = Array(1) { FloatArray(embeddingDim) }
            synchronized(inferenceLock) {
                activeInterpreter.run(inputBuffer, output)
            }

            l2Normalize(output[0])
        }
    }

    private fun convertBitmapToFloatBuffer(bitmap: Bitmap): ByteBuffer {
        val bufferSize = 4 * inputWidth * inputHeight * 3
        val byteBuffer = ByteBuffer.allocateDirect(bufferSize).order(ByteOrder.nativeOrder())
        val pixels = IntArray(inputWidth * inputHeight)
        bitmap.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)

        for (pixel in pixels) {
            val r = ((pixel shr 16) and 0xFF)
            val g = ((pixel shr 8) and 0xFF)
            val b = (pixel and 0xFF)

            // تطبيع قياسي لنموذج MobileFaceNet إلى المدى [-1, 1]
            byteBuffer.putFloat((r - IMAGE_MEAN) / IMAGE_STD)
            byteBuffer.putFloat((g - IMAGE_MEAN) / IMAGE_STD)
            byteBuffer.putFloat((b - IMAGE_MEAN) / IMAGE_STD)
        }
        byteBuffer.rewind()
        return byteBuffer
    }

    override fun close() {
        synchronized(inferenceLock) {
            interpreter?.close()
            interpreter = null
        }
    }

    companion object {
        const val MODEL_FILE_NAME = "MobileFaceNet.tflite"
        const val DEFAULT_INPUT_SIZE = 112
        const val EMBEDDING_DIMENSION = 192
        const val SIMILARITY_THRESHOLD = 0.75f

        private const val IMAGE_MEAN = 127.5f
        private const val IMAGE_STD = 128.0f

        fun l2Normalize(embedding: FloatArray): FloatArray {
            var sumSq = 0.0
            for (value in embedding) {
                sumSq += (value * value).toDouble()
            }
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-12f) {
                return embedding
            }
            val normalized = FloatArray(embedding.size)
            for (i in embedding.indices) {
                normalized[i] = embedding[i] / norm
            }
            return normalized
        }

        fun cosineSimilarity(first: FloatArray, second: FloatArray): Float {
            if (first.isEmpty() || first.size != second.size) return 0f

            var dot = 0.0
            var normA = 0.0
            var normB = 0.0

            for (i in first.indices) {
                val a = first[i].toDouble()
                val b = second[i].toDouble()
                dot += a * b
                normA += a * a
                normB += b * b
            }

            val denominator = sqrt(normA) * sqrt(normB)
            if (denominator <= 1e-12) return 0f
            return (dot / denominator).toFloat().coerceIn(-1f, 1f)
        }
    }
}
