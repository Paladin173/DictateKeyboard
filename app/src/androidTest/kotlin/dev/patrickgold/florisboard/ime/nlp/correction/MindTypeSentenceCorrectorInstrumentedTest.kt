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

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MindTypeSentenceCorrectorInstrumentedTest {
    @Test
    fun correctsNoisySentenceUsingTheInstalledLocalModel() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Download MindType from Typing settings before this device test", MindTypeModelManager.isInstalled(context))

        val start = SystemClock.elapsedRealtime()
        val corrected = withContext(Dispatchers.Default) {
            MindTypeSentenceCorrector.correct(
                context,
                "i cant beleive this is happening.",
                emptySet(),
            )
        }
        Log.i(TAG, "Local sentence correction completed in ${SystemClock.elapsedRealtime() - start} ms")
        assertEquals("I can't believe this is happening.", corrected)
    }

    companion object {
        private const val TAG = "MindTypeDeviceTest"
    }
}
