package com.flores.camarax

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

class FilterAnalyzer(private val onBitmapReady: (Bitmap?) -> Unit) : ImageAnalysis.Analyzer {

    @Volatile
    private var activeFilter: String = "None"

    fun setActiveFilter(filter: String) {
        activeFilter = filter
    }

    override fun analyze(image: ImageProxy) {
        // When no filter is active, we pass null to hide the overlay Image.
        if (activeFilter == "None") {
            onBitmapReady(null)
            image.close()
            return
        }

        val buffer = image.planes[0].buffer
        val data = buffer.toByteArray()

        // Apply the selected filter
        when (activeFilter) {

            "Black and White" -> applyBlackAndWhiteFilter(data)
            "Sepia" -> applySepiaFilter(data)
            "Invert" -> applyInvertFilter(data)
        }

        // Create a Bitmap from the processed buffer data.
        val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(data))

        // Get the rotation degrees to correct the orientation.
        val rotationDegrees = image.imageInfo.rotationDegrees.toFloat()

        // If rotation is needed, create a new rotated bitmap.
        val rotatedBitmap = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } else {
            bitmap
        }

        // Pass the rotated bitmap to the UI.
        onBitmapReady(rotatedBitmap)

        image.close()
    }

    private fun applyBlackAndWhiteFilter(data: ByteArray) {
        for (i in data.indices step 4) {
            val r = data[i].toUByte().toInt()
            val g = data[i + 1].toUByte().toInt()
            val b = data[i + 2].toUByte().toInt()

            val gray = (r * 0.299 + g * 0.587 + b * 0.114).toInt()

            data[i] = gray.toByte()
            data[i + 1] = gray.toByte()
            data[i + 2] = gray.toByte()
        }
    }

    private fun applySepiaFilter(data: ByteArray) {
        for (i in data.indices step 4) {
            val r = data[i].toUByte().toInt()
            val g = data[i + 1].toUByte().toInt()
            val b = data[i + 2].toUByte().toInt()

            val tr = (0.393 * r + 0.769 * g + 0.189 * b).toInt().coerceAtMost(255)
            val tg = (0.349 * r + 0.686 * g + 0.168 * b).toInt().coerceAtMost(255)
            val tb = (0.272 * r + 0.534 * g + 0.131 * b).toInt().coerceAtMost(255)

            data[i] = tr.toByte()
            data[i + 1] = tg.toByte()
            data[i + 2] = tb.toByte()
        }
    }

    private fun applyInvertFilter(data: ByteArray) {
        for (i in data.indices step 4) {
            data[i] = (255 - data[i].toUByte().toInt()).toByte()
            data[i + 1] = (255 - data[i + 1].toUByte().toInt()).toByte()
            data[i + 2] = (255 - data[i + 2].toUByte().toInt()).toByte()
        }
    }

    private fun ByteBuffer.toByteArray(): ByteArray {
        rewind()
        val data = ByteArray(remaining())
        get(data)
        return data
    }
}