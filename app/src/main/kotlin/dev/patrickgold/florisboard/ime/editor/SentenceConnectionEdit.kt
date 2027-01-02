package dev.patrickgold.florisboard.ime.editor

import android.util.Log
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

internal fun commitVerifiedSentenceEdit(
    connection: InputConnection,
    expectedTail: String,
    replacement: String,
    expectedCursor: Int,
    expectedAfter: String,
): Boolean {
    fun selection(): EditorRange? {
        val text = connection.getExtractedText(ExtractedTextRequest(), 0) ?: return null
        if (text.selectionStart < 0 || text.selectionEnd < 0) return null
        return EditorRange.normalized(text.startOffset + text.selectionStart, text.startOffset + text.selectionEnd)
    }
    if (expectedTail.isEmpty() || selection() != EditorRange.cursor(expectedCursor) ||
        connection.getTextBeforeCursor(expectedTail.length, 0)?.toString() != expectedTail ||
        connection.getTextAfterCursor(512, 0)?.toString() != expectedAfter
    ) return false
    if (expectedTail == replacement) return true

    var prefix = expectedTail.commonPrefixWith(replacement).length
    if (prefix > 0 && prefix < expectedTail.length && expectedTail[prefix].isLowSurrogate()) prefix--
    var suffix = expectedTail.drop(prefix).commonSuffixWith(replacement.drop(prefix)).length
    if (suffix > 0 && suffix < expectedTail.length && expectedTail[expectedTail.length - suffix].isLowSurrogate()) suffix--
    val start = expectedCursor - expectedTail.length + prefix
    val end = expectedCursor - suffix
    val source = expectedTail.substring(prefix, expectedTail.length - suffix)
    val target = replacement.substring(prefix, replacement.length - suffix)
    val changedRange = EditorRange.normalized(start, end)
    var confirmed = false
    connection.beginBatchEdit()
    try {
        if (!connection.finishComposingText() || !connection.setSelection(start, end) ||
            selection() != changedRange ||
            (connection.getSelectedText(0)?.toString() ?: "") != source
        ) {
            Log.w("SentenceCorrection", "Editor refused the correction range")
            return false
        }
        if (!connection.commitText(target, 1)) {
            Log.w("SentenceCorrection", "Editor refused the correction")
            return false
        }
        val cursor = expectedCursor + replacement.length - expectedTail.length
        if (!connection.setSelection(cursor, cursor)) {
            Log.w("SentenceCorrection", "Editor refused to restore the typing cursor")
            return false
        }
        confirmed = selection() == EditorRange.cursor(cursor) &&
            connection.getTextBeforeCursor(replacement.length, 0)?.toString() == replacement &&
            connection.getTextAfterCursor(512, 0)?.toString() == expectedAfter
        if (!confirmed) Log.w("SentenceCorrection", "Editor did not confirm the correction")
        return confirmed
    } finally {
        if (!confirmed && selection() == changedRange &&
            (connection.getSelectedText(0)?.toString() ?: "") == source &&
            !connection.setSelection(expectedCursor, expectedCursor)
        ) {
            Log.w("SentenceCorrection", "Editor refused to restore the original cursor")
        }
        connection.endBatchEdit()
    }
}
