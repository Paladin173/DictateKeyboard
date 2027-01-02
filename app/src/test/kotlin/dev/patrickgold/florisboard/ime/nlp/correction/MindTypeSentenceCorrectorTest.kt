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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MindTypeSentenceCorrectorTest {
    @Test fun `accepts supported short edits but not arbitrary function word substitutions`() {
        for ((source, target) in listOf("ti" to "to", "di" to "do", "ad" to "as", "go" to "goes", "has" to "have")) {
            assertTrue(isPlausibleTaggerReplacement(source, target))
        }
        for ((source, target) in listOf("on" to "in", "or" to "of", "no" to "do", "id" to "I'll")) {
            assertFalse(isPlausibleTaggerReplacement(source, target))
        }
    }

    @Test fun `lower confidence threshold remains restricted to supported directed pairs`() {
        assertTrue(3.29f > taggerLabelMargin("ad", "REPLACE_as"))
        assertTrue(3.32f > taggerLabelMargin("its", "REPLACE_it's"))
        assertFalse(3.32f > taggerLabelMargin("were", "REPLACE_we're"))
        assertFalse(3.32f > taggerLabelMargin("well", "REPLACE_we'll"))
    }

    @Test
    fun `deleting a word preserves one separator`() {
        val output = StringBuilder()
        if (appendWhitespaceForWord(output, "", deleted = false)) output.append("We")
        if (appendWhitespaceForWord(output, " ", deleted = true)) output.append("are")
        if (appendWhitespaceForWord(output, " ", deleted = false)) output.append("going.")

        assertEquals("We going.", output.toString())
    }

    @Test
    fun `deleting the first word does not leave leading whitespace`() {
        val output = StringBuilder()
        if (appendWhitespaceForWord(output, "", deleted = true)) output.append("a")
        if (appendWhitespaceForWord(output, " ", deleted = false)) output.append("dog.")

        assertEquals("dog.", output.toString())
    }
}
