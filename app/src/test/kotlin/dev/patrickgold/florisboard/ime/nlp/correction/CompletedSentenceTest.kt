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
