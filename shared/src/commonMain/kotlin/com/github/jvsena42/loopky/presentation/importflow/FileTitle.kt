package com.github.jvsena42.loopky.presentation.importflow

/** A deck title out of a file's name, or null when the name holds no words. */
internal fun titleFromFileName(fileName: String): String? =
    fileName.substringBeforeLast('.')
        .replace('_', ' ')
        .replace('-', ' ')
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .takeIf { it.isNotBlank() }
        ?.take(PublishDeckViewModel.TITLE_MAX_LENGTH)
