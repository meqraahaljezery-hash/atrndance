
package com.aljazaari.attendance.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aljazaari.attendance.R
import com.aljazaari.attendance.ui.theme.EmeraldPrimary
import com.aljazaari.attendance.viewmodel.CaptureFaceResult
import com.aljazaari.attendance.viewmodel.FaceOverlayStatus
import com.aljazaari.attendance.viewmodel.RecognizedFaceOverlay
import com.aljazaari.attendance.viewmodel.StudentViewModel
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

enum class CameraMode {
    CAPTURE_STUDENT,
    ATTENDANCE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    mode: CameraMode,
    viewModel: StudentViewModel,
    onBack: () -> Unit,
    onEmbeddingCaptured: (FloatArray) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val overlayFaces by viewModel.overlayFaces.collectAsStateWithLifecycle()
    val lastBanner by viewModel.lastBanner.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var lensFacing by remember {
        mutableIntStateOf(
            if (mode == CameraMode.CAPTURE_STUDENT) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
        )
    }

    var captureError by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }

    val captureRequested = remember { AtomicBoolean(false) }
    val frameBusy = remember { AtomicBoolean(false) }
    val lastFrameTimeMs = remember { AtomicLong(0L) }

    val cameraExecutor = remember {
        Executors.newSingleThreadExecutor()
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.clearOverlay()
            cameraExecutor.shutdown()
        }
    }

    DisposableEffect(hasCameraPermission, lensFacing, lifecycleOwner) {

        var cameraProvider: ProcessCameraProvider? = null

        if (hasCameraPermission) {

            val providerFuture =
                ProcessCameraProvider.getInstance(context)

            providerFuture.addListener(
                {
                    try {

                        val provider = providerFuture.get()
                        cameraProvider = provider

                        val preview = Preview.Builder()
                            .build()
                            .also {
                                it.setSurfaceProvider(
                                    previewView.surfaceProvider
                                )
                            }

                        val imageAnalysis = ImageAnalysis.Builder()
                            .setTargetResolution(Size(640, 480))
                            .setBackpressureStrategy(
                                ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                            )
                            .setOutputImageFormat(
                                ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
                            )
                            .build()

                        imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->

                            try {

                                val isFront =
                                    lensFacing == CameraSelector.LENS_FACING_FRONT

                                if (mode == CameraMode.CAPTURE_STUDENT) {

                                    if (!captureRequested.compareAndSet(true, false)) {
                                        return@setAnalyzer
                                    }

                                    if (!frameBusy.compareAndSet(false, true)) {
                                        return@setAnalyzer
                                    }

                                    val bitmap =
                                        viewModel.convertImageProxyToBitmap(
                                            imageProxy,
                                            isFront
                                        )

                                    coroutineScope.launch {
                                        try {

                                            when (
                                                val result =
                                                    viewModel.extractStudentEmbedding(bitmap)
                                            ) {

                                                is CaptureFaceResult.Success -> {
                                                    isCapturing = false
                                                    captureError = null
                                                    onEmbeddingCaptured(result.embedding)
                                                }

                                                is CaptureFaceResult.Error -> {
                                                    isCapturing = false
                                                    captureError = result.message
                                                }
                                            }

                                        } finally {
                                            frameBusy.set(false)
                                        }
                                    }

                                } else {

                                    val now = SystemClock.elapsedRealtime()

                                    // تحليل الإطارات كل 150 مللي ثانية
                                    if (
                                        now - lastFrameTimeMs.get() < 150L
                                    ) {
                                        return@setAnalyzer
                                    }

                                    if (!frameBusy.compareAndSet(false, true)) {
                                        return@setAnalyzer
                                    }

                                    lastFrameTimeMs.set(now)

                                    val bitmap =
                                        viewModel.convertImageProxyToBitmap(
                                            imageProxy,
                                            isFront
                                        )

                                    coroutineScope.launch {
                                        try {
                                            viewModel.analyzeFrameForAttendance(bitmap)
                                        } finally {
                                            frameBusy.set(false)
                                        }
                                    }
                                }

                            } catch (_: Exception) {
                                frameBusy.set(false)

                            } finally {
                                imageProxy.close()
                            }
                        }

                        val selector = CameraSelector.Builder()
                            .requireLensFacing(lensFacing)
                            .build()

                        provider.unbindAll()

                        provider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            imageAnalysis
                        )

                    } catch (e: Exception) {
                        captureError =
                            e.localizedMessage ?: "تعذر تشغيل الكاميرا"
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }

        onDispose {
            cameraProvider?.unbindAll()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (mode == CameraMode.ATTENDANCE) {
                            stringResource(R.string.camera_attendance_title)
                        } else {
                            stringResource(R.string.camera_capture_title)
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = Color.White
                        )
                    }
                },
                actions = {
                    if (hasCameraPermission) {
                        IconButton(
                            onClick = {
                                lensFacing =
                                    if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                        CameraSelector.LENS_FACING_FRONT
                                    } else {
                                        CameraSelector.LENS_FACING_BACK
                                    }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cameraswitch,
                                contentDescription = stringResource(R.string.switch_camera),
                                tint = Color.White
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldPrimary,
                    titleContentColor = Color.White
                )
            )
        }
    ) { innerPadding ->

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.Black)
        ) {

            if (!hasCameraPermission) {

                PermissionPrompt(
                    onRequestPermission = {
                        permissionLauncher.launch(
                            Manifest.permission.CAMERA
                        )
                    }
                )

            } else {

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                if (
                    mode == CameraMode.ATTENDANCE &&
                    overlayFaces.isNotEmpty()
                ) {
                    FaceOverlayCanvas(
                        faces = overlayFaces,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {

                    if (!viewModel.isModelReady) {

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xE6FFF3CD)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.model_missing_warning),
                                modifier = Modifier.padding(10.dp),
                                color = Color(0xFF533F03),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                    } else {

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xA6000000)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = if (mode == CameraMode.ATTENDANCE) {
                                    stringResource(R.string.attendance_instruction)
                                } else {
                                    stringResource(R.string.capture_instruction)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = 12.dp,
                                        vertical = 8.dp
                                    ),
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {

                    if (
                        mode == CameraMode.ATTENDANCE &&
                        lastBanner != null
                    ) {

                        val banner = lastBanner!!

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (banner.alreadyMarked) {
                                    Color(0xE60B5ED7)
                                } else {
                                    Color(0xE6198754)
                                }
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )

                                Spacer(modifier = Modifier.width(10.dp))

                                Column {

                                    Text(
                                        text = banner.studentName,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.titleMedium
                                    )

                                    Text(
                                        text = if (banner.alreadyMarked) {
                                            "${stringResource(R.string.already_marked_today)} (${banner.similarityPercent}%)"
                                        } else {
                                            "${stringResource(R.string.status_present)} • ${stringResource(R.string.similarity_label)} ${banner.similarityPercent}%"
                                        },
                                        color = Color.White.copy(alpha = 0.92f),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }

                    if (mode == CameraMode.CAPTURE_STUDENT) {

                        captureError?.let { errorText ->

                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = Color(0xE6B3261E)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorText,
                                    color = Color.White,
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Button(
                            onClick = {
                                captureError = null
                                isCapturing = true
                                captureRequested.set(true)
                            },
                            enabled = !isCapturing && viewModel.isModelReady,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary
                            )
                        ) {

                            if (isCapturing) {

                                CircularProgressIndicator(
                                    color = Color.White,
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp
                                )

                            } else {

                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = null
                                )

                                Spacer(modifier = Modifier.width(8.dp))

                                Text(
                                    text = stringResource(R.string.capture_now),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionPrompt(
    onRequestPermission: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {

        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            Icon(
                imageVector = Icons.Default.CameraAlt,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = EmeraldPrimary
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.camera_permission_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.camera_permission_message),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldPrimary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.grant_permission)
                )
            }
        }
    }
}

@Composable
private fun FaceOverlayCanvas(
    faces: List<RecognizedFaceOverlay>,
    modifier: Modifier = Modifier
) {

    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 36f
            typeface = Typeface.create(
                Typeface.DEFAULT,
                Typeface.BOLD
            )
            textAlign = Paint.Align.CENTER
        }
    }

    val labelBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG)
    }

    Canvas(modifier = modifier) {

        val viewWidth = size.width
        val viewHeight = size.height

        for (face in faces) {

            if (
                face.imageWidth <= 0 ||
                face.imageHeight <= 0
            ) continue

            val scale = max(
                viewWidth / face.imageWidth,
                viewHeight / face.imageHeight
            )

            val scaledWidth = face.imageWidth * scale
            val scaledHeight = face.imageHeight * scale

            val offsetX = (viewWidth - scaledWidth) / 2f
            val offsetY = (viewHeight - scaledHeight) / 2f

            val left = face.boundingBox.left * scale + offsetX
            val top = face.boundingBox.top * scale + offsetY
            val right = face.boundingBox.right * scale + offsetX
            val bottom = face.boundingBox.bottom * scale + offsetY

            val boxColor = when (face.status) {
                FaceOverlayStatus.NEWLY_MARKED ->
                    Color(0xFF22C55E)

                FaceOverlayStatus.ALREADY_MARKED ->
                    Color(0xFF3B82F6)

                FaceOverlayStatus.UNKNOWN ->
                    Color(0xFFEF4444)
            }

            drawRoundRect(
                color = boxColor,
                topLeft = Offset(left, top),
                size = ComposeSize(
                    right - left,
                    bottom - top
                ),
                cornerRadius = CornerRadius(14f, 14f),
                style = Stroke(width = 6f)
            )

            labelBgPaint.color = when (face.status) {
                FaceOverlayStatus.NEWLY_MARKED ->
                    android.graphics.Color.argb(220, 21, 128, 61)

                FaceOverlayStatus.ALREADY_MARKED ->
                    android.graphics.Color.argb(220, 29, 78, 216)

                FaceOverlayStatus.UNKNOWN ->
                    android.graphics.Color.argb(220, 185, 28, 28)
            }

            val textWidth = textPaint.measureText(face.label)
            val centerX = (left + right) / 2f

            val labelBottom = (top - 10f).coerceAtLeast(52f)
            val labelTop = labelBottom - 48f

            drawContext.canvas.nativeCanvas.drawRoundRect(
                centerX - textWidth / 2f - 18f,
                labelTop,
                centerX + textWidth / 2f + 18f,
                labelBottom,
                10f,
                10f,
                labelBgPaint
            )

            drawContext.canvas.nativeCanvas.drawText(
                face.label,
                centerX,
                labelBottom - 12f,
                textPaint
            )
        }
    }
}
