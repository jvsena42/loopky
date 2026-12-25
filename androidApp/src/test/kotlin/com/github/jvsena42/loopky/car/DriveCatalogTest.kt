package com.github.jvsena42.loopky.car

import com.github.jvsena42.loopky.presentation.drive.DriveChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DriveCatalogTest {
    @Test
    fun everyChoiceComesBackFromItsId() {
        listOf(DriveChoice.Everything, DriveChoice.Tutorial, DriveChoice.SingleDeck("w5gr6w1hifc1")).forEach {
            assertEquals(it, DriveCatalog.choiceOf(DriveCatalog.idOf(it)))
        }
    }

    @Test
    fun aLineOfTheHelpTabPlaysTheGuide() {
        assertEquals(DriveChoice.Tutorial, DriveCatalog.choiceOf(DriveCatalog.idOfPress(3)))
    }

    @Test
    fun foldersAndUnknownIdsAreNotPlayable() {
        listOf(DriveCatalog.ROOT, DriveCatalog.TAB_STUDY, DriveCatalog.TAB_HELP, "deck/", "", "w5gr6w1hifc1").forEach {
            assertNull(DriveCatalog.choiceOf(it))
        }
    }
}
