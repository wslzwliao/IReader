package ireader.domain.services.characterart

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChapterArtTaskQueueTest {
    @Test
    fun deduplicatesTasksAndRetriesFailuresUpToLimit() {
        val task = ChapterArtTask(
            id = "b1:c1:2",
            bookId = "b1",
            chapterId = "c1",
            chapterIndex = 1,
            paragraphIndex = 2,
            selection = "少女站在月光下。",
            createdAt = 100L,
            maxAttempts = 2
        )
        var queue = ChapterArtTaskQueueManager.enqueue(
            ChapterArtTaskQueue(),
            listOf(task, task.copy(id = "duplicate-id"))
        )
        assertEquals(1, queue.tasks.size)

        val first = ChapterArtTaskQueueManager.claimNext(queue, 110L)
        queue = first.first
        queue = ChapterArtTaskQueueManager.fail(queue, task.id, "temporary", 120L)
        assertEquals(ChapterArtTaskStatus.PENDING, queue.tasks.single().status)

        val second = ChapterArtTaskQueueManager.claimNext(queue, 130L)
        queue = second.first
        queue = ChapterArtTaskQueueManager.fail(queue, task.id, "final", 140L)
        assertEquals(ChapterArtTaskStatus.FAILED, queue.tasks.single().status)
    }

    @Test
    fun canRegenerateCancelledOrCompletedTaskWhenExplicitlyRequested() {
        val task = ChapterArtTask(
            id = "b1:c1:2",
            bookId = "b1",
            chapterId = "c1",
            chapterIndex = 1,
            paragraphIndex = 2,
            selection = "new scene",
            createdAt = 200L
        )
        val completed = ChapterArtTaskQueue(
            tasks = listOf(task.copy(status = ChapterArtTaskStatus.SUCCEEDED))
        )
        val unchanged = ChapterArtTaskQueueManager.enqueue(completed, listOf(task))
        assertEquals(ChapterArtTaskStatus.SUCCEEDED, unchanged.tasks.single().status)

        val regenerated = ChapterArtTaskQueueManager.enqueue(
            completed,
            listOf(task),
            forceRegenerate = true
        )
        assertEquals(ChapterArtTaskStatus.PENDING, regenerated.tasks.single().status)
        assertEquals("new scene", regenerated.tasks.single().selection)
        assertEquals(0, regenerated.tasks.single().attempts)
    }


    @Test
    fun successfulResultsOnlyIncludesCurrentChapterCompletedImages() {
        fun task(
            id: String,
            bookId: String,
            chapterId: String,
            paragraph: Int,
            status: ChapterArtTaskStatus,
            uri: String
        ) = ChapterArtTask(
            id = id,
            bookId = bookId,
            chapterId = chapterId,
            chapterIndex = 1,
            paragraphIndex = paragraph,
            selection = "scene",
            status = status,
            createdAt = 1L,
            resultUri = uri
        )

        val queue = ChapterArtTaskQueue(tasks = listOf(
            task("a", "book", "chapter", 4, ChapterArtTaskStatus.SUCCEEDED, "/private/a.png"),
            task("b", "book", "chapter", 7, ChapterArtTaskStatus.PENDING, ""),
            task("c", "book", "other", 9, ChapterArtTaskStatus.SUCCEEDED, "/private/c.png"),
            task("d", "other", "chapter", 10, ChapterArtTaskStatus.SUCCEEDED, "/private/d.png")
        ))

        assertEquals(
            mapOf(4 to "/private/a.png"),
            ChapterArtTaskQueueManager.successfulResults(queue, "book", "chapter")
        )
    }

    @Test
    fun clearingCancelledTasksKeepsSuccessfulIllustrationReferences() {
        val completed = ChapterArtTask(
            id = "done", bookId = "book", chapterId = "chapter",
            chapterIndex = 1, paragraphIndex = 1, selection = "scene",
            status = ChapterArtTaskStatus.SUCCEEDED, createdAt = 1L,
            resultUri = "/private/chapter-art/done.png"
        )
        val cancelled = completed.copy(
            id = "cancelled",
            paragraphIndex = 2,
            status = ChapterArtTaskStatus.CANCELLED,
            resultUri = ""
        )

        val cleaned = ChapterArtTaskQueueManager.clearCancelled(
            ChapterArtTaskQueue(tasks = listOf(completed, cancelled))
        )

        assertEquals(listOf(completed), cleaned.tasks)
        assertEquals("/private/chapter-art/done.png", cleaned.tasks.single().resultUri)
    }

    @Test
    fun respectsConcurrencyAndPersistsQueue() {
        val tasks = (1..2).map { index ->
            ChapterArtTask(
                id = "b1:c1:$index",
                bookId = "b1",
                chapterId = "c1",
                chapterIndex = 1,
                paragraphIndex = index,
                selection = "scene $index",
                createdAt = index.toLong()
            )
        }
        var queue = ChapterArtTaskQueueManager.enqueue(
            ChapterArtTaskQueue(maxConcurrent = 1),
            tasks
        )
        val first = ChapterArtTaskQueueManager.claimNext(queue, 10L)
        queue = first.first
        val blocked = ChapterArtTaskQueueManager.claimNext(queue, 11L)
        assertNull(blocked.second)

        val json = Json.encodeToString(queue)
        val restored = Json.decodeFromString<ChapterArtTaskQueue>(json)
        assertEquals(queue, restored)
    }
}
