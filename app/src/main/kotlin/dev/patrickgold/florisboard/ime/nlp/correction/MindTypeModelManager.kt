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

import android.content.Context
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Explicit, integrity-checked install of MindType's English sentence tagger.
 *
 * The model is downloaded only after the user asks for it. Inference is local; this class never uploads
 * input text. The fixed Hugging Face revision keeps every file and checksum reproducible.
 */
internal object MindTypeModelManager {
    private const val MODEL_DIR = "mindtype-tagger-v2.0"
    private const val REVISION = "e58cbb68c382a894a9f6de704fe385ec260f0949"
    private const val BASE_URL =
        "https://huggingface.co/Mindscend/mindtype-tagger-v2.0/resolve/$REVISION/onnx"

    private data class ModelFile(val name: String, val bytes: Long, val sha256: String) {
        val url: String get() = "$BASE_URL/$name"
    }

    private val files = listOf(
        ModelFile(
            "mindtype_tagger.onnx",
            26_700_289L,
            "cde26b40d62216c0b5680725b5e3f3b438f50cb6d02e05c395bf13059467da76",
        ),
        ModelFile(
            "tokenizer.json",
            1_113_060L,
            "7430be0917758ae85b0322ed2686b9e14e7cb322e2cafa5f87f526544ccd829b",
        ),
        ModelFile(
            "labels.json",
            297_669L,
            "1a8f56abf4ecf5adebf726c561c36c6f634309e2fca1857658df0ed22e504abd",
        ),
        ModelFile(
            "plausible_pairs.json",
            4_450L,
            "201a30cd6fcc129070c0637b4566820c7cb4d77ef3969a7575af591a17e281f4",
        ),
        ModelFile(
            "config.json",
            149L,
            "dde7552bfb73798ead6fbc9e14bb5b4aee062bf168b21341e69a16152a571241",
        ),
    )

    data class DownloadState(val downloaded: Long, val total: Long, val error: String? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var downloadJob: Job? = null
    private val _download = MutableStateFlow<DownloadState?>(null)
    val download: StateFlow<DownloadState?> = _download.asStateFlow()

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    fun modelDir(context: Context): File = File(context.applicationContext.filesDir, MODEL_DIR)

    fun isInstalled(context: Context): Boolean {
        val dir = modelDir(context)
        return files.all { File(dir, it.name).let { f -> f.isFile && f.length() == it.bytes } }
    }

    fun downloadAndEnable(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (downloadJob?.isActive == true) return
            _download.value = DownloadState(0, files.sumOf { it.bytes })
            downloadJob = scope.launch {
                try {
                    install(appContext)
                    val prefs by FlorisPreferenceStore
                    prefs.correction.autoSentenceGrammar.set(true).getOrThrow()
                    _download.value = null
                } catch (e: CancellationException) {
                    _download.value = null
                    throw e
                } catch (e: Exception) {
                    _download.value = DownloadState(
                        downloaded = _download.value?.downloaded ?: 0,
                        total = files.sumOf { it.bytes },
                        error = e.message ?: e.javaClass.simpleName,
                    )
                } finally {
                    synchronized(lock) { downloadJob = null }
                }
            }
        }
    }

    fun cancel() {
        synchronized(lock) { downloadJob?.cancel() }
    }

    fun clearFailure() {
        if (_download.value?.error != null) _download.value = null
    }

    suspend fun delete(context: Context): Boolean {
        val job = synchronized(lock) { downloadJob }
        job?.cancelAndJoin()
        return modelDir(context).let { !it.exists() || it.deleteRecursively() }
    }

    const val DOWNLOAD_BYTES = 28_115_617L

    private suspend fun install(context: Context) {
        val root = context.filesDir
        val staging = File(root, ".$MODEL_DIR.tmp")
        val target = modelDir(context)
        val previous = File(root, ".$MODEL_DIR.previous")
        staging.deleteRecursively()
        previous.deleteRecursively()
        check(staging.mkdirs()) { "Could not create model staging directory" }
        var oldMoved = false
        var installed = false
        try {
            var completed = 0L
            for (file in files) {
                downloadFile(file, File(staging, file.name), completed) { downloaded ->
                    _download.update { current ->
                        current?.copy(downloaded = downloaded) ?: current
                    }
                }
                completed += file.bytes
                _download.update { current -> current?.copy(downloaded = completed) }
            }

            if (target.exists()) {
                check(target.renameTo(previous)) { "Could not preserve the existing model install" }
                oldMoved = true
            }
            if (!staging.renameTo(target)) {
                staging.copyRecursively(target, overwrite = true)
                staging.deleteRecursively()
            }
            installed = true
            previous.deleteRecursively()
        } catch (e: Exception) {
            if (oldMoved && !installed) {
                target.deleteRecursively()
                previous.renameTo(target)
            }
            throw e
        } finally {
            staging.deleteRecursively()
            if (oldMoved && !installed && !target.exists()) previous.renameTo(target)
        }
    }

    private suspend fun downloadFile(
        file: ModelFile,
        target: File,
        baseProgress: Long,
        onProgress: (Long) -> Unit,
    ) {
        val request = Request.Builder().url(file.url).build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Model download failed (HTTP ${response.code})" }
            val body = response.body ?: error("Model download returned an empty response")
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            body.byteStream().use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        check(received <= file.bytes) { "Unexpected size for ${file.name}" }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        onProgress(baseProgress + received)
                    }
                }
            }
            check(received == file.bytes) { "Incomplete model file: ${file.name}" }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual == file.sha256) { "Integrity check failed for ${file.name}" }
        }
    }
}
