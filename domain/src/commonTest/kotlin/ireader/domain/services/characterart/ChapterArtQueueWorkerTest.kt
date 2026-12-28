package ireader.domain.services.characterart

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChapterArtQueueWorkerTest {
    private class MemoryQueueStore(initial: ChapterArtTaskQueue) : ChapterArtTaskQueueStore {
        var value = initial
        override fun loadTaskQueue(): ChapterArtTaskQueue = value
        override fun saveTaskQueue(value: ChapterArtTaskQueue) {
            this.value = value
        }
    }

    private class FakeImageStore : ChapterArtImageStore {
        override suspend fun save(task: ChapterArtTask, image: GeneratedImage): String =
            "local://chapter-art/${task.id}.png"
    }

    private class FakeImageGenerator : CharacterArtImageGenerator {
        var calls = 0
        var failureMessage: String? = null
        override fun getProviders(): List<ImageProvider> = ImageProvider.entries
        override suspend fun getModelsForProvider(provider: ImageProvider, apiKey: String): Result<List<ImageModel>> =
            Result.success(emptyList())

        override suspend fun generateImage(
            provider: ImageProvider,
            apiKey: String,
            prompt: String,
            characterName: String,
            bookTitle: String,
            style: String,
            modelId: String?
        ): Result<GeneratedImage> {
            calls++
            failureMessage?.let { return Result.failure(IllegalStateException(it)) }
            return Result.success(GeneratedImage(byteArrayOf(1, 2, 3), "image/png", prompt))
        }

        override suspend fun generateWithFallback(
            primaryProvider: ImageProvider,
            apiKey: String,
            prompt: String,
            characterName: String,
            bookTitle: String,
            style: String,
            modelId: String?
        ): Result<GeneratedImage> = generateImage(
            primaryProvider, apiKey, prompt, characterName, bookTitle, style, modelId
        )
    }

    @Test
    fun workerGeneratesAndPersistsImageReference() = runTest {
        val task = ChapterArtTask(
            id = "task-1",
            bookId = "book-1",
            chapterId = "chapter-1",
            chapterIndex = 1,
            paragraphIndex = 2,
            selection = "正文片段",
            prompt = "a quiet street in rain",
            createdAt = 1L
        )
        val store = MemoryQueueStore(ChapterArtTaskQueue(tasks = listOf(task)))
        val generator = FakeImageGenerator()
        var time = 10L
        val worker = ChapterArtQueueWorker(store, generator, FakeImageStore()) { time++ }

        val result = worker.runPending(
            provider = ImageProvider.QWEN_FAST,
            apiKey = ""
        )

        assertEquals(1, result.succeeded)
        assertEquals(0, result.remaining)
        assertEquals(1, generator.calls)
        assertEquals(ChapterArtTaskStatus.SUCCEEDED, store.value.tasks.single().status)
        assertEquals("local://chapter-art/task-1.png", store.value.tasks.single().resultUri)
    }

    @Test
    fun workerCanProcessBoundedBatchesAndLeaveRemainingTasksForNextRun() = runTest {
        val tasks = (1..3).map { index ->
            ChapterArtTask(
                id = "task-$index",
                bookId = "book-1",
                chapterId = "chapter-1",
                chapterIndex = 1,
                paragraphIndex = index,
                selection = "text $index",
                prompt = "prompt $index",
                createdAt = index.toLong()
            )
        }
        val store = MemoryQueueStore(ChapterArtTaskQueue(tasks = tasks))
        val generator = FakeImageGenerator()
        val worker = ChapterArtQueueWorker(store, generator, FakeImageStore()) { 10L }

        val firstBatch = worker.runPending(ImageProvider.QWEN_FAST, "", maxTasks = 2)
        assertEquals(2, firstBatch.succeeded)
        assertEquals(1, firstBatch.remaining)
        assertEquals(2, generator.calls)

        val secondBatch = worker.runPending(ImageProvider.QWEN_FAST, "", maxTasks = 2)
        assertEquals(1, secondBatch.succeeded)
        assertEquals(0, secondBatch.remaining)
        assertEquals(3, generator.calls)
    }

    @Test
    fun workerDoesNotStartKeyedProviderWithoutApiKey() = runTest {
        val task = ChapterArtTask(
            id = "task-1", bookId = "book-1", chapterId = "chapter-1",
            chapterIndex = 1, paragraphIndex = 1, selection = "text", prompt = "prompt", createdAt = 1L
        )
        val store = MemoryQueueStore(ChapterArtTaskQueue(tasks = listOf(task)))
        val generator = FakeImageGenerator()
        val worker = ChapterArtQueueWorker(store, generator, FakeImageStore()) { 10L }

        val result = worker.runPending(ImageProvider.GEMINI, "")

        assertEquals(0, generator.calls)
        assertEquals(1, result.remaining)
        assertTrue(store.value.tasks.single().status == ChapterArtTaskStatus.PENDING)
    }
    @Test
    fun failedTaskIsNotRetriedRepeatedlyInOneRun() = runTest {
        val task = ChapterArtTask(
            id = "task-fail", bookId = "book-1", chapterId = "chapter-1",
            chapterIndex = 1, paragraphIndex = 1, selection = "text", prompt = "prompt", createdAt = 1L
        )
        val store = MemoryQueueStore(ChapterArtTaskQueue(tasks = listOf(task)))
        val generator = FakeImageGenerator().apply { failureMessage = "temporary provider error" }
        val worker = ChapterArtQueueWorker(store, generator, FakeImageStore()) { 10L }

        val result = worker.runPending(ImageProvider.QWEN_FAST, "")

        assertEquals(1, generator.calls)
        assertEquals(1, result.failed)
        assertEquals(1, result.remaining)
        assertEquals(ChapterArtTaskStatus.PENDING, store.value.tasks.single().status)
        assertEquals(1, store.value.tasks.single().attempts)
    }

    @Test
    fun workerRecoversTasksLeftRunningByPreviousProcess() = runTest {
        val task = ChapterArtTask(
            id = "task-stale", bookId = "book-1", chapterId = "chapter-1",
            chapterIndex = 1, paragraphIndex = 1, selection = "text", prompt = "prompt",
            status = ChapterArtTaskStatus.RUNNING, attempts = 1, createdAt = 1L
        )
        val store = MemoryQueueStore(ChapterArtTaskQueue(tasks = listOf(task)))
        val generator = FakeImageGenerator()
        val worker = ChapterArtQueueWorker(store, generator, FakeImageStore()) { 20L }

        val result = worker.runPending(ImageProvider.QWEN_FAST, "")

        assertEquals(1, result.succeeded)
        assertEquals(1, generator.calls)
    }

}
