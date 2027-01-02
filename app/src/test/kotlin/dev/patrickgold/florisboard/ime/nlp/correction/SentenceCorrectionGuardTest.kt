package dev.patrickgold.florisboard.ime.nlp.correction

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SentenceCorrectionGuardTest {
    @Test fun acceptsMinimalGrammarAndSpellingButNotSemanticRewrites() {
        assertEquals("I can't believe it's already Friday.", constrainSentenceCorrection(
            "i cant beleive its already friday.", "I can't believe it's already Friday.", emptySet(),
        ))
        assertEquals("This is how bad the spellcheck is.", constrainSentenceCorrection(
            "This is how bad the soellcheck is.", "This is how bad the spellcheck is.", emptySet(),
        ))
        assertNull(constrainSentenceCorrection(
            "This is how bad the soellcheck is.", "This is how bad the essay is.", emptySet(),
        ))
        assertNull(constrainSentenceCorrection(
            "changes ti be as minimal ad possible", "Changes should be as minimal as possible.", emptySet(),
        ))
    }

    @Test fun preservesNamesUrlsNumbersAndNegation() {
        for ((original, output) in listOf(
            "I sent a message to Maralyn." to "I sent a message to Marilyn.",
            "Use https://example.com/api." to "Use https://example.com/ api.",
            "The total is 3.14." to "The total is 31.4.",
            "I do not want it." to "I do want it.",
            "I need xylara." to "I need xylora.",
            "I like this 👍." to "I like this 👎.",
        )) assertNull(constrainSentenceCorrection(original, output, setOf("xylara")))
        assertEquals("I'd like to go.", constrainSentenceCorrection("id like to go", "I would like to go.", emptySet()))
        assertEquals("Show me your ID.", constrainSentenceCorrection("show me your id", "Show me your ID.", emptySet()))
    }
}
