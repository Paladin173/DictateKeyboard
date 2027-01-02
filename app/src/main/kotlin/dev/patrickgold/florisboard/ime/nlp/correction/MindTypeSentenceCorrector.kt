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

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

private const val TAG = "MindTypeCorrection"
private const val BOS_ID = 1
private const val MAX_INPUT_TOKENS = 150
private const val KEEP_BIAS = 4.0f
private const val NUM_LABELS = 15_000

/**
 * Conservative local English sentence correction. It is intentionally a tagger, not a text-generation
 * interface: the model can make bounded edits but cannot execute arbitrary user prompts.
 */
internal object MindTypeSentenceCorrector {
    @Volatile
    private var tagger: MindTypeTagger? = null
    private val lock = Any()

    private fun active(context: Context): MindTypeTagger? =
        tagger ?: synchronized(lock) {
            tagger ?: runCatching {
                MindTypeTagger.load(MindTypeModelManager.modelDir(context.applicationContext))
            }.onFailure {
                Log.w(TAG, "Local sentence correction is unavailable", it)
            }.getOrNull()?.also { tagger = it }
        }

    fun prepare(context: Context): Boolean = active(context) != null

    fun correct(context: Context, sentence: String, personalWords: Set<String>): String? {
        if (sentence.isBlank()) return sentence
        val active = active(context) ?: return null
        return synchronized(active) { active.correct(sentence, personalWords) }
    }

    fun release() {
        synchronized(lock) {
            tagger?.let { active ->
                synchronized(active) { active.close() }
            }
            tagger = null
        }
    }
}

