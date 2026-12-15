package com.github.jvsena42.loopky.data.slides

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlideReaderTest {

    private fun file(write: (File) -> Unit): File = File.createTempFile("slides", ".bin").apply { deleteOnExit(); write(this) }

    @Test
    fun readsARealArchive() {
        val entries = mapOf(
            "ppt/presentation.xml" to """<p:sldId id="256" r:id="rId2"/>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationship Id="rId2" Target="slides/slide1.xml"/>""",
            "ppt/slides/slide1.xml" to "<a:p><a:r><a:t>Plate tectonics</a:t></a:r></a:p>",
        )
        val pptx = file { out ->
            ZipOutputStream(out.outputStream()).use { zip ->
                entries.forEach { (name, xml) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(xml.encodeToByteArray())
                    zip.closeEntry()
                }
            }
        }

        assertEquals("Plate tectonics", SlideReader.read(pptx.path))
    }

    @Test
    fun aFileThatIsNotAZipIsNotSlides() {
        assertNull(SlideReader.read(file { it.writeText("hello") }.path))
    }
}
