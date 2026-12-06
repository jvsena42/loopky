package com.github.jvsena42.loopky.ui.importflow

/** Where three of the "Create your deck" rows go; the fourth, a request, opens a sheet in place. */
data class CreateDeckNavigation(
    val onAskAi: () -> Unit = {},
    val onImportFile: () -> Unit = {},
    val onPaste: () -> Unit = {},
)
