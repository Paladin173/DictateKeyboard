package dev.patrickgold.florisboard.ime.nlp.correction

import android.content.Context
import android.util.Log
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal object LocalSentenceCorrector {
    enum class Status { UNKNOWN, AVAILABLE, NEEDS_DOWNLOAD, DOWNLOADING, UNAVAILABLE, FAILED }
    data class State(val status: Status, val downloaded: Long = 0, val total: Long = 0, val error: String? = null)
    private val mutableState = MutableStateFlow(State(Status.UNKNOWN))
    val state = mutableState.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var applicationContext: Context? = null
    @Volatile internal var inferenceCount = 0L
        private set

    init {
        scope.launch {
            MindTypeModelManager.download.collect { download ->
                val context = applicationContext ?: return@collect
                if (download == null) {
                    refresh(context)
                } else {
                    mutableState.value = State(
                        if (download.error == null) Status.DOWNLOADING else Status.FAILED,
                        download.downloaded, download.total, download.error,
                    )
                }
            }
        }
    }

    private fun prepare(context: Context): Status {
        val status = when {
            !MindTypeModelManager.isInstalled(context) -> Status.NEEDS_DOWNLOAD
            MindTypeSentenceCorrector.prepare(context) -> Status.AVAILABLE
            else -> Status.FAILED
        }
        mutableState.value = State(status, error = if (status == Status.FAILED) "Local model could not be loaded" else null)
        return status
    }

    fun refresh(context: Context) {
        applicationContext = context.applicationContext
        scope.launch {
            if (MindTypeModelManager.download.value != null) return@launch
            mutex.withLock { prepare(context.applicationContext) }
        }
    }

    fun enable(context: Context) {
        applicationContext = context.applicationContext
        scope.launch {
            try {
                mutex.withLock {
                    MindTypeModelManager.clearFailure()
                    if (prepare(context.applicationContext) == Status.AVAILABLE) {
                        val prefs by FlorisPreferenceStore
                        prefs.correction.autoSentenceGrammar.set(true).getOrThrow()
                    } else {
                        MindTypeModelManager.downloadAndEnable(context.applicationContext)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LocalSentenceCorrection", "Could not enable the local model", e)
                mutableState.value = State(Status.FAILED, error = e.javaClass.simpleName)
            }
        }
    }

    suspend fun delete(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val prefs by FlorisPreferenceStore
            prefs.correction.autoSentenceGrammar.set(false).getOrThrow()
            MindTypeSentenceCorrector.release()
            check(MindTypeModelManager.delete(context.applicationContext)) { "Could not delete the local grammar model" }
            MindTypeModelManager.clearFailure()
            mutableState.value = State(Status.NEEDS_DOWNLOAD)
        }
    }

    suspend fun correct(context: Context, sentence: String, personalWords: Set<String>): String =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                require(sentence.isNotBlank() && sentence.length <= 512) { "Invalid local sentence length" }
                check(prepare(context.applicationContext) == Status.AVAILABLE) { "Local grammar model is not ready" }
                coroutineContext.ensureActive()
                inferenceCount++
                val suggestion = checkNotNull(MindTypeSentenceCorrector.correct(context, sentence.trimEnd(), personalWords)) {
                    mutableState.value = State(Status.FAILED, error = "Local grammar inference failed")
                    "Local grammar inference failed"
                }
                coroutineContext.ensureActive()
                // Agreement edits must settle together, not leave a partially corrected verb phrase.
                inferenceCount++
                val verified = checkNotNull(MindTypeSentenceCorrector.correct(context, suggestion, personalWords)) {
                    mutableState.value = State(Status.FAILED, error = "Local grammar verification failed")
                    "Local grammar verification failed"
                }
                coroutineContext.ensureActive()
                check(verified == suggestion) { "Local grammar proposed an unstable correction" }
                val corrected = constrainSentenceCorrection(sentence.trimEnd(), suggestion, personalWords)
                check(corrected != null) { "Local grammar proposed an unsafe rewrite" }
                corrected + sentence.takeLastWhile(Char::isWhitespace)
            }
        }

    fun release() {
        scope.launch {
            try {
                mutex.withLock {
                    MindTypeSentenceCorrector.release()
                    mutableState.value = State(Status.UNKNOWN)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LocalSentenceCorrection", "Could not release the local model: ${e.javaClass.simpleName}")
                mutableState.value = State(Status.FAILED, error = e.javaClass.simpleName)
            }
        }
    }
}
