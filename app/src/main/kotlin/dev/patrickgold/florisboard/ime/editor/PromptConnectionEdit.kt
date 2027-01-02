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

import android.util.Log
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import dev.patrickgold.florisboard.dictate.PromptEdit
import dev.patrickgold.florisboard.dictate.PromptFieldState
import kotlin.math.max
import kotlin.math.min

internal fun preparePromptConnectionEdit(
    connection: InputConnection,
    wholeField: Boolean,
    isTargetActive: () -> Boolean,
    cachedSelection: () -> EditorRange,
    onCommitted: (PromptFieldState, String) -> Unit,
): PromptEdit? {
    val limit = if (wholeField) 16_384 else 512
    fun read(): PromptFieldState? {
        if (!isTargetActive()) return null
        val extracted = connection.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = limit }, 0)
        if (wholeField && (extracted == null || extracted.startOffset != 0 ||
                extracted.partialStartOffset != -1 || extracted.text?.endsWith('\n') != false)
        ) return null
        val selection = if (extracted != null && extracted.selectionStart >= 0 && extracted.selectionEnd >= 0) {
            EditorRange.normalized(
                extracted.startOffset + extracted.selectionStart,
                extracted.startOffset + extracted.selectionEnd,
            )
        } else {
            cachedSelection().takeIf { it.isValid } ?: return null
        }
        val before = connection.getTextBeforeCursor(limit, 0)?.toString() ?: return null
        val after = connection.getTextAfterCursor(limit, 0)?.toString() ?: return null
        val selected = if (selection.isSelectionMode) connection.getSelectedText(0)?.toString() ?: return null else ""
        if (selected.length != selection.length || before.length > selection.start) return null
        val text = before + selected + after
        if (wholeField && (before.length != selection.start || after.length >= limit ||
                text.length >= limit || extracted?.text?.toString() != text)
        ) return null
        return PromptFieldState(text, before.length, before.length + selected.length, selection.start - before.length)
    }
    return PromptEdit.capture(wholeField, ::read) { target, text ->
        val before = read()
        var committed = false
        connection.beginBatchEdit()
        try {
            if (before == null || !connection.finishComposingText() ||
                (before != target && !connection.setSelection(target.offset + target.start, target.offset + target.end))
            ) {
                Log.w("PromptEdit", "Editor refused prompt selection")
                false
            } else if (read() != target) {
                Log.w("PromptEdit", "Editor changed before prompt insertion")
                false
            } else if (!connection.commitText(text, 1)) {
                Log.w("PromptEdit", "Editor refused prompt insertion")
                false
            } else {
                val cursor = target.offset + target.start + text.length
                val extracted = connection.getExtractedText(ExtractedTextRequest(), 0)
                val correctCursor = extracted == null ||
                    (extracted.startOffset + min(extracted.selectionStart, extracted.selectionEnd) == cursor &&
                        extracted.startOffset + max(extracted.selectionStart, extracted.selectionEnd) == cursor)
                committed = correctCursor &&
                    connection.getTextBeforeCursor(text.length, 0)?.toString() == text &&
                    connection.getTextAfterCursor(limit, 0)?.toString() == target.text.substring(target.end)
                if (committed) onCommitted(target, text) else Log.w("PromptEdit", "Editor did not confirm prompt insertion")
                committed
            }
        } finally {
            if (!committed && before != null && before != target && isTargetActive() &&
                read()?.text == before.text &&
                !connection.setSelection(before.offset + before.start, before.offset + before.end)
            ) {
                Log.w("PromptEdit", "Editor refused to restore prompt selection")
            }
            connection.endBatchEdit()
        }
    }
}
