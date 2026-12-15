package com.github.jvsena42.loopky.data.slides

import com.github.jvsena42.loopky.data.anki.ZipBytesArchive
import com.github.jvsena42.loopky.platform.toByteArray
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSData
import platform.Foundation.NSDataReadingMappedIfSafe
import platform.Foundation.dataWithContentsOfFile

object SlideReader {
    /** The text of the `.pptx` at [path], blank for slides that are only pictures. Null for any other file. */
    @OptIn(ExperimentalForeignApi::class)
    fun read(path: String): String? = runCatching {
        val data = NSData.dataWithContentsOfFile(path, NSDataReadingMappedIfSafe, null) ?: return null
        SlideText.read(ZipBytesArchive(data.toByteArray()))
    }.getOrNull()
}
