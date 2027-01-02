package dev.patrickgold.florisboard.ime.nlp.latin

internal fun neighboringCompoundCorrection(
    word: String,
    alphabet: Set<Char>,
    isCommonWord: (String) -> Boolean,
    squaredKeyDistance: (Char, Char) -> Float?,
): String? {
    if (word.length !in 7..32 || word.any { it !in 'a'..'z' }) return null
    fun isCompound(candidate: String) = (3..candidate.length - 3).any { split ->
        isCommonWord(candidate.substring(0, split)) && isCommonWord(candidate.substring(split))
    }
    if (isCommonWord(word) || isCompound(word)) return null
    val candidates = LinkedHashSet<String>()
    for (position in word.indices) {
        for (letter in alphabet) {
            if (letter == word[position]) continue
            val distance = squaredKeyDistance(word[position], letter) ?: continue
            if (!distance.isFinite() || distance > 1.6f) continue
            val candidate = word.substring(0, position) + letter + word.substring(position + 1)
            if (isCompound(candidate)) {
                candidates.add(candidate)
                if (candidates.size > 1) return null
            }
        }
    }
    return candidates.singleOrNull()
}