private class MindTypeTagger(
    private val environment: OrtEnvironment,
    private val session: OrtSession,
    private val tokenizer: MindTypeTokenizer,
    private val labels: List<String>,
    private val plausiblePairs: Set<String>,
) {
    fun close() = session.close()

    fun correct(sentence: String, personalWords: Set<String>): String? = runCatching {
        val core = sentence.trimEnd()
        val trailingWhitespace = sentence.substring(core.length)
        val words = splitWords(core)
        if (words.isEmpty() || words.size > MAX_INPUT_TOKENS) return sentence
        val protectedRanges = PROTECTED_SPAN.findAll(core).map { it.range }.toList()
        val ids = ArrayList<Long>(MAX_INPUT_TOKENS)
        ids.add(BOS_ID.toLong())
        val starts = IntArray(words.size)
        val modelWords = words.map { it.text.replace('’', '\'') }
        modelWords.forEachIndexed { index, word ->
            starts[index] = ids.size
            val pieceIds = tokenizer.encode(" $word")
            if (ids.size + pieceIds.size > MAX_INPUT_TOKENS + 1) return null
            pieceIds.forEach { ids.add(it.toLong()) }
        }

        val input = LongArray(ids.size) { ids[it] }
        val mask = LongArray(ids.size) { 1L }
        val inputTensor = OnnxTensor.createTensor(environment, arrayOf(input))
        val maskTensor = OnnxTensor.createTensor(environment, arrayOf(mask))
        val decisions = try {
            session.run(mapOf("ids" to inputTensor, "mask" to maskTensor)).use { result ->
                val logits = result.get(0) as OnnxTensor
                val output = logits.floatBuffer
                require(logits.info.shape.contentEquals(longArrayOf(1, ids.size.toLong(), NUM_LABELS.toLong()))) {
                    "Unexpected MindType output shape"
                }
                words.indices.map { index ->
                    val offset = starts[index] * NUM_LABELS
                    var bestIndex = 0
                    val keepValue = output.get(offset)
                    var bestValue = keepValue
                    for (labelIndex in 1 until NUM_LABELS) {
                        val value = output.get(offset + labelIndex)
                        if (value > bestValue) {
                            bestIndex = labelIndex
                            bestValue = value
                        }
                    }
                    val label = labels[bestIndex]
                    if (bestValue - keepValue > taggerLabelMargin(modelWords[index], label)) label else "KEEP"
                }
            }
        } finally {
            inputTensor.close()
            maskTensor.close()
        }
        val lowerVocabulary = personalWords.mapTo(HashSet()) { it.lowercase().replace('’', '\'') }
        applyLabels(words, decisions, lowerVocabulary, protectedRanges, core) + trailingWhitespace
    }.onFailure {
        Log.w(TAG, "Local sentence correction failed", it)
    }.getOrNull()

    private fun applyLabels(
        words: List<CorrectionWord>,
        labels: List<String>,
        personalWords: Set<String>,
        protectedRanges: List<IntRange>,
        sentence: String,
    ): String {
        val output = StringBuilder(sentence.length + 16)
        words.forEachIndexed { index, word ->
            val label = labels[index]
            val protected = isProtected(word, index, words, personalWords, protectedRanges)
            val deleted = !protected && label == "DELETE" && word.text.lowercase() in DELETABLE_WORDS
            if (!appendWhitespaceForWord(output, word.leadingWhitespace, deleted)) return@forEachIndexed
            if (protected) {
                output.append(word.text)
                return@forEachIndexed
            }
            when {
                label == "KEEP" -> output.append(word.text)
                deleted -> Unit
                label == "\$CASE_CAP" && (isSentenceStart(words, index) || word.text == "i") ->
                    output.append(word.text.replaceFirstChar { it.uppercase() })
                label == "\$CASE_UP" && word.text == "i" -> output.append("I")
                label.startsWith("REPLACE_") -> {
                    val replacement = label.removePrefix("REPLACE_")
                    if (isPlausibleReplacement(word.text, replacement)) {
                        output.append(matchCase(word.text, replacement, isSentenceStart(words, index)))
                    } else {
                        output.append(word.text)
                    }
                }
                label.startsWith("APPEND_") -> {
                    val appended = label.removePrefix("APPEND_")
                    if (appended in APPENDABLE_WORDS || appended in PUNCTUATION) {
                        output.append(word.text)
                        if (appended in PUNCTUATION || appended.startsWith("'")) {
                            output.append(appended)
                        } else {
                            output.append(' ').append(appended)
                        }
                    } else {
                        output.append(word.text)
                    }
                }
                else -> output.append(word.text)
            }
        }
        return output.toString()
    }

    private fun isProtected(
        word: CorrectionWord,
        index: Int,
        words: List<CorrectionWord>,
        personalWords: Set<String>,
        protectedRanges: List<IntRange>,
    ): Boolean {
        val start = word.start
        val end = word.end
        if (protectedRanges.any { it.first <= end && it.last >= start }) return true
        if (word.text.any(Char::isDigit)) return true
        if (word.text.lowercase().replace('’', '\'') in personalWords) return true
        if (LATIN_WORD.matches(word.text)) {
            if (word.text.drop(1).any(Char::isUpperCase)) return true
            if (word.text.firstOrNull()?.isUpperCase() == true && !isSentenceStart(words, index)) {
                return !word.text.startsWith("I")
            }
            return false
        }
        return word.text !in PUNCTUATION
    }

    private fun isPlausibleReplacement(source: String, target: String): Boolean {
        return isPlausibleTaggerReplacement(source, target, plausiblePairs)
    }

    companion object {
        fun load(dir: File): MindTypeTagger {
            val json = Json.parseToJsonElement(File(dir, "tokenizer.json").readText()).jsonObject
            val model = json.getValue("model").jsonObject
            val tokenizer = MindTypeTokenizer.from(
                vocabulary = model.getValue("vocab").jsonObject.mapValues { it.value.jsonPrimitive.int },
                merges = model.getValue("merges").jsonArray,
            )
            val labels = Json.parseToJsonElement(File(dir, "labels.json").readText())
                .jsonArray.map { it.jsonPrimitive.content }
            require(labels.size == NUM_LABELS) { "Unexpected MindType label count" }
            val pairs = Json.parseToJsonElement(File(dir, "plausible_pairs.json").readText())
                .jsonArray.mapTo(HashSet()) { it.jsonPrimitive.content }
            val environment = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                setInterOpNumThreads(1)
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val session = try {
                environment.createSession(File(dir, "mindtype_tagger.onnx").absolutePath, options)
            } finally {
                options.close()
            }
            return MindTypeTagger(environment, session, tokenizer, labels, pairs)
        }
    }
}

