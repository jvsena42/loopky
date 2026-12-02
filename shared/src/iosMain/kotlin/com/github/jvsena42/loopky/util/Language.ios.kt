package com.github.jvsena42.loopky.util

import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages

// The first preferred language, not `currentLocale`: the latter follows the region setting, so a
// Portuguese speaker living in Germany would be offered German decks.
internal actual fun deviceLanguageTag(): String? = NSLocale.preferredLanguages.firstOrNull() as? String
