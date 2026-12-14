package com.github.jvsena42.loopky.ui.importflow

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import com.github.jvsena42.loopky.data.slides.SlideReader
import com.github.jvsena42.loopky.domain.model.StudyMaterial
import com.github.jvsena42.loopky.presentation.importflow.BulkImportError
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportError
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

internal class MaterialReadException(val reason: MaterialImportError, cause: Throwable? = null) :
    Exception(reason.name, cause)

/** Gets the words out of a picked file: a PDF, a presentation, a picture or plain text. */
internal class MaterialReader(context: Context) {

    private val pictures = PictureText(context.applicationContext)

    /** Fails only with a [MaterialReadException]. Blank text means the file held no words. */
    suspend fun read(file: PickedFile): Result<String> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            runSuspendCatching {
                when {
                    file.header.startsWith(PDF) -> readPdf(File(file.path))
                    file.header.startsWith(ZIP) -> SlideReader.read(file.path) ?: unreadable()
                    else -> decodePicture(File(file.path))?.let { pictures.read(it) } ?: file.readAsText().getOrThrow()
                }
            }.getOrElse { throw it.toReadException() }
        }
    }

    /**
     * A page's own text where it has any, and the picture of the page where it does not: a scan
     * is a PDF of photographs. Below API 35 the platform cannot read a page's text at all.
     */
    private suspend fun readPdf(file: File): String =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { it.text() }
        }

    private suspend fun PdfRenderer.text(): String {
        val text = StringBuilder()
        for (index in 0 until pageCount) {
            if (text.length > StudyMaterial.MAX_CHARS) break
            text.append(pageText(index)).append("\n\n")
        }
        return text.toString()
    }

    private suspend fun PdfRenderer.pageText(index: Int): String =
        openPage(index).use { page -> page.ownText().ifBlank { pictures.read(page.render()) } }

    private fun PdfRenderer.Page.ownText(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            textContents.joinToString("\n") { it.text }
        } else {
            ""
        }

    private fun PdfRenderer.Page.render(): Bitmap {
        val scale = PICTURE_SIDE.toFloat() / max(width, height)
        val bitmap = Bitmap.createBitmap(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        // A page has no background of its own, and black text on transparent reads as nothing.
        bitmap.eraseColor(Color.WHITE)
        render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    /** Null when the file is not a picture. `ImageDecoder` also turns it the way it was taken. */
    private fun decodePicture(file: File): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val side = max(info.size.width, info.size.height)
            if (side > PICTURE_SIDE) decoder.setTargetSampleSize((side + PICTURE_SIDE - 1) / PICTURE_SIDE)
        }
    } catch (_: ImageDecoder.DecodeException) {
        null
    }

    private fun unreadable(): Nothing = throw MaterialReadException(MaterialImportError.Unreadable)

    private fun ByteArray.startsWith(magic: String): Boolean =
        size >= magic.length && magic.indices.all { this[it] == magic[it].code.toByte() }

    private companion object {
        const val PDF = "%PDF"
        const val ZIP = "PK"

        /** Enough for a page of small print. A full camera frame is slower and reads no better. */
        const val PICTURE_SIDE = 2_400
    }
}

internal fun Throwable.toReadException(): MaterialReadException = when {
    this is MaterialReadException -> this
    this is FileReadException && reason == BulkImportError.TooLarge ->
        MaterialReadException(MaterialImportError.TooLarge, this)
    else -> MaterialReadException(MaterialImportError.Unreadable, this)
}
