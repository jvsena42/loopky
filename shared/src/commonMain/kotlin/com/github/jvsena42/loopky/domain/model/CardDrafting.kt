package com.github.jvsena42.loopky.domain.model

data class GeneratedCard(val front: String, val back: String)

/**
 * What an on-device model is told, and what is kept of its answer.
 *
 * The rules are the agent skill's card-writing rules cut to what a small model follows: the whole
 * skill is about 15,000 tokens and the context is 4,000 to 8,000, answer included.
 *
 * Plain lines rather than structured output, on both platforms: asked for JSON about Japanese
 * text, Apple's model closes a string with a corner bracket and then runs on for a minute.
 */
object CardDrafting {

    fun instructionsFor(material: String): String {
        val example = MaterialLanguage.of(material)
        return "$RULES\n\nExample material:\n${example.material}\nExample cards:\n${example.cards}"
    }

    fun promptFor(material: String): String = "Material:\n$material"

    private val RULES = """
        You write flashcards from the user's material.
        - Write in the same language as the material.
        - Cover every fact, one fact per card.
        - The front is a question that ends with a question mark. The back is its answer, one to five words.
        - For a word list, the front is the word and the back is its translation.
        - Never repeat a front. Never put the answer in the front. Never copy a sentence as the front.
        - Use only facts in the material.

        Write one card per line as: front | back
        Write nothing else: no numbering, no headings.
    """.trimIndent()

    /** The cards in a plain-text answer. A line that is not a card is dropped. */
    fun parse(answer: String): List<GeneratedCard> = answer.lines().mapNotNull { line ->
        val text = line.trim().trim('|').replace(LIST_MARKER, "")
        val separator = SEPARATORS.firstOrNull { it in text } ?: return@mapNotNull null
        val front = text.substringBefore(separator).clean()
        val back = text.substringAfter(separator).clean()
        GeneratedCard(front, back).takeUnless {
            front.isEmpty() || back.isEmpty() || TABLE_RULE.matches(front) || isEcho(front, back)
        }
    }

    /**
     * Drops what no reader should have to: half-empty cards, a front that gives its answer away,
     * and a front already asked — two cards with one front cannot both be answered, and the first
     * is the one whose section introduced the fact.
     */
    fun keep(cards: List<GeneratedCard>): List<GeneratedCard> {
        val fronts = mutableSetOf<String>()
        return cards
            .map { GeneratedCard(it.front.clean(), it.back.clean()) }
            .filter { it.front.isNotEmpty() && it.back.isNotEmpty() }
            .filter { it.front.length <= DeckLimits.CARD_TEXT_MAX_LENGTH && it.back.length <= DeckLimits.CARD_TEXT_MAX_LENGTH }
            .filterNot { givesAnswerAway(it) }
            .filter { fronts.add(it.front.lowercase().replace(SPACES, " ")) }
    }

    private fun givesAnswerAway(card: GeneratedCard): Boolean {
        val front = AnswerMatcher.normalize(card.front, AnswerStrictness.Lenient)
        val back = AnswerMatcher.normalize(card.back, AnswerStrictness.Lenient)
        // Equal sides stay: in a vocabulary list that is a cognate, `hotel` for `hotel`.
        return front != back && back.length >= MIN_LEAK && " $back " in " $front "
    }

    private fun isEcho(front: String, back: String): Boolean =
        front.equals("front", ignoreCase = true) && back.equals("back", ignoreCase = true)

    private fun String.clean(): String = replace("**", "").trim().replace(LABEL, "").trim().trim('"').trim()

    private val SEPARATORS = listOf("\t", " | ", "|")
    private val LIST_MARKER = Regex("""^(?:[-*•]|\d{1,3}[.)])\s+""")
    private val LABEL = Regex("""^(?:Front|Back|Question|Answer|Q|A)\s*:\s*""", RegexOption.IGNORE_CASE)
    private val TABLE_RULE = Regex("""[\s:|-]+""")
    private val SPACES = Regex("""\s+""")
    private const val MIN_LEAK = 4
}
