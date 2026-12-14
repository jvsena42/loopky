package com.github.jvsena42.loopky.data.slides

import com.github.jvsena42.loopky.data.anki.ApkgArchive

/**
 * The words on the slides of a `.pptx`, in presentation order.
 *
 * A `.pptx` is a zip of XML. Slide files are numbered by creation, not by position, and a deleted
 * slide leaves a hole, so the order comes from the presentation's own list.
 */
internal object SlideText {

    /** Null when the archive is not a presentation. */
    fun read(archive: ApkgArchive): String? {
        val presentation = archive.text(PRESENTATION) ?: return null
        val targets = RELATIONSHIP.findAll(archive.text(RELATIONSHIPS).orEmpty())
            .mapNotNull { relation ->
                val id = relation.value.attribute("Id") ?: return@mapNotNull null
                val target = relation.value.attribute("Target") ?: return@mapNotNull null
                id to target
            }
            .toMap()
        return SLIDE_ID.findAll(presentation)
            .mapNotNull { targets[it.groupValues[1]] }
            .take(MAX_SLIDES)
            .mapNotNull { archive.text(it.entryName()) }
            .map(::linesOf)
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
    }

    /** A paragraph is a line; PowerPoint splits one into runs wherever its formatting changes. */
    private fun linesOf(xml: String): String = PARAGRAPH.findAll(xml)
        .map { paragraph -> RUN.findAll(paragraph.value).joinToString("") { it.groupValues[1] }.unescape().trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")

    private fun ApkgArchive.text(name: String): String? = read(name, MAX_XML_BYTES)?.decodeToString()

    private fun String.attribute(name: String): String? =
        Regex("""\s$name="([^"]*)"""").find(this)?.groupValues?.get(1)

    /** Targets are relative to `ppt/`, or absolute from the archive's root. */
    private fun String.entryName(): String = if (startsWith('/')) drop(1) else "ppt/$this"

    private fun String.unescape(): String = ENTITY.replace(this) { match ->
        val code = match.groupValues[1]
        when {
            code.startsWith("#x") -> code.drop(2).toIntOrNull(HEX)?.asText()
            code.startsWith("#") -> code.drop(1).toIntOrNull()?.asText()
            else -> NAMED_ENTITIES[code]
        } ?: match.value
    }

    private fun Int.asText(): String? = toChar().toString().takeIf { this in 1..Char.MAX_VALUE.code }

    private const val PRESENTATION = "ppt/presentation.xml"
    private const val RELATIONSHIPS = "ppt/_rels/presentation.xml.rels"
    private const val MAX_XML_BYTES = 8L * 1024 * 1024
    private const val MAX_SLIDES = 500
    private const val HEX = 16

    private val SLIDE_ID = Regex("""<p:sldId\b[^>]*\sr:id="([^"]*)"""")
    private val RELATIONSHIP = Regex("""<Relationship\b[^>]*>""")
    private val PARAGRAPH = Regex("""<a:p\b[^>]*>[\s\S]*?</a:p>""")
    private val RUN = Regex("""<a:t\b[^>]*>([^<]*)</a:t>""")
    private val ENTITY = Regex("""&(#x?[0-9a-fA-F]+|\w+);""")
    private val NAMED_ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")
}
