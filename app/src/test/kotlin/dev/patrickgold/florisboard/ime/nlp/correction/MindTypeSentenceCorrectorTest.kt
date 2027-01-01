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

class MindTypeSentenceCorrectorTest {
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
