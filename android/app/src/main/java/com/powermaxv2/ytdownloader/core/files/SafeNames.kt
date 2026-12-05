package com.powermaxv2.ytdownloader.core.files

import uniffi.gulp_core.safeNamesBaseOf
import uniffi.gulp_core.safeNamesExtensionOf
import uniffi.gulp_core.safeNamesSanitize
import uniffi.gulp_core.safeNamesWithExtension

/**
 * File names that come from outside (a shared file, a picked document, a ZIP entry) are untrusted:
 * every name that becomes part of a path on the phone goes through [sanitize] first. Pure, unit tested.
 */
object SafeNames {
    /** Longest name we ever write (extension included). */
    const val MAX_LENGTH = 120

    /**
     * A safe single path segment: path separators, reserved, control and bidi control characters become `_`,
     * leading dots are stripped (no hidden files, no `..`), surrounding blanks and trailing dots are trimmed, and the name is
     * cut to [MAX_LENGTH] characters keeping its extension. Empty result → [fallback].
     */
    fun sanitize(name: String, fallback: String = "fichier"): String = safeNamesSanitize(name, fallback)

    /** Lowercase extension without the dot ("photo.JPG" → "jpg"), "" when there is none (".bashrc" has none). */
    fun extensionOf(name: String): String = safeNamesExtensionOf(name)

    /** The name without its extension ("photo.jpg" → "photo", "archive.tar.gz" → "archive.tar"). */
    fun baseOf(name: String): String = safeNamesBaseOf(name)

    /**
     * [base] (a file name, its own extension dropped) with the extension [ext] ("png" or ".png"), sanitized:
     * `withExtension("Vacances.HEIC", "jpg")` → "Vacances.jpg". The extension is kept even when the base is
     * shortened to fit [MAX_LENGTH].
     */
    fun withExtension(base: String, ext: String): String = safeNamesWithExtension(base, ext)
}
