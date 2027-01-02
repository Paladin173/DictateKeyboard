/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.nlp.correction

internal data class CompletedSentence(
    val start: Int,
    val text: String,
    val trailingWhitespace: String,
)

internal fun textAppendedToSnapshot(snapshot: String, current: String, wholeField: Boolean): String? {
    val start = current.lastIndexOf(snapshot)
    if (start < 0 || (wholeField && start != 0)) return null
    val suffix = current.substring(start + snapshot.length)
    // The snapshot may already include the space separating the next word.
    return suffix.takeIf {
        it.isEmpty() || ((snapshot.endsWith(' ') || it.startsWith(' ')) && '\n' !in it && '\r' !in it)
    }
}

/**
 * Finds the sentence just closed at the cursor. A missing earlier terminator is accepted only when the
 * caller knows it read the beginning of the field; a truncated editor window must not be rewritten.
 */
internal fun completedSentenceBeforeCursor(textBeforeCursor: String, startsAtFieldBeginning: Boolean): CompletedSentence? {
    val end = textBeforeCursor.indexOfLast { !it.isWhitespace() }
    if (end < 0 || textBeforeCursor[end] !in SENTENCE_ENDINGS) return null
    if (textBeforeCursor[end] == '.' && isNonTerminalPeriod(textBeforeCursor, end)) return null

    var start = 0
    for (index in 0 until end) {
        val char = textBeforeCursor[index]
        if (char == '!' || char == '?' || (char == '.' && !isNonTerminalPeriod(textBeforeCursor, index))) {
            start = index + 1
        }
    }
    while (start <= end && textBeforeCursor[start].isWhitespace()) start++
    if (start == 0 && !startsAtFieldBeginning) return null
    if (start >= end) return null
    val content = textBeforeCursor.substring(start, end + 1)
    if (content.none(Char::isLetter)) return null
    return CompletedSentence(
        start = start,
        text = content,
        trailingWhitespace = textBeforeCursor.substring(end + 1),
    )
}

private fun isNonTerminalPeriod(text: String, index: Int): Boolean {
    if (index > 0 && text[index - 1].isDigit()) return true
    if (index + 1 < text.length && text[index + 1].isDigit()) return true
    val token = text.substring(0, index).trimEnd()
        .takeLastWhile { it.isLetter() || it == '.' }
        .lowercase()
    return token in ABBREVIATIONS || token.matches(Regex("""(?:[a-z]\.)+[a-z]?"""))
}

private val SENTENCE_ENDINGS = setOf('.', '!', '?')
private val ABBREVIATIONS = setOf(
    "dr", "mr", "mrs", "ms", "prof", "sr", "jr", "st", "vs", "etc",
    "e.g", "i.e", "u.s", "u.k", "a.m", "p.m",
)
