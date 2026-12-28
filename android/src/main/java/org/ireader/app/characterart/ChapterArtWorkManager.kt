package org.ireader.app.characterart

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ireader.domain.preferences.prefs.ReaderPreferences
import ireader.domain.services.characterart.ChapterArtQueueScheduler
import ireader.domain.services.characterart.ChapterArtQueueWorker
import ireader.domain.services.characterart.ImageProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Durable Android executor. API keys are deliberately read from app preferences at execution
 * time and are never copied into WorkManager's persisted input Data.
 */
class ChapterArtWorkManagerWorker(
    appContext: Context,
    params: WorkerParameters,
    private val queueWorker: ChapterArtQueueWorker,
    private val preferences: ReaderPreferences
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val providerName = inputData.getString(KEY_PROVIDER)
            ?: return@withContext Result.failure(
                Data.Builder().putString(KEY_ERROR, "Missing image provider").build()
            )
        val provider = runCatching { ImageProvider.valueOf(providerName) }.getOrNull()
            ?: return@withContext Result.failure(
                Data.Builder().putString(KEY_ERROR, "Unknown image provider: $providerName").build()
            )
        val apiKey = when (provider) {
            ImageProvider.GEMINI -> preferences.geminiApiKey().get()
            ImageProvider.POLLINATIONS -> preferences.pollinationsApiKey().get()
            ImageProvider.HUGGING_FACE -> preferences.huggingFaceApiKey().get()
            ImageProvider.STABILITY_AI -> preferences.stabilityAiApiKey().get()
            ImageProvider.QWEN_FAST -> ""
        }
        if (provider.requiresApiKey && apiKey.isBlank()) {
            return@withContext Result.failure(
                Data.Builder().putString(KEY_ERROR, "The selected image provider has no API key").build()
            )
        }

        try {
            val summary = queueWorker.runPending(
                provider = provider,
                apiKey = apiKey,
                defaultModelId = preferences.characterArtImageModel(provider.name).get()
                    .ifBlank { preferences.characterArtImageModel().get() }
                    .ifBlank { null },
                maxTasks = MAX_TASKS_PER_RUN
            )
            if (summary.remaining > 0 && !isStopped) {
                // Continue with a fresh work request instead of consuming WorkManager's
                // finite retry budget for normal queue pagination.
                AndroidChapterArtQueueScheduler(applicationContext).schedule(providerName)
            }
            Result.success(
                Data.Builder()
                    .putInt(KEY_SUCCEEDED, summary.succeeded)
                    .putInt(KEY_FAILED, summary.failed)
                    .putInt(KEY_REMAINING, summary.remaining)
                    .build()
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_PROVIDER = "chapter_art_provider"
        const val KEY_ERROR = "chapter_art_error"
        const val KEY_SUCCEEDED = "chapter_art_succeeded"
        const val KEY_FAILED = "chapter_art_failed"
        const val KEY_REMAINING = "chapter_art_remaining"
        const val UNIQUE_WORK_NAME = "ireader_chapter_art_queue"
        const val MAX_TASKS_PER_RUN = 5
    }
}

/** Schedules unique network-constrained work so Android can resume after process death/reboot. */
class AndroidChapterArtQueueScheduler(
    private val context: Context
) : ChapterArtQueueScheduler {

    override fun schedule(providerName: String): Boolean {
        val request = OneTimeWorkRequestBuilder<ChapterArtWorkManagerWorker>()
            .setInputData(
                Data.Builder()
                    .putString(ChapterArtWorkManagerWorker.KEY_PROVIDER, providerName)
                    .build()
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            // Process a small batch per run; WorkManager retries the chain while tasks remain.
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            ChapterArtWorkManagerWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
        return true
    }
}
