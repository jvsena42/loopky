package com.github.jvsena42.loopky.data.slides

import com.github.jvsena42.loopky.data.anki.ApkgArchive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlideTextTest {

    private class Archive(private val entries: Map<String, String>) : ApkgArchive {
        override fun read(name: String, limit: Long): ByteArray? = entries[name]?.encodeToByteArray()
    }

    private fun slide(vararg paragraphs: String) =
        "<p:sld>" + paragraphs.joinToString("") { "<a:p><a:pPr lvl=\"1\"/>$it</a:p>" } + "</p:sld>"

    private fun run(text: String) = "<a:r><a:rPr lang=\"en-US\"/><a:t>$text</a:t></a:r>"

    private val presentation = mapOf(
        "ppt/presentation.xml" to
            """<p:sldIdLst><p:sldId id="259" r:id="rId9"/><p:sldId id="256" r:id="rId2"/></p:sldIdLst>""",
        "ppt/_rels/presentation.xml.rels" to
            """<Relationships><Relationship Id="rId2" Type="t" Target="slides/slide1.xml"/>""" +
            """<Relationship Target="/ppt/slides/slide7.xml" Type="t" Id="rId9"/></Relationships>""",
    )

    @Test
    fun slidesComeInPresentationOrder() {
        val archive = Archive(
            presentation + mapOf(
                "ppt/slides/slide1.xml" to slide(run("Second")),
                "ppt/slides/slide7.xml" to slide(run("First")),
            ),
        )

        assertEquals("First\n\nSecond", SlideText.read(archive))
    }

    @Test
    fun runsJoinIntoOneLineAndEntitiesAreDecoded() {
        val archive = Archive(
            presentation + ("ppt/slides/slide1.xml" to slide(run("Salt ") + run("&amp; water"), "", run("5 &lt; 7&#8217;"))),
        )

        assertEquals("Salt & water\n5 < 7’", SlideText.read(archive))
    }

    @Test
    fun aDeckOfPicturesHasNoText() {
        assertEquals("", SlideText.read(Archive(presentation + ("ppt/slides/slide1.xml" to slide()))))
    }

    @Test
    fun anotherKindOfZipIsNotAPresentation() {
        assertNull(SlideText.read(Archive(mapOf("collection.anki21" to "x"))))
    }
}
