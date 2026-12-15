package com.github.jvsena42.loopky.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StudyMaterialTest {

    @Test
    fun shortMaterialStaysInOneSection() {
        assertEquals(listOf("One.\n\nTwo."), StudyMaterial.sections("One.\n\n\nTwo.\n", maxTokens = 100))
    }

    @Test
    fun paragraphsAreGroupedUntilASectionIsFull() {
        val paragraph = "word ".repeat(30).trim()
        val sections = StudyMaterial.sections(List(6) { paragraph }.joinToString("\n\n"), maxTokens = 110)

        assertEquals(3, sections.size)
        assertTrue(sections.all { StudyMaterial.estimateTokens(it) <= 110 })
    }

    @Test
    fun aLongParagraphIsCutBetweenSentences() {
        val sections = StudyMaterial.sections("This is a sentence. ".repeat(40), maxTokens = 60)

        assertTrue(sections.size > 1)
        assertTrue(sections.all { it.endsWith(".") })
    }

    @Test
    fun japaneseIsCutAtItsOwnFullStop() {
        val sections = StudyMaterial.sections("富士山は日本で最も高い山である。".repeat(10), maxTokens = 40)

        assertTrue(sections.size > 1)
        assertTrue(sections.all { it.endsWith("。") })
    }

    @Test
    fun textWithNoBreaksAtAllIsStillCut() {
        val sections = StudyMaterial.sections("あ".repeat(250), maxTokens = 100)

        assertEquals(listOf(100, 100, 50), sections.map { it.length })
    }

    @Test
    fun nothingIsLostWhenATranscriptHasNoPunctuation() {
        val words = List(500) { "w$it" }
        val sections = StudyMaterial.sections(words.joinToString(" "), maxTokens = 50)

        assertEquals(words, sections.flatMap { it.split(Regex("\\s+")) })
    }

    @Test
    fun denseScriptsCostATokenACharacter() {
        assertEquals(4, StudyMaterial.estimateTokens("日本語話"))
        assertEquals(4, StudyMaterial.estimateTokens("twelve chars"))
    }

    @Test
    fun aChangeOfLanguageStartsASectionAndAHeadingDoesNot() {
        val english = "The French Revolution began in 1789 with the storming of the Bastille. It was led by the Third Estate."
        val french = "La photosynthèse est le processus par lequel les plantes transforment la lumière dans les chloroplastes."

        val sections = StudyMaterial.sections("$english\n\nOxygen\n\n$english\n\n$french", maxTokens = 500)

        assertEquals(listOf("$english\n\nOxygen\n\n$english", french), sections)
    }

    @Test
    fun blankMaterialHasNoSections() {
        assertEquals(emptyList(), StudyMaterial.sections(" \n\n ", maxTokens = 100))
    }

    @Test
    fun aSectionSplitsInHalfUntilItIsTooShortTo() {
        assertEquals(2, StudyMaterial.halves("This is a sentence. ".repeat(20)).size)
        assertEquals(listOf("Short."), StudyMaterial.halves("Short."))
    }
}
