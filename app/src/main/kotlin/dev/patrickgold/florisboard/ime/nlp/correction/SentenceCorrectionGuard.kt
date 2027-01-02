package dev.patrickgold.florisboard.ime.nlp.correction

private val correctionWords = Regex("""[\p{L}]+(?:['’][\p{L}]+)*""")
private val protectedSpans = Regex("""(?:https?://|www\.)\S+|[\w.+-]+@[\w.-]+\.\w+|[@#][\w]+|[\p{So}\p{Sk}\p{Sc}\p{Sm}\p{Mn}\p{Cf}]+""")
private val numbers = Regex("""\d+(?:[.,]\d+)*""")
private val auxiliaryWords = setOf(
    "a", "an", "the", "to", "of", "is", "are", "am", "was", "were", "be", "been", "being",
    "do", "does", "did", "have", "has", "had",
)
private val contractionExpansions = mapOf(
    "I would" to "I'd", "I am" to "I'm", "I have" to "I've", "I will" to "I'll",
    "you are" to "you're", "we are" to "we're", "they are" to "they're", "it is" to "it's",
    "he is" to "he's", "she is" to "she's", "that is" to "that's",
    "do not" to "don't", "does not" to "doesn't", "did not" to "didn't",
    "is not" to "isn't", "are not" to "aren't", "can not" to "can't",
    "will not" to "won't", "should not" to "shouldn't", "would not" to "wouldn't",
)

internal fun constrainSentenceCorrection(original: String, suggestion: String, personalWords: Set<String>): String? {
    if (suggestion == original) return original
    if (suggestion.isBlank() || '\n' in suggestion || '\r' in suggestion || suggestion.length > original.length * 2 + 16) {
        return null
    }
    fun fold(word: String) = word.lowercase().replace("'", "").replace("’", "")
    val originalWords = correctionWords.findAll(original).map { it.value }.toList()
    val foldedOriginal = originalWords.mapTo(HashSet(), ::fold)
    var corrected = suggestion
    // A proofreader can expand "id" into "I would"; retain the intended contraction instead of polishing the voice.
    for ((expansion, contraction) in contractionExpansions) {
        if (fold(contraction) in foldedOriginal) {
            corrected = Regex("""\b${Regex.escape(expansion)}\b""", RegexOption.IGNORE_CASE).replace(corrected, contraction)
        }
    }
    val targetWords = correctionWords.findAll(corrected).map { it.value }.toList()
    if (originalWords.size > 128 || targetWords.size > 128) return null
    if (protectedSpans.findAll(original).map { it.value }.toList() !=
        protectedSpans.findAll(corrected).map { it.value }.toList()
    ) return null
    if (numbers.findAll(original).map { it.value }.toList() != numbers.findAll(corrected).map { it.value }.toList()) return null
    val own = personalWords.mapTo(HashSet()) { it.lowercase().replace('’', '\'') }
    originalWords.forEachIndexed { index, word ->
        if (word.lowercase().replace('’', '\'') in own ||
            (index > 0 && word.first().isUpperCase() && word != "I")
        ) {
            if (originalWords.count { it == word } != targetWords.count { it == word }) return null
        }
    }
    fun negations(words: List<String>) = words.count {
        it.lowercase() in setOf("not", "no", "never", "neither", "nor", "cannot") ||
            it.lowercase().replace('’', '\'').endsWith("n't") ||
            fold(it) in setOf("cant", "wont", "dont", "doesnt", "didnt", "isnt", "arent", "shouldnt", "wouldnt", "couldnt")
    }
    if (negations(originalWords) != negations(targetWords)) return null
    val cost = Array(originalWords.size + 1) { IntArray(targetWords.size + 1) { 10_000 } }
    cost[0][0] = 0
    for (i in 0..originalWords.size) for (j in 0..targetWords.size) {
        val current = cost[i][j]
        if (i < originalWords.size && j < targetWords.size &&
            smallSpellingChange(fold(originalWords[i]), fold(targetWords[j]))
        ) cost[i + 1][j + 1] = minOf(cost[i + 1][j + 1], current + 1)
        if (i < originalWords.size && originalWords[i].lowercase() in auxiliaryWords) {
            cost[i + 1][j] = minOf(cost[i + 1][j], current + 1)
        }
        if (j < targetWords.size && targetWords[j].lowercase() in auxiliaryWords) {
            cost[i][j + 1] = minOf(cost[i][j + 1], current + 1)
        }
    }
    return corrected.takeIf { cost[originalWords.size][targetWords.size] < 10_000 }
}

private fun smallSpellingChange(source: String, target: String): Boolean {
    if (source == target) return true
    if (kotlin.math.abs(source.length - target.length) > 2) return false
    var previous = IntArray(target.length + 1) { it }
    for (i in source.indices) {
        val row = IntArray(target.length + 1)
        row[0] = i + 1
        for (j in target.indices) {
            row[j + 1] = minOf(row[j] + 1, previous[j + 1] + 1, previous[j] + if (source[i] == target[j]) 0 else 1)
        }
        previous = row
    }
    return previous.last() <= 2
}
