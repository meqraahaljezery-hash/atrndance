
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

    private var inputBuffer: ByteBuffer? = null
    private var pixelBuffer: IntArray? = null
    private var outputBuffer: Array<FloatArray>? = null

    private var inputWidth: Int = DEFAULT_INPUT_SIZE
    private var inputHeight: Int = DEFAULT_INPUT_SIZE
    private var embeddingDim: Int = EMBEDDING_DIMENSION

    @Volatile
    var loadError: String? = null
        private set

    val isReady: Boolean
        get() = synchronized(inferenceLock) {
            interpreter != null
        }

    init {
        try {
            val modelBuffer = loadModelFile(
                context.applicationContext,
                MODEL_FILE_NAME
            )

            val options = Interpreter.Options().apply {
                setNumThreads(4)
            }

            val tflite = Interpreter(modelBuffer, options)

            try {
                val inputTensor = tflite.getInputTensor(0)
                val inputShape = inputTensor.shape()

                if (
                    inputTensor.dataType() != DataType.FLOAT32 ||
                    inputShape.size != 4 ||
                    inputShape[0] != 1 ||
                    inputShape[3] != 3
                ) {
                    throw IllegalStateException(
                        "شكل مدخلات النموذج غير مدعوم: ${inputShape.contentToString()}"
                    )
                }

                inputHeight = inputShape[1]
                inputWidth = inputShape[2]

                val outputTensor = tflite.getOutputTensor(0)
                val outputShape = outputTensor.shape()

                if (
                    outputTensor.dataType() != DataType.FLOAT32 ||
                    outputShape.size != 2 ||
                    outputShape[0] != 1 ||
                    outputShape[1] <= 0
                ) {
                    throw IllegalStateException(
                        "شكل مخرجات النموذج غير مدعوم: ${outputShape.contentToString()}"
                    )
                }

                embeddingDim = outputShape[1]

                if (embeddingDim != EMBEDDING_DIMENSION) {
                    throw IllegalStateException(
                        "بُعد المتجه في النموذج ($embeddingDim) لا يطابق المطلوب ($EMBEDDING_DIMENSION)"
                    )
                }

                // تخصيص الذاكرة مرة واحدة وإعادة استخدامها.
                inputBuffer = ByteBuffer.allocateDirect(
                    4 * inputWidth * inputHeight * 3
                ).order(ByteOrder.nativeOrder())

                pixelBuffer = IntArray(inputWidth * inputHeight)

                outputBuffer = Array(1) {
                    FloatArray(embeddingDim)
                }

                interpreter = tflite
                loadError = null

            } catch (e: Exception) {
                tflite.close()
                throw e
            }

        } catch (e: Exception) {
            interpreter = null
            loadError = e.localizedMessage
                ?: "تعذر تحميل نموذج MobileFaceNet.tflite من مجلد assets"
        }
    }

    private fun loadModelFile(
        context: Context,
        assetName: String
    ): MappedByteBuffer {

        context.assets.openFd(assetName).use { fileDescriptor ->

            FileInputStream(
                fileDescriptor.fileDescriptor
            ).use { inputStream ->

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

        return synchronized(inferenceLock) {

            val activeInterpreter = interpreter
                ?: return@synchronized Result.failure(
                    IllegalStateException(
                        loadError ?: "نموذج MobileFaceNet.tflite غير محمّل"
                    )
                )

            if (faceBitmap.isRecycled) {
                return@synchronized Result.failure(
                    IllegalArgumentException("صورة الوجه غير صالحة")
                )
            }

            runCatching {

                val buffer = inputBuffer
                    ?: error("ذاكرة الإدخال غير جاهزة")

                val pixels = pixelBuffer
                    ?: error("ذاكرة الصور غير جاهزة")

                val output = outputBuffer
                    ?: error("ذاكرة المخرجات غير جاهزة")

                val resized = if (
                    faceBitmap.width == inputWidth &&
                    faceBitmap.height == inputHeight
                ) {
                    faceBitmap
                } else {
                    Bitmap.createScaledBitmap(
                        faceBitmap,
                        inputWidth,
                        inputHeight,
                        true
                    )
                }

                try {
                    // إعادة استخدام الذاكرة بدلاً من تخصيص Buffer جديد.
                    convertBitmapToFloatBuffer(
                        resized,
                        buffer,
                        pixels
                    )

                    activeInterpreter.run(buffer, output)

                    // إرجاع نسخة مستقلة حتى لا تتغير البصمة
                    // عند معالجة الوجه التالي.
                    l2Normalize(output[0])

                } finally {
                    if (
                        resized !== faceBitmap &&
                        !resized.isRecycled
                    ) {
                        resized.recycle()
                    }
                }
            }
        }
    }

    private fun convertBitmapToFloatBuffer(
        bitmap: Bitmap,
        buffer: ByteBuffer,
        pixels: IntArray
    ) {

        bitmap.getPixels(
            pixels,
            0,
            inputWidth,
            0,
            0,
            inputWidth,
            inputHeight
        )

        buffer.clear()

        for (pixel in pixels) {

            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF

            // الحفاظ على التطبيع الأصلي [-1, 1].
            buffer.putFloat(
                (r - IMAGE_MEAN) / IMAGE_STD
            )

            buffer.putFloat(
                (g - IMAGE_MEAN) / IMAGE_STD
            )

            buffer.putFloat(
                (b - IMAGE_MEAN) / IMAGE_STD
            )
        }

        buffer.rewind()
    }

    override fun close() {

        synchronized(inferenceLock) {

            interpreter?.close()
            interpreter = null

            inputBuffer = null
            pixelBuffer = null
            outputBuffer = null
        }
    }

    companion object {

        const val MODEL_FILE_NAME = "MobileFaceNet.tflite"

        const val DEFAULT_INPUT_SIZE = 112

        const val EMBEDDING_DIMENSION = 192

        const val SIMILARITY_THRESHOLD = 0.75f

        private const val IMAGE_MEAN = 127.5f
        private const val IMAGE_STD = 128.0f

        fun l2Normalize(
            embedding: FloatArray
        ): FloatArray {

            var sumSq = 0.0

            for (value in embedding) {
                sumSq += (value * value).toDouble()
            }

            val norm = sqrt(sumSq).toFloat()

            if (norm <= 1e-12f) {
                return embedding.copyOf()
            }

            val normalized = FloatArray(embedding.size)

            for (i in embedding.indices) {
                normalized[i] = embedding[i] / norm
            }

            return normalized
        }

        fun cosineSimilarity(
            first: FloatArray,
            second: FloatArray
        ): Float {

            if (
                first.isEmpty() ||
                first.size != second.size
            ) {
                return 0f
            }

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

            if (denominator <= 1e-12) {
                return 0f
            }

            return (dot / denominator)
                .toFloat()
                .coerceIn(-1f, 1f)
        }
    }
}
