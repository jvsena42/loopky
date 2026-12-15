package com.github.jvsena42.loopky.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals

class MaterialLanguageTest {

    @Test
    fun everyExampleIsRecognisedAsItsOwnLanguage() {
        MaterialLanguage.entries.forEach { assertEquals(it, MaterialLanguage.of(it.material)) }
    }

    @Test
    fun everyExampleParsesIntoTheCardsItShows() {
        MaterialLanguage.entries.forEach { assertEquals(2, CardDrafting.parse(it.cards).size, it.name) }
    }

    @Test
    fun theTwoChineseScriptsAreToldApart() {
        assertEquals(MaterialLanguage.SimplifiedChinese, MaterialLanguage.of("秦始皇统一中国后，将各国的长城连接起来。"))
        assertEquals(MaterialLanguage.TraditionalChinese, MaterialLanguage.of("玉山國家公園成立於1985年，是臺灣最高的山。"))
    }

    @Test
    fun longerProseInTheCloseLatinPairs() {
        assertEquals(
            MaterialLanguage.Portuguese,
            MaterialLanguage.of("O marechal liderou o movimento que depôs o imperador e tornou-se o primeiro presidente do Brasil."),
        )
        assertEquals(
            MaterialLanguage.Spanish,
            MaterialLanguage.of("El general dirigió la revolución que derrocó al rey y fue el primer presidente del país."),
        )
        assertEquals(
            MaterialLanguage.Italian,
            MaterialLanguage.of("La torre di Pisa è il campanile della cattedrale e fu costruita nel 1173."),
        )
    }

    @Test
    fun nothingRecognisableFallsBackToEnglish() {
        assertEquals(MaterialLanguage.English, MaterialLanguage.of("1789 — 1799"))
        assertEquals(MaterialLanguage.English, MaterialLanguage.of("Фотосинтез"))
    }
}
