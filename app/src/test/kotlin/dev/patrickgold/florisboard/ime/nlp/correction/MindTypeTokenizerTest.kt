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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertContentEquals

class MindTypeTokenizerTest {
    @Test
    fun `parses nested merge pairs and applies them in rank order`() {
        val tokenizer = MindTypeTokenizer.from(
            vocabulary = mapOf("Ġab" to 42, "[UNK]" to 3),
            merges = Json.parseToJsonElement("""[["Ġ","a"],["Ġa","b"]]""").jsonArray,
        )

        assertContentEquals(intArrayOf(42), tokenizer.encode(" ab"))
    }

    @Test
    fun `encodes non ascii text as its utf8 bytes`() {
        val tokenizer = MindTypeTokenizer.from(
            vocabulary = mapOf("Ã" to 12, "©" to 34, "[UNK]" to 3),
            merges = emptyList(),
        )

        assertContentEquals(intArrayOf(12, 34), tokenizer.encode("é"))
    }
}
