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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CompletedSentenceTest {
    @Test
    fun `preserves following typing when snapshot already includes the boundary space`() {
        assertEquals("q", textAppendedToSnapshot("dont ", "dont q", wholeField = true))
        assertEquals("Next", textAppendedToSnapshot("Before. ", "Before. Next", wholeField = true))
        assertEquals("q", textAppendedToSnapshot("dont ", "Earlier. dont q", wholeField = false))
        assertNull(textAppendedToSnapshot("dont ", "Earlier. dont q", wholeField = true))
        assertNull(textAppendedToSnapshot("dont ", "don't q", wholeField = true))
        assertNull(textAppendedToSnapshot("dont ", "dont q\n", wholeField = true))
    }

    @Test
    fun `accepts next word typing only after an unchanged sentence and space`() {
        assertEquals("", textAppendedToSnapshot("Before.", "Earlier. Before.", wholeField = false))
        assertEquals("  ", textAppendedToSnapshot("Before.", "Before.  ", wholeField = true))
        assertEquals(" Next", textAppendedToSnapshot("Before.", "Earlier. Before. Next", wholeField = false))
        assertNull(textAppendedToSnapshot("Before.", "Earlier. Before.", wholeField = true))
        assertNull(textAppendedToSnapshot("Before.", "Earlier. Changed. ", wholeField = false))
        assertNull(textAppendedToSnapshot("Before.", "Before.com", wholeField = true))
        assertNull(textAppendedToSnapshot("Before.", "Earlier. Before.\n", wholeField = false))
        assertNull(textAppendedToSnapshot("Before.", "Before. Next\n", wholeField = true))
    }

    @Test
    fun `extracts only the completed sentence and keeps following whitespace`() {
        val text = "Earlier. i cant beleive it."
        assertEquals(
            CompletedSentence(start = 9, text = "i cant beleive it.", trailingWhitespace = ""),
            completedSentenceBeforeCursor(text, startsAtFieldBeginning = true),
        )
    }

    @Test
    fun `does not treat decimals or abbreviations as sentence endings`() {
        assertNull(completedSentenceBeforeCursor("The value is 3.", startsAtFieldBeginning = true))
        assertNull(completedSentenceBeforeCursor("I spoke to Dr.", startsAtFieldBeginning = true))
    }

    @Test
    fun `does not rewrite a sentence whose start is outside the editor window`() {
        assertNull(completedSentenceBeforeCursor("truncated sentence.", startsAtFieldBeginning = false))
    }

    @Test
    fun `accepts a later sentence after a non-terminal abbreviation`() {
        val result = completedSentenceBeforeCursor("Dr. Smith is here!", startsAtFieldBeginning = true)
        assertEquals(0, result?.start)
        assertEquals("Dr. Smith is here!", result?.text)
    }
}
