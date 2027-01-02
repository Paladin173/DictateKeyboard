package dev.patrickgold.florisboard.ime.nlp.latin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CompoundCorrectionTest {
    private val vocabulary = setOf("spell", "check", "book", "shop", "ship")
    private val alphabet = ('a'..'z').toSet()
    private fun distance(a: Char, b: Char): Float? = when (setOf(a, b)) {
        setOf('o', 'p'), setOf('k', 'o'), setOf('k', 'i') -> 1f
        else -> null
    }

    @Test fun restoresOneNeighborSlipInAnOtherwiseMissingCompound() {
        assertEquals("spellcheck", neighboringCompoundCorrection(
            "soellcheck", alphabet, vocabulary::contains, ::distance,
        ))
        assertNull(neighboringCompoundCorrection("sellcheck", alphabet, vocabulary::contains, ::distance))
    }

    @Test fun preservesAlreadyValidCompoundsAndAmbiguousReadings() {
        assertNull(neighboringCompoundCorrection("spellcheck", alphabet, vocabulary::contains, ::distance))
        assertNull(neighboringCompoundCorrection("bookshop", alphabet, vocabulary::contains, ::distance))
        assertNull(neighboringCompoundCorrection("bookshkp", alphabet, vocabulary::contains, ::distance))
    }

    @Test fun requiresCommonComponentsAndActualLayoutEvidence() {
        assertNull(neighboringCompoundCorrection("soellcheck", alphabet, { it == "spell" }, ::distance))
        assertNull(neighboringCompoundCorrection("soellcheck", alphabet, vocabulary::contains) { _, _ -> null })
        assertNull(neighboringCompoundCorrection("soellcheck", alphabet, vocabulary::contains) { _, _ -> 4f })
    }
}
