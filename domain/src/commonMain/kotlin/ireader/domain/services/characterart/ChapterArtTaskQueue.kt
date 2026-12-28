package ireader.domain.services.characterart

import kotlinx.serialization.Serializable

@Serializable
enum class ChapterArtTaskStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

@Serializable
data class ChapterArtTask(
    val id: String,
    val bookId: String,
    val chapterId: String,
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val selection: String,
    val context: String = "",
    val prompt: String = "",
    val negativePrompt: String = "",
    val status: ChapterArtTaskStatus = ChapterArtTaskStatus.PENDING,
    val attempts: Int = 0,
    val maxAttempts: Int = 3,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val error: String = "",
    val resultUri: String = "",
    val characterName: String = "",
    val bookTitle: String = "",
    val style: String = "digital art",
    val modelId: String? = null
) {
    val uniqueKey: String get() = "$bookId:$chapterId:$paragraphIndex"
}

@Serializable
data class ChapterArtTaskQueue(
    val version: Int = 1,
    val tasks: List<ChapterArtTask> = emptyList(),
    val maxConcurrent: Int = 1
)

object ChapterArtTaskQueueManager {
    private const val MAX_TASKS = 2000

    fun enqueue(
        queue: ChapterArtTaskQueue,
        incoming: List<ChapterArtTask>,
        retryFailed: Boolean = false,
        forceRegenerate: Boolean = false
    ): ChapterArtTaskQueue {
        val tasks = queue.tasks.toMutableList()
        incoming.distinctBy { it.uniqueKey }.forEach { task ->
            val index = tasks.indexOfFirst { it.uniqueKey == task.uniqueKey }
            if (index < 0) {
                tasks += task
            } else if (forceRegenerate && tasks[index].status in setOf(
                ChapterArtTaskStatus.SUCCEEDED,
                ChapterArtTaskStatus.CANCELLED
            )) {
                tasks[index] = task.copy(status = ChapterArtTaskStatus.PENDING, attempts = 0, error = "")
            } else if (retryFailed && tasks[index].status == ChapterArtTaskStatus.FAILED) {
                tasks[index] = tasks[index].copy(
                    status = ChapterArtTaskStatus.PENDING,
                    attempts = 0,
                    error = "",
                    updatedAt = task.updatedAt
                )
            }
        }
        // Completed entries are also the reader's illustration index; never evict them
        // merely to enforce the pending-task cap.
        val completed = tasks.filter { it.status == ChapterArtTaskStatus.SUCCEEDED }
        val other = tasks.filterNot { it.status == ChapterArtTaskStatus.SUCCEEDED }
        val retainedOther = other.takeLast((MAX_TASKS - completed.size).coerceAtLeast(0))
        return queue.copy(tasks = (completed + retainedOther).sortedBy { it.createdAt })
    }

    fun claimNext(
        queue: ChapterArtTaskQueue,
        now: Long,
        excludedTaskIds: Set<String> = emptySet()
    ): Pair<ChapterArtTaskQueue, ChapterArtTask?> {
        val runningCount = queue.tasks.count { it.status == ChapterArtTaskStatus.RUNNING }
        if (runningCount >= queue.maxConcurrent.coerceIn(1, 4)) return queue to null
        val nextIndex = queue.tasks.indexOfFirst {
            it.status == ChapterArtTaskStatus.PENDING && it.id !in excludedTaskIds
        }
        if (nextIndex < 0) return queue to null
        val task = queue.tasks[nextIndex].copy(
            status = ChapterArtTaskStatus.RUNNING,
            attempts = queue.tasks[nextIndex].attempts + 1,
            updatedAt = now,
            error = ""
        )
        val updated = queue.tasks.toMutableList().also { it[nextIndex] = task }
        return queue.copy(tasks = updated) to task
    }

    /** Reset tasks left RUNNING by a process that was terminated unexpectedly. */
    fun recoverInterrupted(queue: ChapterArtTaskQueue, now: Long): ChapterArtTaskQueue =
        queue.copy(tasks = queue.tasks.map { task ->
            if (task.status == ChapterArtTaskStatus.RUNNING) {
                task.copy(
                    status = ChapterArtTaskStatus.PENDING,
                    updatedAt = now,
                    error = "上次执行中断，已恢复为等待任务"
                )
            } else task
        })

    fun complete(queue: ChapterArtTaskQueue, taskId: String, now: Long, resultUri: String = ""): ChapterArtTaskQueue =
        update(queue, taskId) {
            it.copy(status = ChapterArtTaskStatus.SUCCEEDED, updatedAt = now, error = "", resultUri = resultUri)
        }

    fun fail(
        queue: ChapterArtTaskQueue,
        taskId: String,
        error: String,
        now: Long
    ): ChapterArtTaskQueue = update(queue, taskId) { task ->
        task.copy(
            status = if (task.attempts < task.maxAttempts) {
                ChapterArtTaskStatus.PENDING
            } else {
                ChapterArtTaskStatus.FAILED
            },
            updatedAt = now,
            error = error.take(1000)
        )
    }

    fun retryFailed(queue: ChapterArtTaskQueue, now: Long): ChapterArtTaskQueue =
        queue.copy(tasks = queue.tasks.map { task ->
            if (task.status == ChapterArtTaskStatus.FAILED) {
                task.copy(
                    status = ChapterArtTaskStatus.PENDING,
                    attempts = 0,
                    updatedAt = now,
                    error = ""
                )
            } else task
        })

    fun cancel(queue: ChapterArtTaskQueue, taskId: String, now: Long): ChapterArtTaskQueue =
        update(queue, taskId) { task ->
            if (task.status == ChapterArtTaskStatus.SUCCEEDED) task
            else task.copy(status = ChapterArtTaskStatus.CANCELLED, updatedAt = now)
        }

    /**
     * Cancelled items can be removed safely. Successful tasks are also the reader's
     * persisted illustration index, so they must remain until a separate image library exists.
     */
    fun clearCancelled(queue: ChapterArtTaskQueue): ChapterArtTaskQueue =
        queue.copy(tasks = queue.tasks.filter {
            it.status != ChapterArtTaskStatus.CANCELLED
        })

    fun progress(queue: ChapterArtTaskQueue): Pair<Int, Int> =
        queue.tasks.count { it.status == ChapterArtTaskStatus.SUCCEEDED } to queue.tasks.size

    /** Successful image paths for one exact book/chapter, keyed by reader content index. */
    fun successfulResults(
        queue: ChapterArtTaskQueue,
        bookId: String,
        chapterId: String
    ): Map<Int, String> = queue.tasks.asSequence()
        .filter {
            it.bookId == bookId &&
                it.chapterId == chapterId &&
                it.status == ChapterArtTaskStatus.SUCCEEDED &&
                it.resultUri.isNotBlank()
        }
        .associate { it.paragraphIndex to it.resultUri }

    private inline fun update(
        queue: ChapterArtTaskQueue,
        taskId: String,
        transform: (ChapterArtTask) -> ChapterArtTask
    ): ChapterArtTaskQueue = queue.copy(
        tasks = queue.tasks.map { if (it.id == taskId) transform(it) else it }
    )
}
