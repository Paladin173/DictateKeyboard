/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.editor

import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PromptConnectionEditTest {
    @Test
    fun typingDuringGenerationOrEndingSessionPreventsWrites() {
        for (endSession in listOf(false, true)) {
            val connection = FieldConnection("original")
            var active = true
            val edit = preparePromptConnectionEdit(connection, true, { active }, { connection.selection() }) { _, _ -> }
            assertNotNull(edit)
            assertEquals(EditorRange.cursor(8), connection.selection())
            if (endSession) active = false else {
                connection.text += " next"
                connection.start = connection.text.length
                connection.end = connection.start
            }
            assertFalse(edit!!.commit("corrected"))
            assertEquals(0, connection.commits)
        }
    }

    @Test
    fun rejectedCommitRestoresOriginalCursorAndText() {
        val connection = FieldConnection("original").apply { rejectCommit = true }
        val edit = preparePromptConnectionEdit(connection, true, { true }, { connection.selection() }) { _, _ -> }
        assertFalse(edit!!.commit("corrected"))
        assertEquals("original", connection.text)
        assertEquals(EditorRange.cursor(8), connection.selection())
    }

    @Test
    fun clippedSelectionNeverCommitsAndRestoresCursor() {
        val connection = FieldConnection("original").apply { clipSelection = true }
        val edit = preparePromptConnectionEdit(connection, true, { true }, { connection.selection() }) { _, _ -> }
        assertFalse(edit!!.commit("corrected"))
        assertEquals(0, connection.commits)
        assertEquals("original", connection.text)
        assertEquals(EditorRange.cursor(8), connection.selection())
    }

    @Test
    fun filteredSuccessIsNotReportedAsAnInsertion() {
        val connection = FieldConnection("original").apply { filterCommit = true }
        var confirmed = false
        val edit = preparePromptConnectionEdit(connection, true, { true }, { connection.selection() }) { _, _ ->
            confirmed = true
        }
        assertFalse(edit!!.commit("corrected"))
        assertFalse(confirmed)
        assertEquals(EditorRange.cursor(8), connection.selection())
    }

    @Test
    fun transformedSelectedResultIsNotReselectedOnVerificationFailure() {
        val connection = FieldConnection("before typo after").apply {
            start = 7
            end = 11
            transformCommit = true
        }
        val edit = preparePromptConnectionEdit(connection, false, { true }, { connection.selection() }) { _, _ -> }
        assertFalse(edit!!.commit("fixed"))
        assertEquals("before FIXED after", connection.text)
        assertEquals(EditorRange.cursor(12), connection.selection())
    }

    @Test
    fun freeAndSelectedPromptsUseBoundedContextWithoutExtractedText() {
        for (selected in listOf(false, true)) {
            val prefix = "x".repeat(20_000)
            val connection = FieldConnection(prefix + "typo after").apply {
                exposeExtractedText = false
                start = prefix.length
                end = start + if (selected) 4 else 0
            }
            val edit = preparePromptConnectionEdit(connection, false, { true }, { connection.selection() }) { _, _ -> }
            assertNotNull(edit)
            assertTrue(edit!!.commit("fixed"))
            assertEquals(prefix + if (selected) "fixed after" else "fixedtypo after", connection.text)
        }
    }

    @Test
    fun paragraphWholeFieldsAreRefusedWithoutChangingSelection() {
        val connection = FieldConnection("paragraph\n")
        assertNull(preparePromptConnectionEdit(connection, true, { true }, { connection.selection() }) { _, _ -> })
        assertEquals(EditorRange.cursor(10), connection.selection())
    }

    @Test
    fun sentenceCorrectionChangesOnlyTheTypoAndPreservesFollowingTyping() {
        val connection = FieldConnection("prefix I has it. next after").apply { start = 21; end = start }
        assertTrue(commitVerifiedSentenceEdit(connection, "I has it. next", "I have it. next", 21, " after"))
        assertEquals("prefix I have it. next after", connection.text)
        assertEquals(EditorRange.cursor(22), connection.selection())
        assertEquals("ve", connection.lastCommit)
        assertEquals(EditorRange.normalized(11, 12), connection.selectionWrites.first())
    }

    @Test
    fun sentenceCorrectionCannotSendOrOverwriteMovedAndEditedTargets() {
        for (move in listOf(false, true)) {
            val connection = FieldConnection(if (move) "I has it." else "I edited it.").apply {
                if (move) { start = 2; end = 2 }
            }
            assertFalse(commitVerifiedSentenceEdit(connection, "I has it.", "I have it.", 9, ""))
            assertEquals(0, connection.commits)
            assertTrue(connection.selectionWrites.isEmpty())
        }
    }

    @Test
    fun rejectedSentenceEditRestoresCursorWithoutDeletingOriginalText() {
        val connection = FieldConnection("I has it.").apply { rejectCommit = true }
        assertFalse(commitVerifiedSentenceEdit(connection, "I has it.", "I have it.", 9, ""))
        assertEquals("I has it.", connection.text)
        assertEquals(EditorRange.cursor(9), connection.selection())
    }

    @Test
    fun narrowEditNeverSplitsASurrogatePair() {
        val connection = FieldConnection("I 👍 go.")
        assertTrue(commitVerifiedSentenceEdit(connection, connection.text, "I 👎 go.", 8, ""))
        assertEquals("I 👎 go.", connection.text)
        assertEquals("👎", connection.lastCommit)
        assertEquals(EditorRange.normalized(2, 4), connection.selectionWrites.first())
    }

    private class FieldConnection(var text: String) : BaseInputConnection(
        View(InstrumentationRegistry.getInstrumentation().targetContext), true,
    ) {
        var start = text.length
        var end = start
        var rejectCommit = false
        var clipSelection = false
        var filterCommit = false
        var transformCommit = false
        var exposeExtractedText = true
        var commits = 0
        var lastCommit: String? = null
        val selectionWrites = mutableListOf<EditorRange>()

        fun selection() = EditorRange.normalized(start, end)

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
            if (!exposeExtractedText) null else ExtractedText().also {
                it.text = text
                it.startOffset = 0
                it.partialStartOffset = -1
                it.partialEndOffset = -1
                it.selectionStart = start
                it.selectionEnd = end
            }

        override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence =
            text.substring(0, start).takeLast(length)

        override fun getTextAfterCursor(length: Int, flags: Int): CharSequence =
            text.substring(end).take(length)

        override fun getSelectedText(flags: Int): CharSequence = text.substring(start, end)
        override fun finishComposingText() = true
        override fun beginBatchEdit() = true
        override fun endBatchEdit() = true

        override fun setSelection(start: Int, end: Int): Boolean {
            selectionWrites.add(EditorRange.normalized(start, end))
            this.start = start
            this.end = if (clipSelection && start != end) (end - 1).coerceAtLeast(start) else end
            return true
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            commits++
            lastCommit = text.toString()
            if (rejectCommit) return false
            if (filterCommit) return true
            val replacement = text.toString().let { if (transformCommit) it.uppercase() else it }
            this.text = this.text.replaceRange(start, end, replacement)
            start += replacement.length
            end = start
            return true
        }
    }
}
