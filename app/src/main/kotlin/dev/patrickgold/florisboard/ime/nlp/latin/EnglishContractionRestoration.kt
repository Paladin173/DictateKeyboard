package dev.patrickgold.florisboard.ime.nlp.latin

private val clearNegativeContraction =
    Regex("""(?:do|does|did|is|are|was|were|has|have|had|should|would|could|must|need|dare)n't""")

internal fun mayAutoRestoreEnglishContraction(word: String, form: String, personalSpelling: Boolean): Boolean {
    val normalized = form.lowercase().replace('’', '\'')
    return !personalSpelling && clearNegativeContraction.matches(normalized) &&
        normalized.replace("'", "") == word.lowercase()
}
