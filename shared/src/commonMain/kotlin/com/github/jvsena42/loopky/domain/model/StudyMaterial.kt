package com.github.jvsena42.loopky.domain.model

/** Splits text into sections an on-device model can hold, without cutting a sentence if it can. */
object StudyMaterial {

    /** About ten dense pages. Past this a phone is generating for minutes. */
    const val MAX_CHARS = 60_000

    fun sections(text: String, maxTokens: Int): List<String> {
        val paragraphs = unixLines(text).split(PARAGRAPH_BREAK).map { it.trim() }.filter { it.isNotEmpty() }
        return byLanguage(paragraphs).flatMap { run -> join(run.flatMap { fit(it, maxTokens) }, maxTokens) }
    }

    fun unixLines(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n')

    /**
     * Runs of paragraphs in one language. A section in two gets its questions in either, since the
     * model follows the one example it is shown. A heading is too short to tell, so it stays put.
     */
    private fun byLanguage(paragraphs: List<String>): List<List<String>> {
        val runs = mutableListOf<MutableList<String>>()
        var current: MaterialLanguage? = null
        paragraphs.forEach { paragraph ->
            val language = MaterialLanguage.of(paragraph).takeIf { estimateTokens(paragraph) >= MIN_TELLING_TOKENS }
            val changed = language != null && current != null && language != current
            if (runs.isEmpty() || changed) runs += mutableListOf<String>()
            runs.last() += paragraph
            current = language ?: current
        }
        return runs
    }

    /** Two halves of one section, for a retry. One element when there is nothing left to split. */
    fun halves(section: String): List<String> {
        val tokens = estimateTokens(section)
        if (tokens < MIN_SPLIT_TOKENS) return listOf(section)
        // A little over half, or rounding each sentence up spills the remainder into a third piece.
        return sections(section, (tokens * HALF_WITH_ROOM).toInt())
    }

    /**
     * Rounded up on purpose. Scripts written without spaces run close to a token a character, and
     * so does Vietnamese with its stacked marks; Latin text runs three to four characters a token.
     */
    fun estimateTokens(text: String): Int {
        var dense = 0
        var light = 0
        text.forEach { if (it.isDense()) dense++ else light++ }
        return dense + (light + LIGHT_CHARS_PER_TOKEN - 1) / LIGHT_CHARS_PER_TOKEN
    }

    private fun fit(piece: String, maxTokens: Int): List<String> {
        if (estimateTokens(piece) <= maxTokens) return listOf(piece)
        val sentences = piece.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size > 1) return join(sentences.flatMap { fit(it, maxTokens) }, maxTokens, " ")
        // One unbroken run longer than a section: a transcript with no punctuation, or a table.
        val words = piece.split(' ').filter { it.isNotEmpty() }
        if (words.size > 1) return join(words.flatMap { fit(it, maxTokens) }, maxTokens, " ")
        return piece.chunked(maxTokens.coerceAtLeast(1))
    }

    private fun join(pieces: List<String>, maxTokens: Int, separator: String = "\n\n"): List<String> {
        val sections = mutableListOf<String>()
        val current = StringBuilder()
        var tokens = 0
        pieces.forEach { piece ->
            val size = estimateTokens(piece) + 1
            if (current.isNotEmpty() && tokens + size > maxTokens) {
                sections += current.toString()
                current.clear()
                tokens = 0
            }
            if (current.isNotEmpty()) current.append(separator)
            current.append(piece)
            tokens += size
        }
        if (current.isNotEmpty()) sections += current.toString()
        return sections
    }

    private fun Char.isDense(): Boolean = code >= FIRST_DENSE_SCRIPT

    private val PARAGRAPH_BREAK = Regex("\n\\s*\n")
    private val SENTENCE_END = Regex("(?<=[.!?])\\s+|(?<=[。！？])|\n")

    /** Latin Extended Additional, where Vietnamese's stacked vowels live, and everything past it. */
    private const val FIRST_DENSE_SCRIPT = 0x1E00
    private const val LIGHT_CHARS_PER_TOKEN = 3
    private const val MIN_SPLIT_TOKENS = 60
    private const val MIN_TELLING_TOKENS = 25
    private const val HALF_WITH_ROOM = 0.7
}
