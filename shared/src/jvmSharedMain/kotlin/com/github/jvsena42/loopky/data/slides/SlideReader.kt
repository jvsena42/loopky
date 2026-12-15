package com.github.jvsena42.loopky.data.slides

import com.github.jvsena42.loopky.data.anki.ZipFileArchive
import java.util.zip.ZipFile

object SlideReader {
    /** The text of the `.pptx` at [path], blank for slides that are only pictures. Null for any other file. */
    fun read(path: String): String? =
        runCatching { ZipFile(path).use { SlideText.read(ZipFileArchive(it)) } }.getOrNull()
}