internal class MindTypeTokenizer private constructor(
    private val vocabulary: Map<String, Int>,
    private val mergeRanks: Map<String, Int>,
    private val unknownId: Int,
) {
    fun encode(text: String): IntArray {
        val byteEncoded = byteEncode(text)
        val pieces = byteEncoded.map { it.toString() }.toMutableList()
        while (pieces.size > 1) {
            var bestIndex = -1
            var bestRank = Int.MAX_VALUE
            for (index in 0 until pieces.lastIndex) {
                val rank = mergeRanks[pairKey(pieces[index], pieces[index + 1])] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestIndex = index
                }
            }
            if (bestIndex < 0) break
            val left = pieces[bestIndex]
            val right = pieces[bestIndex + 1]
            val merged = left + right
            val next = ArrayList<String>(pieces.size - 1)
            var index = 0
            while (index < pieces.size) {
                if (index < pieces.lastIndex && pieces[index] == left && pieces[index + 1] == right) {
                    next.add(merged)
                    index += 2
                } else {
                    next.add(pieces[index])
                    index++
                }
            }
            pieces.clear()
            pieces.addAll(next)
        }
        return IntArray(pieces.size) { vocabulary[pieces[it]] ?: unknownId }
    }

    companion object {
        fun from(vocabulary: Map<String, Int>, merges: JsonArray): MindTypeTokenizer =
            from(
                vocabulary = vocabulary,
                merges = merges.map { merge ->
                    val pair = merge.jsonArray
                    require(pair.size == 2) { "Unexpected MindType tokenizer merge" }
                    pair[0].jsonPrimitive.content to pair[1].jsonPrimitive.content
                },
            )

        fun from(vocabulary: Map<String, Int>, merges: List<Pair<String, String>>): MindTypeTokenizer {
            val ranks = merges.mapIndexed { rank, merge ->
                pairKey(merge.first, merge.second) to rank
            }.toMap()
            return MindTypeTokenizer(vocabulary, ranks, vocabulary["[UNK]"] ?: 3)
        }

        private fun byteEncode(text: String): String {
            val bytes = text.toByteArray(Charsets.UTF_8)
            return buildString(bytes.size) {
                for (byte in bytes) append(BYTE_TO_CHAR[byte.toInt() and 0xff])
            }
        }

        private val BYTE_TO_CHAR: CharArray = run {
            val visible = (33..126).toMutableList() + (161..172) + (174..255)
            val mapped = CharArray(256)
            var extra = 0
            for (byte in 0..255) {
                mapped[byte] = if (byte in visible) {
                    byte.toChar()
                } else {
                    (256 + extra++).toChar()
                }
            }
            mapped
        }

        private fun pairKey(left: String, right: String) = "$left\u0000$right"
    }
}

private data class CorrectionWord(
    val text: String,
    val leadingWhitespace: String,
    val start: Int,
    val end: Int,
)

internal fun appendWhitespaceForWord(output: StringBuilder, leadingWhitespace: String, deleted: Boolean): Boolean {
    if (deleted) return false
    if (output.isNotEmpty()) output.append(leadingWhitespace)
    return true
}

private fun splitWords(text: String): List<CorrectionWord> {
    val matches = WORD.findAll(text)
    val words = ArrayList<CorrectionWord>()
    var previousEnd = 0
    for (match in matches) {
        words.add(
            CorrectionWord(
                text = match.value,
                leadingWhitespace = text.substring(previousEnd, match.range.first),
                start = match.range.first,
                end = match.range.last,
            ),
        )
        previousEnd = match.range.last + 1
    }
    return words
}

private fun isSentenceStart(words: List<CorrectionWord>, index: Int): Boolean {
    var previous = index - 1
    while (previous >= 0 && words[previous].text in OPENING_PUNCTUATION) previous--
    return previous < 0 || words[previous].text in SENTENCE_END_PUNCTUATION
}

