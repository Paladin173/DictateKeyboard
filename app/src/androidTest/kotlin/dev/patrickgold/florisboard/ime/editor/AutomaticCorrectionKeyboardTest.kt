package dev.patrickgold.florisboard.ime.editor

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.ime.nlp.correction.LocalSentenceCorrector
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first

@RunWith(AndroidJUnit4::class)
class AutomaticCorrectionKeyboardTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val benchmarkPackage = instrumentation.context.packageName
    private val prefs by FlorisPreferenceStore
    private val manager by context.keyboardManager()
    private val editor by context.editorInstance()
    private val nlp by context.nlpManager()
    private val subtypes by context.subtypeManager()
    private val restorePreferences = mutableListOf<suspend () -> Unit>()
    private var originalInputMethod: String? = null
    private var inputMethodWasEnabled = true
    private val inputMethod get() = "${context.packageName}/dev.patrickgold.florisboard.FlorisImeService"

    @Before fun openControlledEditor() = runBlocking {
        originalInputMethod = device.executeShellCommand(
            "settings --user 0 get secure default_input_method",
        ).trim()
        inputMethodWasEnabled = device.executeShellCommand(
            "settings --user 0 get secure enabled_input_methods",
        ).trim().split(':').any { it.substringBefore(';') == inputMethod }
        device.executeShellCommand("ime enable --user 0 $inputMethod")
        device.executeShellCommand("ime set --user 0 $inputMethod")
        assertEquals(
            inputMethod,
            device.executeShellCommand("settings --user 0 get secure default_input_method").trim(),
        )
        val capitalization = prefs.correction.autoCapitalization.get()
        val doubleSpace = prefs.correction.doubleSpacePeriod.get()
        val suggestions = prefs.suggestion.enabled.get()
        val autoCorrect = prefs.suggestion.autoCorrect.get()
        val grammar = prefs.correction.autoSentenceGrammar.get()
        val keyPress = prefs.keyboard.enterSendsKeyPress.get()
        restorePreferences.add {
            prefs.correction.autoCapitalization.set(capitalization).getOrThrow()
            prefs.correction.doubleSpacePeriod.set(doubleSpace).getOrThrow()
            prefs.suggestion.enabled.set(suggestions).getOrThrow()
            prefs.suggestion.autoCorrect.set(autoCorrect).getOrThrow()
            prefs.correction.autoSentenceGrammar.set(grammar).getOrThrow()
            prefs.keyboard.enterSendsKeyPress.set(keyPress).getOrThrow()
        }
        prefs.correction.autoCapitalization.set(false).getOrThrow()
        prefs.correction.doubleSpacePeriod.set(false).getOrThrow()
        prefs.suggestion.enabled.set(true).getOrThrow()
        prefs.suggestion.autoCorrect.set(true).getOrThrow()
        prefs.correction.autoSentenceGrammar.set(true).getOrThrow()
        val models = dev.patrickgold.florisboard.ime.nlp.correction.MindTypeModelManager
        if (!models.isInstalled(context)) {
            check(InstrumentationRegistry.getArguments().getString("downloadGrammarModel") == "true") {
                "Install the local grammar model in Typing, or explicitly pass -e downloadGrammarModel true"
            }
            models.downloadAndEnable(context)
            kotlinx.coroutines.withTimeout(120_000) {
                models.download.first { it == null || it.error != null }
            }
            check(models.isInstalled(context)) { "Grammar model setup failed: ${models.download.value?.error}" }
        }
        val session = SystemClock.elapsedRealtimeNanos().toString()
        context.startActivity(Intent().setComponent(ComponentName(
            benchmarkPackage, CorrectionTestEditorActivity::class.java.name,
        )).putExtra("session", session).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue(device.wait(Until.hasObject(target("Dictate synthetic session").text(session)), 15_000))
        assertTrue(device.wait(Until.hasObject(target("Dictate synthetic message")), 15_000))
        device.findObject(target("Dictate synthetic message")).click()
        await(20_000) {
            editor.activeInfo.packageName == benchmarkPackage &&
                FlorisImeService.windowControllerOrNull()?.isWindowShown?.value == true && editorIsAtFieldStart()
        }
    }

    @After fun restoreSettings() = runBlocking {
        try {
            instrumentation.runOnMainSync { manager.onSentenceCorrectionSessionChanged() }
        } finally {
            try {
                restorePreferences.forEach { it() }
            } finally {
                originalInputMethod?.takeIf { it.isNotBlank() && it != "null" }?.let {
                    device.executeShellCommand("ime set --user 0 $it")
                }
                if (!inputMethodWasEnabled) {
                    device.executeShellCommand("ime disable --user 0 $inputMethod")
                }
            }
        }
    }

    @Test fun visibleImeCanProofreadWithoutOwningEditorActivity(): Unit = runBlocking {
        val started = SystemClock.elapsedRealtime()
        val corrected = kotlinx.coroutines.withTimeout(5_000) {
            LocalSentenceCorrector.correct(context, "i cant believe its already Friday.", emptySet())
        }
        assertEquals("I can't believe it's already Friday.", corrected)
        android.util.Log.i("SyntheticGrammarTiming", "externalIme elapsedMs=${SystemClock.elapsedRealtime() - started}")
    }

    @Test fun localGrammarKeepsCleanNamesNumbersNegationAndValidFunctionWords() = runBlocking {
        val clean = listOf(
            "I sent a message to Maralyn.", "Its fur is soft.", "Put an ad in the paper.",
            "I feel ill.", "This is my wont.", "We were there.", "They work well.",
            "The car is parked.", "I do not want to send it.", "Show me your ID.",
            "See https://example.com/api/v2 at 3.14 pm. \uD83D\uDE42",
            "I'll ping @dev when the API is ready.", "The value is 3.14, not 3.41.",
            "Turn it on in the morning.", "I'm gonna be late.",
        )
        for (sentence in clean) {
            assertEquals(sentence, LocalSentenceCorrector.correct(context, sentence, setOf("Maralyn")))
        }
    }

    @Test fun fastWordBoundaryCorrectionDoesNotNeedAPauseAndKeepsNextWord() {
        type("dont q")
        await { hasField("don't q") }
        device.findObject(target("Dictate clear synthetic message")).click()
        await { hasField("") && editorIsAtFieldStart() }
        type("hellp q")
        await { hasField("hello q") }
        device.findObject(target("Dictate clear synthetic message")).click()
        await { hasField("") && editorIsAtFieldStart() }
        type("soellcheck q")
        await { hasField("spellcheck q") }
    }

    @Test fun freshWordLookupCanCorrectCapturedWord() = runBlocking {
        for ((word, expected) in listOf("dont" to "don't", "hellp" to "hello")) {
            type(word)
            val captured = editor.activeContent
            assertTrue("The captured composing word must be the synthetic input", captured.composingText == word)
            val candidate = kotlinx.coroutines.withTimeout(1_500) {
                nlp.autoCommitCandidateFor(subtypes.activeSubtype, captured)
            }
            assertTrue("Synthetic lookup for $word expected $expected, actual=${candidate?.text}", candidate?.text == expected)
            device.findObject(target("Dictate clear synthetic message")).click()
            await { hasField("") && editorIsAtFieldStart() }
        }
    }

    @Test fun completedSentenceCorrectsWhileFollowingTypingSurvives() {
        type("i cant believe its already Friday. q")
        await(5_000) { field() == "I can't believe it's already Friday. q" }
        key(KeyCode.DELETE)
        await { field() == "I can't believe it's already Friday. " }
    }

    @Test fun enterWaitsForCorrectedTextAndDoesNotSubmitTwice() = runBlocking {
        prefs.keyboard.enterSendsKeyPress.set(true).getOrThrow()
        type("i cant believe its already Friday")
        val calls = LocalSentenceCorrector.inferenceCount
        val started = SystemClock.elapsedRealtime()
        instrumentation.runOnMainSync {
            dispatchKey(KeyCode.ENTER)
            dispatchKey(KeyCode.ENTER)
        }
        await(5_000) { sends() == "1" }
        assertTrue(sent() in setOf("I can't believe it's already Friday", "I can't believe it's already Friday."))
        assertTrue(SystemClock.elapsedRealtime() - started < 5_000)
        SystemClock.sleep(500)
        assertEquals("1", sends())
        assertEquals("Only one two-pass inference may start", 2L, LocalSentenceCorrector.inferenceCount - calls)
    }

    @Test fun ordinaryPunctuationAndTrailingEmojiDoNotSwallowEnter() {
        for (text in listOf("ok!!", "wait...", "really?!", "Thanks! :)", "Thanks! \uD83D\uDC4D")) {
            type(text)
            key(KeyCode.ENTER)
            await(5_000) { sends() == "1" }
            assertTrue(sent().isNotBlank())
            SystemClock.sleep(250)
            assertEquals("1", sends())
            device.findObject(target("Dictate clear synthetic message")).click()
            await { editorIsAtFieldStart() }
        }
    }

    @Test fun missingModelUsesNormalEnterWithoutInference() {
        val dir = dev.patrickgold.florisboard.ime.nlp.correction.MindTypeModelManager.modelDir(context)
        assertTrue("This test requires the installed grammar model", dir.isDirectory)
        val held = java.io.File(dir.parentFile, "${dir.name}.native-test-held")
        assertFalse("Do not overwrite a preserved model", held.exists())
        assertTrue(dir.renameTo(held))
        try {
            val calls = LocalSentenceCorrector.inferenceCount
            type("hello")
            key(KeyCode.ENTER)
            await(5_000) { sends() == "1" }
            assertEquals("hello", sent())
            assertEquals(calls, LocalSentenceCorrector.inferenceCount)
        } finally {
            assertTrue("Restore the model after missing-model validation", held.renameTo(dir))
        }
    }

    @Test fun grammarPreservesLearnedWordsOutsideTheUserDictionaries() = runBlocking {
        val store = dev.patrickgold.florisboard.ime.dictionary.LearnedWordsStore
        val hadWord = store.snapshot(context, "en")
            .entriesStartingWith("cant", 0.0, store.MAX_WORDS_PER_LANG).any { it.first.equals("cant", ignoreCase = true) }
        if (!hadWord) store.note(context, "cant", "cant", "en")
        try {
            type("i cant believe its already Friday")
            key(KeyCode.ENTER)
            await(5_000) { sends() == "1" }
            assertTrue("Learned spelling must survive contextual grammar", sent().contains(" cant "))
            assertTrue("Unprotected grammar still corrects", sent().contains("it's already Friday"))
        } finally {
            if (!hadWord) store.forgetWord(context, "cant", "en")
        }
    }

    @Test fun enterInTheMiddleOfMultilineTextPreservesBothSides() = runBlocking {
        prefs.keyboard.enterSendsKeyPress.set(false).getOrThrow()
        device.findObject(target("Dictate multiline synthetic field")).click()
        device.findObject(target("Dictate synthetic message")).click()
        await { editor.activeInfo.inputAttributes.flagTextMultiLine }
        type("hello world")
        device.findObject(target("Dictate place synthetic cursor")).click()
        await { editor.cursorPositionFromEditor() == 5 }
        key(KeyCode.ENTER)
        await { field() == "hello\n world" }
        assertEquals("0", sends())
    }

    @Test fun continuedTypingCancelsAnInFlightEnterWithoutSubmitting() {
        type("i cant go")
        instrumentation.runOnMainSync {
            dispatchKey(KeyCode.ENTER)
            dispatchKey('q'.code)
        }
        SystemClock.sleep(500)
        assertEquals("0", sends())
        assertTrue(field().endsWith("goq"))
    }

    @Test fun disabledAndPrivateFieldsNeverEnterModelInference() = runBlocking {
        prefs.correction.autoSentenceGrammar.set(false).getOrThrow()
        val calls = LocalSentenceCorrector.inferenceCount
        type("i cant go")
        key(KeyCode.ENTER)
        await { sends() == "1" }
        assertEquals(calls, LocalSentenceCorrector.inferenceCount)
        device.findObject(target("Dictate clear synthetic message")).click()
        prefs.correction.autoSentenceGrammar.set(true).getOrThrow()
        device.findObject(target("Dictate private synthetic field")).click()
        await { manager.activeState.keyVariation == dev.patrickgold.florisboard.ime.text.key.KeyVariation.PASSWORD }
        type("i cant go")
        key(KeyCode.ENTER)
        await { sends() == "1" }
        assertEquals(calls, LocalSentenceCorrector.inferenceCount)
    }

    private fun type(text: String) {
        for (character in text) {
            key(character.code)
            SystemClock.sleep(10)
        }
    }

    private fun key(code: Int) = instrumentation.runOnMainSync {
        dispatchKey(code)
    }

    private fun dispatchKey(code: Int) {
        assertEquals("Typing must remain in the controlled editor", benchmarkPackage, editor.activeInfo.packageName)
        val data = TextKeyData(type = KeyType.CHARACTER, code = code, label = code.toChar().toString())
        manager.onInputKeyDown(data)
        manager.onInputKeyUp(data)
    }

    private fun target(description: String) = By.pkg(benchmarkPackage).desc(description)
    private fun field() = device.findObject(target("Dictate synthetic message")).text.orEmpty()
    private fun hasField(text: String) = device.hasObject(target("Dictate synthetic message").text(text))
    private fun editorIsAtFieldStart() = editor.activeContent.selection == EditorRange.cursor(0) &&
        editor.activeContent.textBeforeSelection.isEmpty() && editor.cursorPositionFromEditor() == 0
    private fun sends() = device.findObject(target("Dictate synthetic send count")).text
    private fun sent() = device.findObject(target("Dictate synthetic sent text")).text
    private fun await(limit: Long = 2_000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + limit
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
        assertTrue(
            "Controlled keyboard condition did not become true; controlledEditor=" +
                "${editor.activeInfo.packageName == benchmarkPackage}, " +
                "visibleIme=${FlorisImeService.windowControllerOrNull()?.isWindowShown?.value}, " +
                "cachedCursor=${editor.activeContent.selection}, nativeCursor=${editor.cursorPositionFromEditor()}, " +
                "cachedLength=${editor.activeContent.textBeforeSelection.length}, " +
                "variation=${manager.activeState.keyVariation}, incognito=${manager.activeState.isIncognitoMode}, " +
                "language=${subtypes.activeSubtype.primaryLocale.language}",
            condition(),
        )
    }
}
