package com.github.jvsena42.loopky.util

import java.util.Locale

internal actual fun deviceLanguageTag(): String? =
    Locale.getDefault().toLanguageTag().takeUnless { it.isEmpty() || it == "und" }
