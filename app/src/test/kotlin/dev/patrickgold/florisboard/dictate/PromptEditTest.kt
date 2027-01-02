/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromptEditTest {
    @Test
    fun `generation does not select text and later typing prevents replacement`() {
        var field = PromptFieldState("original", 8, 8)
        var writes = 0
        val edit = assertNotNull(PromptEdit.capture(true, { field }) { _, _ -> writes++; true })
        assertEquals("original", edit.source)
        assertEquals(PromptFieldState("original", 8, 8), field)
        field = PromptFieldState("original next", 13, 13)
        assertFalse(edit.commit("corrected"))
        assertEquals(0, writes)
    }

    @Test
    fun `changed selection or ended session prevents replacement`() {
        for (changed in listOf(PromptFieldState("original", 0, 8), null)) {
            var field: PromptFieldState? = PromptFieldState("original", 8, 8)
            var writes = 0
            val edit = assertNotNull(PromptEdit.capture(true, { field }) { _, _ -> writes++; true })
            field = changed
            assertFalse(edit.commit("corrected"))
            assertEquals(0, writes)
        }
    }

    @Test
    fun `selected prompt preserves surrounding text and can only commit once`() {
        var field = PromptFieldState("before typo after", 7, 11)
        val edit = assertNotNull(PromptEdit.capture(false, { field }) { target, replacement ->
            field = PromptFieldState(
                target.text.replaceRange(target.start, target.end, replacement),
                target.start + replacement.length,
                target.start + replacement.length,
            )
            true
        })
        assertEquals("typo", edit.source)
        assertTrue(edit.commit("fixed"))
        assertEquals(PromptFieldState("before fixed after", 12, 12), field)
        assertFalse(edit.commit("again"))
    }

    @Test
    fun `whole field commits only to its original target and reports refusal`() {
        val original = PromptFieldState("original", 3, 3)
        var target: PromptFieldState? = null
        val edit = assertNotNull(PromptEdit.capture(true, { original }) { state, _ ->
            target = state
            false
        })
        assertFalse(edit.commit("corrected"))
        assertEquals(PromptFieldState("original", 0, 8), target)
        assertNull(PromptEdit.capture(true, { PromptFieldState("x", -1, 0) }) { _, _ -> true })
    }
}
