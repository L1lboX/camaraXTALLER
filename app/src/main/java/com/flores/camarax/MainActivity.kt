package com.flores.camarax

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.flores.camarax.ui.theme.CamaraXTheme
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false
            val writeStorageGranted = permissions[Manifest.permission.WRITE_EXTERNAL_STORAGE] ?: (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            val readMediaImagesGranted = permissions[Manifest.permission.READ_MEDIA_IMAGES] ?: (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)

            if (cameraGranted && (writeStorageGranted || readMediaImagesGranted)) {
                Log.d("MainActivity", "All required permissions granted")
            } else {
                Log.d("MainActivity", "Permissions denied")
                Toast.makeText(this, "Camera and storage permissions are required", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val permissionsToRequest = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) { // WRITE_EXTERNAL_STORAGE is only needed for API 28 and below
            permissionsToRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // READ_MEDIA_IMAGES for API 33+
            permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
        } else { // For API 29-32, WRITE_EXTERNAL_STORAGE is deprecated, but for saving we use MediaStore directly
            // No additional permissions needed for saving to MediaStore on Q+
        }

        if (permissionsToRequest.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        }

        setContent {
            CamaraXTheme {
                CameraFilterApp()
            }
        }
    }
}

@Composable
fun CameraFilterApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var activeFilter by remember { mutableStateOf("None") }
    var displayBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    val filterAnalyzer = remember {
        FilterAnalyzer { resultBitmap ->
            displayBitmap = resultBitmap
        }
    }

    LaunchedEffect(activeFilter) {
        filterAnalyzer.setActiveFilter(activeFilter)
    }

    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }
    val previewView = remember { PreviewView(context) }

    LaunchedEffect(Unit) {
        val cameraProvider = cameraProviderFuture.get()
        cameraProviderFuture.addListener({
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor, filterAnalyzer)
                }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
            } catch (exc: Exception) {
                Log.e("CameraFilterApp", "Use case binding failed", exc)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Función para guardar el Bitmap en la galería
    val saveBitmapToGallery: (Bitmap?) -> Unit = apply@{ bitmapToSave ->
        if (bitmapToSave == null) {
            Toast.makeText(context, "No image to save", Toast.LENGTH_SHORT).show()
            return@apply
        }

        val filename = "filtered_image_${System.currentTimeMillis()}.jpg"
        val mimeType = "image/jpeg"
        val outputStream: OutputStream?

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                }
                val contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val uri = context.contentResolver.insert(contentUri, contentValues)
                outputStream = uri?.let { context.contentResolver.openOutputStream(it) }
            } else {
                val imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val imageFile = java.io.File(imagesDir, filename)
                outputStream = java.io.FileOutputStream(imageFile)
            }

            outputStream?.use { out ->
                bitmapToSave.compress(Bitmap.CompressFormat.JPEG, 90, out)
                Toast.makeText(context, "Image saved to Gallery!", Toast.LENGTH_SHORT).show()
            } ?: throw Exception("Failed to create output stream")

        } catch (e: Exception) {
            Log.e("CameraFilterApp", "Error saving image: ${e.message}", e)
            Toast.makeText(context, "Error saving image: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView({ previewView }, modifier = Modifier.fillMaxSize())

        displayBitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Filtered Live View",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter) // Align column to bottom
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Active Filter: $activeFilter")
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Filter buttons
                Button(onClick = { activeFilter = "None" }) { Text("None") }
                Button(onClick = { activeFilter = "Black and White" }) { Text("B&W") }
                Button(onClick = { activeFilter = "Sepia" }) { Text("Sepia") }
                Button(onClick = { activeFilter = "Invert" }) { Text("Invert") }
            }
            Spacer(modifier = Modifier.height(8.dp))

            // Capture Button
            Button(onClick = { saveBitmapToGallery(displayBitmap) }) { Text("Capturar") }
        }
    }
}

// Función de extensión para convertir ByteBuffer a ByteArray
private fun ByteBuffer.toByteArray(): ByteArray {
    rewind()
    val data = ByteArray(remaining())
    get(data)
    return data
}