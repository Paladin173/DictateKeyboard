package dev.patrickgold.florisboard.ime.nlp.latin

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class EnglishContractionRestorationTest {
    @Test fun restoresClearNegativeContractionsButDefersValidAlternativeWords() {
        for ((word, form) in listOf("dont" to "don't", "doesnt" to "doesn't", "shouldnt" to "shouldn't")) {
            assertTrue(mayAutoRestoreEnglishContraction(word, form, false))
            assertFalse(mayAutoRestoreEnglishContraction(word, form, true))
        }
        for ((word, form) in listOf("cant" to "can't", "wont" to "won't", "ill" to "I'll", "its" to "it's", "well" to "we'll")) {
            assertFalse(mayAutoRestoreEnglishContraction(word, form, false))
        }
    }
}
