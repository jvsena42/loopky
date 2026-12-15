package com.github.jvsena42.loopky.domain.model

import com.github.jvsena42.loopky.platform.ModelRequest
import com.github.jvsena42.loopky.platform.Sampling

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

    /**
     * The first request for a section, or the [retry] of one that ran away.
     *
     * A pure function of its arguments, with nothing in it from the device, the clock or the
     * reader's settings: that is what makes the same notes give the same deck. A retry has to
     * differ from the greedy request, which would only run away again.
     */
    fun requestFor(section: String, contextTokens: Int, retry: Boolean = false): ModelRequest = ModelRequest(
        instructions = instructionsFor(section),
        prompt = promptFor(section),
        maxOutputTokens = (contextTokens / OUTPUT_SHARE).coerceAtMost(MAX_OUTPUT),
        sampling = if (retry) Sampling.Seeded(RETRY_SEED, RETRY_TEMPERATURE) else Sampling.Greedy,
    )

    /**
     * Cards on a topic the reader asked for, from what the model knows: the request in an AI app's
     * prompt pasted here. Every card still goes through the review, where a wrong fact is caught.
     */
    fun topicRequestFor(request: String, contextTokens: Int, retry: Boolean = false): ModelRequest = ModelRequest(
        instructions = "$TOPIC_RULES\n\n$FORMAT\n\nExample cards:\n${MaterialLanguage.of(request).cards}",
        prompt = "Request:\n$request",
        maxOutputTokens = (contextTokens / OUTPUT_SHARE).coerceAtMost(MAX_OUTPUT),
        sampling = if (retry) Sampling.Seeded(RETRY_SEED, RETRY_TEMPERATURE) else Sampling.Greedy,
    )

    /**
     * Small even where the context is not: shorter sections leave fewer facts out, and one size
     * wherever it fits means two phones cut the same notes in the same places.
     */
    fun sectionTokens(contextTokens: Int): Int = (contextTokens / SECTION_SHARE).coerceIn(MIN_SECTION, MAX_SECTION)

    internal fun instructionsFor(material: String): String {
        val example = MaterialLanguage.of(material)
        return "$RULES\n\nExample material:\n${example.material}\nExample cards:\n${example.cards}"
    }

    internal fun promptFor(material: String): String = "Material:\n$material"

    private val RULES = """
        You write flashcards from the user's material.
        - Write in the same language as the material.
        - Cover every fact, one fact per card.
        - The front is a question that ends with a question mark. The back is its answer, one to five words.
        - For a word list, the front is the word and the back is its translation.
        - Never repeat a front. Never put the answer in the front. Never copy a sentence as the front.
        - Use only facts in the material.
    """.trimIndent() + "\n\n" + FORMAT

    /**
     * Thirty cards fit the smallest answer a model is given here. Apple's model wrote about fifteen
     * whatever number was asked for, and one card in five was wrong or vague: the review is where
     * those are caught, and the screen says so.
     */
    private val TOPIC_RULES = """
        You write flashcards on the topic the user asks for, from what you know.
        - Write in the same language as the request.
        - Write as many cards as the request asks for, and never more than 30. With no number, write 15.
        - Every card is about a different fact. For a word list, every card is a different word.
        - Write only facts you are sure of. Fewer cards are better than a wrong one.
        - The front is a question that ends with a question mark. The back is its answer, one to five words.
        - For a word list, the front is the word and the back is its translation.
        - Never repeat a front. Never put the answer in the front.
    """.trimIndent()

    private const val FORMAT = "Write one card per line as: front | back\nWrite nothing else: no numbering, no headings."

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
    private const val RETRY_SEED = 7
    private const val RETRY_TEMPERATURE = 0.6
    private const val SECTION_SHARE = 8
    private const val MIN_SECTION = 200
    private const val MAX_SECTION = 512
    private const val OUTPUT_SHARE = 3
    private const val MAX_OUTPUT = 1_365
}