private fun matchCase(source: String, replacement: String, atSentenceStart: Boolean): String {
    if (source.length > 1 && source.all(Char::isUpperCase)) return replacement.uppercase()
    if (source.firstOrNull()?.isUpperCase() == true && (atSentenceStart || source.startsWith("I"))) {
        return replacement.replaceFirstChar { it.uppercase() }
    }
    if (source.firstOrNull()?.isLowerCase() == true && replacement.firstOrNull()?.isUpperCase() == true) {
        return replacement.replaceFirstChar { it.lowercase() }
    }
    return replacement
}

private fun editDistanceAtMostTwo(left: String, right: String): Boolean {
    if (kotlin.math.abs(left.length - right.length) > 2) return false
    var previous = IntArray(right.length + 1) { it }
    for (i in left.indices) {
        val current = IntArray(right.length + 1)
        current[0] = i + 1
        var rowMin = current[0]
        for (j in right.indices) {
            current[j + 1] = minOf(
                previous[j + 1] + 1,
                current[j] + 1,
                previous[j] + if (left[i] == right[j]) 0 else 1,
            )
            rowMin = minOf(rowMin, current[j + 1])
        }
        if (rowMin > 2) return false
        previous = current
    }
    return previous.last() <= 2
}

private val WORD = Regex("""[\p{L}\p{N}]+(?:['’][\p{L}\p{N}]+)*|[^\s]""")
private val LATIN_WORD = Regex("""[A-Za-z]+(?:['’][A-Za-z]+)*""")
private val PUNCTUATION = setOf(".", ",", "!", "?", ";", ":")
private val OPENING_PUNCTUATION = setOf("\"", "“", "'", "‘", "(")
private val SENTENCE_END_PUNCTUATION = setOf(".", "!", "?")
private val DELETABLE_WORDS = setOf("more", "most", "of", "the", "a", "an", "to", "is", "are")
private val APPENDABLE_WORDS = setOf("a", "an", "the", "to", "is", "are", "am", "was", "were", "be", "have", "has")
private val PROTECTED_SPAN = Regex(
    """(?i:https?://\S+|www\.\S+|[\w.+-]+@(?:[\w-]+\.)+[A-Za-z]{2,}|(?:[\w-]+\.)+[A-Za-z]{2,}(?:/\S*)?|\d+(?:[.,:/]\d+)+|\d+(?:st|nd|rd|th)\b|(?:\b[A-Za-z]\.){2,})"""
)
private val CONFUSION_PAIRS = setOf(
    "its→it's", "it's→its", "their→there", "there→their", "they're→their", "their→they're",
    "your→you're", "you're→your", "were→we're", "we're→were", "to→too", "too→to",
    "then→than", "than→then", "id→if", "id→i'd", "dont→don't", "cant→can't",
    "ti→to", "di→do", "ad→as", "go→goes", "goes→go", "has→have", "have→has",
    "do→does", "does→do", "dont→doesn't", "don't→doesn't", "doesnt→don't", "doesn't→don't",
)

private val LOWER_MARGIN_PAIRS = setOf(
    "ad→as", "its→it's", "dont→doesn't", "don't→doesn't",
)

internal fun taggerLabelMargin(source: String, label: String): Float {
    if (!label.startsWith("REPLACE_")) return KEEP_BIAS
    val pair = source.lowercase().replace('’', '\'') + "→" +
        label.removePrefix("REPLACE_").lowercase().replace('’', '\'')
    return if (pair in LOWER_MARGIN_PAIRS) 3.0f else KEEP_BIAS
}

internal fun isPlausibleTaggerReplacement(
    source: String,
    target: String,
    plausiblePairs: Set<String> = emptySet(),
): Boolean {
    val from = source.lowercase().replace('’', '\'')
    val to = target.lowercase().replace('’', '\'')
    if (from == to) return true
    if ("$from→$to" in plausiblePairs || "$from→$to" in CONFUSION_PAIRS) return true
    if (!LATIN_WORD.matches(target)) return false
    return minOf(from.length, to.length) >= 4 && editDistanceAtMostTwo(from, to)
}
