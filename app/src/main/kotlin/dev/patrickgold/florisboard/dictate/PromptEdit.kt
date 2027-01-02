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

data class PromptFieldState(val text: String, val start: Int, val end: Int, val offset: Int = 0)

/**
 * A one-shot prompt replacement. The reader must return null when the original editor session ends.
 * Reading the source does not select it: typing during generation must never replace the whole field.
 */
class PromptEdit private constructor(
    private val original: PromptFieldState,
    private val target: PromptFieldState,
    private val read: () -> PromptFieldState?,
    private val write: (PromptFieldState, String) -> Boolean,
) {
    val source: String = target.text.substring(target.start, target.end)
    private var consumed = false

    fun commit(text: String): Boolean {
        if (consumed) return false
        consumed = true
        if (read() != original) return false
        return write(target, text)
    }

    companion object {
        fun capture(
            wholeField: Boolean,
            read: () -> PromptFieldState?,
            write: (PromptFieldState, String) -> Boolean,
        ): PromptEdit? {
            val original = read() ?: return null
            if (original.offset < 0 || original.start !in 0..original.text.length ||
                original.end !in original.start..original.text.length
            ) return null
            val target = if (wholeField) original.copy(start = 0, end = original.text.length) else original
            return PromptEdit(original, target, read, write)
        }
    }
}
