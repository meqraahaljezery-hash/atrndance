package com.aljazaari.attendance.viewmodel

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aljazaari.attendance.data.AttendanceDatabase
import com.aljazaari.attendance.data.AttendanceEntity
import com.aljazaari.attendance.data.StudentEntity
import com.aljazaari.attendance.ml.FaceDetectorHelper
import com.aljazaari.attendance.ml.FaceEmbeddingExtractor
import com.aljazaari.attendance.util.CsvExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecognizedFaceOverlay(
    val boundingBox: Rect,
    val imageWidth: Int,
    val imageHeight: Int,
    val label: String,
    val similarity: Float,
    val status: FaceOverlayStatus
)

enum class FaceOverlayStatus {
    NEWLY_MARKED,
    ALREADY_MARKED,
    UNKNOWN
}

data class RecognitionBanner(
    val studentName: String,
    val similarityPercent: Int,
    val alreadyMarked: Boolean,
    val timestampMillis: Long
)

data class MainUiState(
    val students: List<StudentEntity> = emptyList(),
    val attendanceRecords: List<AttendanceEntity> = emptyList(),
    val todayPresentCount: Int = 0,
    val isModelReady: Boolean = false,
    val modelError: String? = null
)

sealed interface CaptureFaceResult {
    data class Success(val embedding: FloatArray) : CaptureFaceResult
    data class Error(val message: String) : CaptureFaceResult
}

class StudentViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AttendanceDatabase.getInstance(application)
    private val studentDao = database.studentDao()
    private val attendanceDao = database.attendanceDao()

    private val faceDetectorHelper = FaceDetectorHelper()
    private val faceEmbeddingExtractor = FaceEmbeddingExtractor(application)

    private val dateKeyFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)

    private val _overlayFaces = MutableStateFlow<List<RecognizedFaceOverlay>>(emptyList())
    val overlayFaces: StateFlow<List<RecognizedFaceOverlay>> = _overlayFaces.asStateFlow()

    private val _lastBanner = MutableStateFlow<RecognitionBanner?>(null)
    val lastBanner: StateFlow<RecognitionBanner?> = _lastBanner.asStateFlow()

    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val todayKey: String
        get() = dateKeyFormatter.format(Date())

    val uiState: StateFlow<MainUiState> = combine(
        studentDao.observeAllStudents(),
        attendanceDao.observeAllAttendance()
    ) { students, records ->
        val currentDay = todayKey
        val todayCount = records.count { it.dateKey == currentDay }
        MainUiState(
            students = students,
            attendanceRecords = records,
            todayPresentCount = todayCount,
            isModelReady = faceEmbeddingExtractor.isReady,
            modelError = faceEmbeddingExtractor.loadError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(
            isModelReady = faceEmbeddingExtractor.isReady,
            modelError = faceEmbeddingExtractor.loadError
        )
    )

    val isModelReady: Boolean
        get() = faceEmbeddingExtractor.isReady

    val modelLoadError: String?
        get() = faceEmbeddingExtractor.loadError

    fun convertImageProxyToBitmap(imageProxy: ImageProxy, isFrontCamera: Boolean): Bitmap {
        return faceDetectorHelper.imageProxyToUprightBitmap(imageProxy, isFrontCamera)
    }

    suspend fun extractStudentEmbedding(bitmap: Bitmap): CaptureFaceResult =
        withContext(Dispatchers.Default) {
            try {
                if (!faceEmbeddingExtractor.isReady) {
                    return@withContext CaptureFaceResult.Error(
                        faceEmbeddingExtractor.loadError
                            ?: "ملف النموذج MobileFaceNet.tflite غير متاح في مجلد assets"
                    )
                }

                val faces = faceDetectorHelper.detectFaces(bitmap, highAccuracy = true)
                when {
                    faces.isEmpty() -> {
                        return@withContext CaptureFaceResult.Error(
                            "لم يتم اكتشاف أي وجه في الصورة، يرجى المحاولة في إضاءة واضحة"
                        )
                    }
                    faces.size > 1 -> {
                        return@withContext CaptureFaceResult.Error(
                            "تم اكتشاف أكثر من وجه، يرجى إظهار وجه واحد فقط"
                        )
                    }
                }

                val cropped = faceDetectorHelper.cropFaceBitmap(bitmap, faces.first().boundingBox)
                    ?: return@withContext CaptureFaceResult.Error(
                        "الوجه بعيد جداً أو خارج الإطار، يرجى الاقتراب قليلاً"
                    )

                val result = faceEmbeddingExtractor.extractEmbedding(cropped)
                if (cropped !== bitmap) {
                    cropped.recycle()
                }

                result.fold(
                    onSuccess = { embedding -> CaptureFaceResult.Success(embedding) },
                    onFailure = { error ->
                        CaptureFaceResult.Error(
                            error.localizedMessage ?: "حدث خطأ أثناء استخراج بصمة الوجه"
                        )
                    }
                )
            } catch (e: Exception) {
                CaptureFaceResult.Error(e.localizedMessage ?: "حدث خطأ أثناء معالجة الصورة")
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }

    fun registerStudent(
        name: String,
        registrationNumber: String,
        embedding: FloatArray,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanName = name.trim()
        val cleanRegNumber = registrationNumber.trim()

        if (cleanName.isEmpty()) {
            onError("يرجى إدخال اسم الطالب")
            return
        }
        if (cleanRegNumber.isEmpty()) {
            onError("يرجى إدخال رقم التسجيل")
            return
        }
        if (embedding.size != FaceEmbeddingExtractor.EMBEDDING_DIMENSION) {
            onError("بصمة الوجه غير صالحة، يرجى إعادة الالتقاط")
            return
        }

        viewModelScope.launch {
            try {
                val existing = withContext(Dispatchers.IO) {
                    studentDao.getStudentByRegistrationNumber(cleanRegNumber)
                }
                if (existing != null) {
                    onError("رقم التسجيل مستخدم مسبقاً لطالب آخر")
                    return@launch
                }

                val student = StudentEntity(
                    name = cleanName,
                    registrationNumber = cleanRegNumber,
                    embedding = embedding
                )
                withContext(Dispatchers.IO) {
                    studentDao.insertStudent(student)
                }
                onSuccess()
            } catch (e: SQLiteConstraintException) {
                onError("رقم التسجيل مستخدم مسبقاً لطالب آخر")
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "تعذر حفظ بيانات الطالب")
            }
        }
    }

    suspend fun analyzeFrameForAttendance(bitmap: Bitmap) = withContext(Dispatchers.Default) {
        _isAnalyzing.value = true
        try {
            if (!faceEmbeddingExtractor.isReady) {
                _overlayFaces.value = emptyList()
                return@withContext
            }

            val students = withContext(Dispatchers.IO) {
                studentDao.getAllStudents()
            }

            val faces = faceDetectorHelper.detectFaces(bitmap, highAccuracy = false)
            if (faces.isEmpty()) {
                _overlayFaces.value = emptyList()
                return@withContext
            }

            val overlays = mutableListOf<RecognizedFaceOverlay>()
            val currentDateKey = todayKey
            var latestBanner: RecognitionBanner? = null

            for (face in faces) {
                val cropped = faceDetectorHelper.cropFaceBitmap(bitmap, face.boundingBox) ?: continue
                val embeddingResult = faceEmbeddingExtractor.extractEmbedding(cropped)
                if (cropped !== bitmap) {
                    cropped.recycle()
                }

                val faceEmbedding = embeddingResult.getOrNull() ?: continue

                var bestStudent: StudentEntity? = null
                var bestSimilarity = -1f

                for (student in students) {
                    val similarity = FaceEmbeddingExtractor.cosineSimilarity(
                        faceEmbedding,
                        student.embedding
                    )
                    if (similarity > bestSimilarity) {
                        bestSimilarity = similarity
                        bestStudent = student
                    }
                }

                val matchedStudent = bestStudent
                if (matchedStudent != null && bestSimilarity > FaceEmbeddingExtractor.SIMILARITY_THRESHOLD) {
                    val similarityPercent = (bestSimilarity * 100f).toInt()
                    val existingRecord = withContext(Dispatchers.IO) {
                        attendanceDao.getRecordForStudentOnDate(matchedStudent.id, currentDateKey)
                    }

                    if (existingRecord == null) {
                        val now = System.currentTimeMillis()
                        val newRecord = AttendanceEntity(
                            studentId = matchedStudent.id,
                            studentName = matchedStudent.name,
                            registrationNumber = matchedStudent.registrationNumber,
                            timestamp = now,
                            dateKey = currentDateKey,
                            status = PRESENT_STATUS,
                            similarity = bestSimilarity
                        )
                        val insertedId = withContext(Dispatchers.IO) {
                            attendanceDao.insertAttendance(newRecord)
                        }
                        val alreadyInserted = insertedId == -1L
                        overlays.add(
                            RecognizedFaceOverlay(
                                boundingBox = face.boundingBox,
                                imageWidth = bitmap.width,
                                imageHeight = bitmap.height,
                                label = "${matchedStudent.name} • $PRESENT_STATUS ($similarityPercent%)",
                                similarity = bestSimilarity,
                                status = if (alreadyInserted) {
                                    FaceOverlayStatus.ALREADY_MARKED
                                } else {
                                    FaceOverlayStatus.NEWLY_MARKED
                                }
                            )
                        )
                        latestBanner = RecognitionBanner(
                            studentName = matchedStudent.name,
                            similarityPercent = similarityPercent,
                            alreadyMarked = alreadyInserted,
                            timestampMillis = now
                        )
                    } else {
                        overlays.add(
                            RecognizedFaceOverlay(
                                boundingBox = face.boundingBox,
                                imageWidth = bitmap.width,
                                imageHeight = bitmap.height,
                                label = "${matchedStudent.name} • مسجل ($similarityPercent%)",
                                similarity = bestSimilarity,
                                status = FaceOverlayStatus.ALREADY_MARKED
                            )
                        )
                    }
                } else {
                    val shownPercent = bestSimilarity.coerceAtLeast(0f).times(100f).toInt()
                    val label = if (students.isEmpty()) {
                        "لا يوجد طلاب مسجلون"
                    } else {
                        "غير معروف ($shownPercent%)"
                    }
                    overlays.add(
                        RecognizedFaceOverlay(
                            boundingBox = face.boundingBox,
                            imageWidth = bitmap.width,
                            imageHeight = bitmap.height,
                            label = label,
                            similarity = bestSimilarity.coerceAtLeast(0f),
                            status = FaceOverlayStatus.UNKNOWN
                        )
                    )
                }
            }

            _overlayFaces.value = overlays
            if (latestBanner != null) {
                _lastBanner.value = latestBanner
            }
        } catch (_: Exception) {
            _overlayFaces.value = emptyList()
        } finally {
            _isAnalyzing.value = false
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    fun deleteStudent(student: StudentEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            studentDao.deleteStudent(student)
        }
    }

    fun deleteAttendanceRecord(record: AttendanceEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            attendanceDao.deleteAttendance(record)
        }
    }

    fun exportAttendanceToCsv(uri: Uri, onComplete: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val records = attendanceDao.getAllAttendance()
                CsvExporter.writeAttendanceCsv(getApplication(), uri, records)
            }
            onComplete(result)
        }
    }

    fun clearOverlay() {
        _overlayFaces.value = emptyList()
        _lastBanner.value = null
    }

    override fun onCleared() {
        super.onCleared()
        faceDetectorHelper.close()
        faceEmbeddingExtractor.close()
    }

    companion object {
        const val PRESENT_STATUS = "حاضر"
    }
}
