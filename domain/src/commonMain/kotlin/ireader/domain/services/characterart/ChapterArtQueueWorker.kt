package ireader.domain.services.characterart

import ireader.core.io.FileSystem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock


/**
 * Platform hook for durable queue execution. Android uses WorkManager; platforms without
 * an OS background scheduler return false and keep the foreground coroutine fallback.
 */
fun interface ChapterArtQueueScheduler {
    fun schedule(providerName: String): Boolean
}

object NoOpChapterArtQueueScheduler : ChapterArtQueueScheduler {
    override fun schedule(providerName: String): Boolean = false
}

interface ChapterArtImageStore {
    suspend fun save(task: ChapterArtTask, image: GeneratedImage): String
}

/** Stores generated chapter illustrations in the app private data directory. */
class FileSystemChapterArtImageStore(private val fileSystem: FileSystem) : ChapterArtImageStore {
    override suspend fun save(task: ChapterArtTask, image: GeneratedImage): String {
        val directory = fileSystem.getDataDirectory().resolve("chapter-art")
        directory.mkdirs()
        val safeId = task.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .ifBlank { "chapter-${task.chapterIndex}-${task.paragraphIndex}" }
        val extension = when (image.mimeType.substringAfter('/').lowercase()) {
            "jpeg", "jpg" -> "jpg"
            "webp" -> "webp"
            else -> "png"
        }
        // A new filename per generation prevents image-loader caches from showing stale art.
        val file = directory.resolve("$safeId-${task.updatedAt}.$extension")
        file.writeBytes(image.bytes)
        return file.path
    }
}

/**
 * Foreground queue executor. Generated image bytes are written to the app-private data directory.
 *
 * Processing is intentionally serial in this first version: it avoids racing preference-backed
 * queue updates and respects providers with strict request limits. maxConcurrent remains a
 * queue-level setting for a later worker implementation.
 */
class ChapterArtQueueWorker(
    private val settings: ChapterArtTaskQueueStore,
    private val imageGenerator: CharacterArtImageGenerator,
    private val imageStore: ChapterArtImageStore,
    private val clock: () -> Long
) {
    private val runMutex = Mutex()

    data class RunSummary(
        val succeeded: Int,
        val failed: Int,
        val remaining: Int
    )

    suspend fun runPending(
        provider: ImageProvider,
        apiKey: String,
        defaultModelId: String? = null,
        defaultStyle: String = "digital art",
        maxTasks: Int = Int.MAX_VALUE
    ): RunSummary = runMutex.withLock {
        val recovered = ChapterArtTaskQueueManager.recoverInterrupted(settings.loadTaskQueue(), clock())
        settings.saveTaskQueue(recovered)
        if (provider.requiresApiKey && apiKey.isBlank()) {
            return@withLock RunSummary(succeeded = 0, failed = 0, remaining = pendingCount())
        }

        var succeeded = 0
        var failed = 0
        var processed = 0
        val taskLimit = maxTasks.coerceAtLeast(1)
        val excludedTaskIds = mutableSetOf<String>()
        while (processed < taskLimit) {
            val current = settings.loadTaskQueue()
            val (claimedQueue, task) = ChapterArtTaskQueueManager.claimNext(current, clock(), excludedTaskIds)
            if (task == null) break
            processed++
            settings.saveTaskQueue(claimedQueue)

            try {
                val prompt = task.prompt.ifBlank { task.selection }
                val generated = imageGenerator.generateImage(
                    provider = provider,
                    apiKey = apiKey,
                    prompt = prompt,
                    characterName = task.characterName,
                    bookTitle = task.bookTitle.ifBlank { task.bookId },
                    style = task.style.ifBlank { defaultStyle },
                    modelId = task.modelId ?: defaultModelId
                )
                generated.fold(
                    onSuccess = { image ->
                        // The task may have been cancelled while the provider was generating.
                        val latest = settings.loadTaskQueue()
                        val latestTask = latest.tasks.firstOrNull { it.id == task.id }
                        if (latestTask?.status != ChapterArtTaskStatus.CANCELLED) {
                            val uri = imageStore.save(task, image)
                            val afterSave = settings.loadTaskQueue()
                            if (afterSave.tasks.firstOrNull { it.id == task.id }?.status != ChapterArtTaskStatus.CANCELLED) {
                                settings.saveTaskQueue(
                                    ChapterArtTaskQueueManager.complete(afterSave, task.id, clock(), uri)
                                )
                                succeeded++
                            }
                        }
                    },
                    onFailure = { error ->
                        excludedTaskIds += task.id
                        val latest = settings.loadTaskQueue()
                        if (latest.tasks.firstOrNull { it.id == task.id }?.status != ChapterArtTaskStatus.CANCELLED) {
                            settings.saveTaskQueue(
                                ChapterArtTaskQueueManager.fail(
                                    latest,
                                    task.id,
                                    error.message ?: "图片生成失败",
                                    clock()
                                )
                            )
                            failed++
                        }
                    }
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // Leave the claimed task retryable instead of swallowing coroutine cancellation.
                val latest = settings.loadTaskQueue()
                val running = latest.tasks.firstOrNull { it.id == task.id }
                if (running?.status == ChapterArtTaskStatus.RUNNING) {
                    settings.saveTaskQueue(
                        latest.copy(tasks = latest.tasks.map {
                            if (it.id == task.id) it.copy(
                                status = ChapterArtTaskStatus.PENDING,
                                updatedAt = clock(),
                                error = "任务执行被取消"
                            ) else it
                        })
                    )
                }
                throw cancelled
            } catch (error: Exception) {
                excludedTaskIds += task.id
                val latest = settings.loadTaskQueue()
                if (latest.tasks.firstOrNull { it.id == task.id }?.status != ChapterArtTaskStatus.CANCELLED) {
                    settings.saveTaskQueue(
                        ChapterArtTaskQueueManager.fail(
                            latest,
                            task.id,
                            error.message ?: "图片生成失败",
                            clock()
                        )
                    )
                    failed++
                }
            }
        }

        RunSummary(succeeded, failed, pendingCount())
    }

    fun enqueue(
        tasks: List<ChapterArtTask>,
        retryFailed: Boolean = false,
        forceRegenerate: Boolean = false
    ) {
        val queue = settings.loadTaskQueue()
        settings.saveTaskQueue(
            ChapterArtTaskQueueManager.enqueue(queue, tasks, retryFailed, forceRegenerate)
        )
    }

    fun currentQueue(): ChapterArtTaskQueue = settings.loadTaskQueue()

    fun cancel(taskId: String) {
        val queue = settings.loadTaskQueue()
        settings.saveTaskQueue(ChapterArtTaskQueueManager.cancel(queue, taskId, clock()))
    }

    fun retryFailed() {
        val queue = settings.loadTaskQueue()
        settings.saveTaskQueue(ChapterArtTaskQueueManager.retryFailed(queue, clock()))
    }

    fun clearCancelled() {
        settings.saveTaskQueue(ChapterArtTaskQueueManager.clearCancelled(settings.loadTaskQueue()))
    }

    private fun pendingCount(): Int = settings.loadTaskQueue().tasks.count {
        it.status == ChapterArtTaskStatus.PENDING || it.status == ChapterArtTaskStatus.RUNNING
    }
}
