package ireader.presentation.ui.settings.characterart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ireader.domain.preferences.prefs.ReaderPreferences
import ireader.domain.services.characterart.ChapterArtQueueWorker
import ireader.domain.services.characterart.ChapterArtTaskStatus
import ireader.domain.services.characterart.ImageProvider
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterArtQueueScreen(onBack: () -> Unit) {
    val worker: ChapterArtQueueWorker = koinInject()
    val scheduler: ireader.domain.services.characterart.ChapterArtQueueScheduler = koinInject()
    val preferences: ReaderPreferences = koinInject()
    val scope = rememberCoroutineScope()
    var queue by remember { mutableStateOf(worker.currentQueue()) }
    var provider by remember {
        mutableStateOf(ImageProvider.entries.firstOrNull { it.name == preferences.characterArtImageProvider().get() } ?: ImageProvider.QWEN_FAST)
    }
    var providerMenu by remember { mutableStateOf(false) }
    var selectedModel by remember(provider) {
        mutableStateOf(preferences.characterArtImageModel(provider.name).get().ifBlank { preferences.characterArtImageModel().get() })
    }
    var apiKey by remember(provider) {
        mutableStateOf(
            when (provider) {
                ImageProvider.GEMINI -> preferences.geminiApiKey().get()
                ImageProvider.POLLINATIONS -> preferences.pollinationsApiKey().get()
                ImageProvider.HUGGING_FACE -> preferences.huggingFaceApiKey().get()
                ImageProvider.STABILITY_AI -> preferences.stabilityAiApiKey().get()
                ImageProvider.QWEN_FAST -> ""
            }
        )
    }
    var isRunning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showMissingKey by remember { mutableStateOf(false) }

    fun refreshQueue() {
        queue = worker.currentQueue()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI 配图任务队列") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val completed = queue.tasks.count { it.status == ChapterArtTaskStatus.SUCCEEDED }
            val pending = queue.tasks.count { it.status == ChapterArtTaskStatus.PENDING }
            val failed = queue.tasks.count { it.status == ChapterArtTaskStatus.FAILED }
            Text("已完成 $completed · 等待 $pending · 失败 $failed")
            Text("生成结果保存在应用私有目录，任务记录会保留结果路径。", style = MaterialTheme.typography.bodySmall)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { providerMenu = true }) {
                    Text("${provider.displayName} ▾")
                }
                DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                    ImageProvider.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.displayName) },
                            onClick = {
                                provider = option
                                preferences.characterArtImageProvider().set(option.name)
                                selectedModel = preferences.characterArtImageModel(option.name).get().ifBlank { preferences.characterArtImageModel().get() }
                                providerMenu = false
                            }
                        )
                    }
                }
            }

            if (provider.requiresApiKey) {
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        when (provider) {
                            ImageProvider.GEMINI -> preferences.geminiApiKey().set(it)
                            ImageProvider.POLLINATIONS -> preferences.pollinationsApiKey().set(it)
                            ImageProvider.HUGGING_FACE -> preferences.huggingFaceApiKey().set(it)
                            ImageProvider.STABILITY_AI -> preferences.stabilityAiApiKey().set(it)
                            ImageProvider.QWEN_FAST -> Unit
                        }
                    },
                    label = { Text("API Key") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            OutlinedTextField(
                value = selectedModel,
                onValueChange = {
                    selectedModel = it
                    preferences.characterArtImageModel(provider.name).set(it)
                    preferences.characterArtImageModel().set(it)
                },
                label = { Text("图片模型 ID") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Button(
                onClick = {
                    if (provider.requiresApiKey && apiKey.isBlank()) {
                        showMissingKey = true
                    } else {
                        scope.launch {
                            isRunning = true
                            message = null
                            try {
                                if (scheduler.schedule(provider.name)) {
                                    message = "已提交给 Android 后台任务。离开页面或应用后，系统仍可继续执行。"
                                } else {
                                    // Desktop/iOS keep the existing in-process execution path.
                                    val result = worker.runPending(
                                        provider = provider,
                                        apiKey = apiKey,
                                        defaultModelId = selectedModel.ifBlank { null }
                                    )
                                    message = "本次完成 ${result.succeeded} 项，失败 ${result.failed} 项，剩余 ${result.remaining} 项。"
                                }
                            } finally {
                                refreshQueue()
                                isRunning = false
                            }
                        }
                    }
                },
                enabled = !isRunning && pending > 0,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (isRunning) "正在处理…" else "开始处理待生成任务") }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        worker.retryFailed()
                        refreshQueue()
                    },
                    enabled = !isRunning && failed > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("重试失败任务") }
                OutlinedButton(
                    onClick = {
                        worker.clearCancelled()
                        refreshQueue()
                    },
                    enabled = !isRunning && queue.tasks.any { it.status == ChapterArtTaskStatus.CANCELLED },
                    modifier = Modifier.weight(1f)
                ) { Text("清理已取消") }
            }

            OutlinedButton(
                onClick = { refreshQueue() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("刷新队列状态") }

            message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
            if (queue.tasks.isEmpty()) {
                Text("队列目前为空。阅读器中生成场景提示词后，可以将结果加入这里。")
            } else {
                queue.tasks.sortedByDescending { it.createdAt }.forEach { task ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("第 ${task.chapterIndex} 章 · 段落 ${task.paragraphIndex}", style = MaterialTheme.typography.titleSmall)
                            Text(task.bookTitle.ifBlank { task.bookId }, style = MaterialTheme.typography.bodySmall)
                            Text(task.prompt.ifBlank { task.selection }.take(180), style = MaterialTheme.typography.bodySmall)
                            Text(
                                when (task.status) {
                                    ChapterArtTaskStatus.PENDING -> "等待生成"
                                    ChapterArtTaskStatus.RUNNING -> "正在生成"
                                    ChapterArtTaskStatus.SUCCEEDED -> "已完成"
                                    ChapterArtTaskStatus.FAILED -> "失败：${task.error}"
                                    ChapterArtTaskStatus.CANCELLED -> "已取消"
                                },
                                color = if (task.status == ChapterArtTaskStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                            )
                            if (task.resultUri.isNotBlank()) {
                                Text("保存位置：${task.resultUri}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (task.status == ChapterArtTaskStatus.PENDING || task.status == ChapterArtTaskStatus.RUNNING) {
                                TextButton(onClick = {
                                    worker.cancel(task.id)
                                    refreshQueue()
                                }) { Text("取消任务") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMissingKey) {
        AlertDialog(
            onDismissRequest = { showMissingKey = false },
            title = { Text("缺少 API Key") },
            text = { Text("当前图像服务需要 API Key。") },
            confirmButton = { TextButton(onClick = { showMissingKey = false }) { Text("知道了") } }
        )
    }
}
