package ireader.presentation.ui.settings.characterart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ireader.domain.preferences.prefs.ReaderPreferences
import ireader.domain.services.characterart.CharacterArtSettingsRepository
import ireader.domain.services.characterart.CharacterArtImageGenerator
import ireader.domain.services.characterart.ImageModel
import ireader.domain.services.characterart.ImageProvider
import ireader.domain.services.characterart.PromptPresetLibrary
import ireader.domain.services.characterart.SceneScoringProfile
import ireader.domain.services.characterart.VisualSceneLexicon
import ireader.presentation.ui.component.IScaffold
import ireader.presentation.ui.component.components.TitleToolbar
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Both the reader and this screen use CharacterArtSettingsRepository, so edits
 * are immediately visible to the next prompt-generation request.
 */
@Composable
fun CharacterArtSettingsScreen(onBack: () -> Unit) {
    val preferences: ReaderPreferences = koinInject()
    val imageGenerator: CharacterArtImageGenerator = koinInject()
    val scope = rememberCoroutineScope()
    val repository = remember(preferences) { CharacterArtSettingsRepository(preferences) }
    val initialProviderName = preferences.characterArtImageProvider().get()
    val legacyModel = preferences.characterArtImageModel().get()
    var providerName by remember { mutableStateOf(initialProviderName) }
    val provider = ImageProvider.entries.firstOrNull { it.name == providerName } ?: ImageProvider.QWEN_FAST
    var providerMenu by remember { mutableStateOf(false) }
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
    var models by remember(provider) { mutableStateOf(emptyList<ImageModel>()) }
    var selectedModel by remember(provider) {
        mutableStateOf(
            preferences.characterArtImageModel(provider.name).get().ifBlank {
                if (provider.name == initialProviderName) legacyModel else ""
            }
        )
    }
    var modelMenu by remember { mutableStateOf(false) }
    var loadingModels by remember { mutableStateOf(false) }
    var modelMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(provider) {
        if (
            provider.name == initialProviderName &&
            preferences.characterArtImageModel(provider.name).get().isBlank() &&
            legacyModel.isNotBlank()
        ) {
            preferences.characterArtImageModel(provider.name).set(legacyModel)
        }
    }
    var autoAnalysisEnabled by remember { mutableStateOf(preferences.characterArtAutoAnalysisEnabled().get()) }
    var autoEnqueueEnabled by remember { mutableStateOf(preferences.characterArtAutoGenerationEnabled().get()) }
    var pageIntervalEnabled by remember { mutableStateOf(preferences.characterArtPageIntervalEnabled().get()) }
    var pageInterval by remember { mutableStateOf(preferences.characterArtPageInterval().get().coerceIn(3, 30)) }
    var maxAutoTasksPerChapter by remember {
        mutableStateOf(preferences.characterArtAutoGenerationCount().get().coerceIn(1, 10))
    }
    var lexicon by remember { mutableStateOf(repository.loadVisualSceneLexicon()) }
    var library by remember { mutableStateOf(repository.loadPromptPresetLibrary()) }

    fun saveLexicon(updated: VisualSceneLexicon) {
        lexicon = updated
        repository.saveVisualSceneLexicon(updated)
    }
    fun saveLibrary(updated: PromptPresetLibrary) {
        library = updated
        repository.savePromptPresetLibrary(updated)
    }

    IScaffold(
        topBar = { scrollBehavior ->
            TitleToolbar(
                title = "AI 配图设置",
                popBackStack = onBack,
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("图片生成服务", style = MaterialTheme.typography.titleLarge)
            Text("在这里统一配置服务商、API Key 和图片模型；任务队列会使用同一份配置。", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { providerMenu = true }) {
                Text("${provider.displayName} ▾")
            }
            DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                ImageProvider.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.displayName) },
                        onClick = {
                            providerName = option.name
                            preferences.characterArtImageProvider().set(option.name)
                            providerMenu = false
                        }
                    )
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
            } else {
                Text(provider.description, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !loadingModels && (!provider.requiresApiKey || apiKey.isNotBlank()),
                    onClick = {
                        scope.launch {
                            loadingModels = true
                            modelMessage = null
                            imageGenerator.getModelsForProvider(provider, apiKey).fold(
                                onSuccess = { available ->
                                    models = available
                                    if (selectedModel.isBlank() && available.isNotEmpty()) {
                                        selectedModel = available.first().id
                                        preferences.characterArtImageModel(provider.name).set(selectedModel)
                                        preferences.characterArtImageModel().set(selectedModel)
                                    }
                                    modelMessage = if (available.isEmpty()) "服务商没有返回可用模型" else "已获取 ${available.size} 个模型"
                                },
                                onFailure = { error ->
                                    modelMessage = error.message ?: "获取模型失败"
                                }
                            )
                            loadingModels = false
                        }
                    }
                ) { Text(if (loadingModels) "正在获取…" else "获取可用模型") }
                if (models.isNotEmpty()) {
                    OutlinedButton(onClick = { modelMenu = true }) {
                        Text(if (selectedModel.isBlank()) "选择模型" else selectedModel)
                    }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                        models.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model.displayName) },
                                onClick = {
                                    selectedModel = model.id
                                    preferences.characterArtImageModel(provider.name).set(model.id)
                                    preferences.characterArtImageModel().set(model.id)
                                    modelMenu = false
                                }
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = selectedModel,
                onValueChange = {
                    selectedModel = it
                    preferences.characterArtImageModel(provider.name).set(it)
                    preferences.characterArtImageModel().set(it)
                },
                label = { Text("模型 ID（可手动填写）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            modelMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            Spacer(Modifier.height(8.dp))
            Text("触发方式", style = MaterialTheme.typography.titleLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("进入新章节时自动分析")
                    Text("自动分析场景并生成提示词，默认由你确认是否生图。", style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = autoAnalysisEnabled,
                    onCheckedChange = {
                        autoAnalysisEnabled = it
                        preferences.characterArtAutoAnalysisEnabled().set(it)
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("自动触发后直接加入队列")
                    Text("关闭时会先展示提示词，等待你确认。", style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = autoEnqueueEnabled,
                    onCheckedChange = {
                        autoEnqueueEnabled = it
                        preferences.characterArtAutoGenerationEnabled().set(it)
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("翻页间隔触发")
                    Text("阅读过程中按正文段落间隔寻找下一个配图场景。", style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = pageIntervalEnabled,
                    onCheckedChange = {
                        pageIntervalEnabled = it
                        preferences.characterArtPageIntervalEnabled().set(it)
                    }
                )
            }
            if (pageIntervalEnabled) {
                Text("触发间隔：$pageInterval 个正文段落")
                Slider(
                    value = pageInterval.toFloat(),
                    onValueChange = {
                        pageInterval = it.toInt().coerceIn(3, 30)
                        preferences.characterArtPageInterval().set(pageInterval)
                    },
                    valueRange = 3f..30f,
                    steps = 26
                )
                Text("每章自动配图上限：$maxAutoTasksPerChapter 项")
                Slider(
                    value = maxAutoTasksPerChapter.toFloat(),
                    onValueChange = {
                        maxAutoTasksPerChapter = it.toInt().coerceIn(1, 10)
                        preferences.characterArtAutoGenerationCount().set(maxAutoTasksPerChapter)
                    },
                    valueRange = 1f..10f,
                    steps = 8
                )
            }

            Text("场景筛选词库", style = MaterialTheme.typography.titleLarge)
            Text("调整场景评分规则。修改会立即保存，并用于后续章节场景提取。", style = MaterialTheme.typography.bodySmall)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { saveLexicon(lexicon.copy(profile = SceneScoringProfile.SFW)) }) {
                    Text(if (lexicon.profile == SceneScoringProfile.SFW) "✓ SFW" else "SFW")
                }
                Button(onClick = { saveLexicon(lexicon.copy(profile = SceneScoringProfile.NSFW)) }) {
                    Text(if (lexicon.profile == SceneScoringProfile.NSFW) "✓ NSFW" else "NSFW")
                }
            }
            Text("最低评分：${lexicon.minimumScore}")
            Slider(
                value = lexicon.minimumScore.toFloat(),
                onValueChange = { saveLexicon(lexicon.copy(minimumScore = it.toInt())) },
                valueRange = 20f..300f
            )
            SettingSwitch(
                title = "在提示词中清理对白",
                checked = lexicon.stripDialogueInPrompt,
                onChange = { saveLexicon(lexicon.copy(stripDialogueInPrompt = it)) }
            )
            SettingSwitch(
                title = "启用英文视觉标签提示",
                checked = lexicon.enableTagHints,
                onChange = { saveLexicon(lexicon.copy(enableTagHints = it)) }
            )

            lexicon.groups.forEachIndexed { index, group ->
                val rule = group.rule(lexicon.profile)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingSwitch(
                            title = group.label,
                            checked = rule.enabled,
                            onChange = { enabled ->
                                val updatedRule = rule.copy(enabled = enabled)
                                val updatedGroup = if (lexicon.profile == SceneScoringProfile.SFW) {
                                    group.copy(sfw = updatedRule)
                                } else group.copy(nsfw = updatedRule)
                                saveLexicon(lexicon.copy(groups = lexicon.groups.toMutableList().also { it[index] = updatedGroup }))
                            }
                        )
                        Text("权重：${rule.weight}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = rule.weight.toFloat(),
                            onValueChange = { value ->
                                val updatedRule = rule.copy(weight = value.toInt())
                                val updatedGroup = if (lexicon.profile == SceneScoringProfile.SFW) {
                                    group.copy(sfw = updatedRule)
                                } else group.copy(nsfw = updatedRule)
                                saveLexicon(lexicon.copy(groups = lexicon.groups.toMutableList().also { it[index] = updatedGroup }))
                            },
                            valueRange = -500f..200f
                        )
                        Text("命中上限：${rule.cap}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = rule.cap.toFloat(),
                            onValueChange = { value ->
                                val updatedRule = rule.copy(cap = value.toInt().coerceAtLeast(1))
                                val updatedGroup = if (lexicon.profile == SceneScoringProfile.SFW) {
                                    group.copy(sfw = updatedRule)
                                } else group.copy(nsfw = updatedRule)
                                saveLexicon(lexicon.copy(groups = lexicon.groups.toMutableList().also { it[index] = updatedGroup }))
                            },
                            valueRange = 1f..10f,
                            steps = 8
                        )
                        OutlinedTextField(
                            value = group.terms.joinToString("，"),
                            onValueChange = { raw ->
                                val terms = raw.split(',', '，', '\n').map { it.trim() }.filter { it.isNotBlank() }.distinct()
                                val updatedGroup = group.copy(terms = terms)
                                saveLexicon(lexicon.copy(groups = lexicon.groups.toMutableList().also { it[index] = updatedGroup }))
                            },
                            label = { Text("词条（逗号分隔）") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("提示词预设", style = MaterialTheme.typography.titleLarge)
            Text("预设与阅读器共用同一份数据。可切换、编辑内容，也可复制创建新预设。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                library.presets.forEach { preset ->
                    TextButton(onClick = { saveLibrary(library.copy(activePresetId = preset.name)) }) {
                        Text(if (library.activePresetId == preset.name) "● ${preset.name}" else preset.name)
                    }
                }
            }
            val active = library.activePreset()
            if (active != null) {
                OutlinedTextField(
                    value = active.name,
                    onValueChange = { newName ->
                        if (newName.isNotBlank() && library.presets.none { it.name == newName && it.name != active.name }) {
                            val renamed = active.copy(name = newName)
                            val updated = library.copy(
                                activePresetId = if (library.activePresetId == active.name) newName else library.activePresetId,
                                presets = library.presets.map { if (it.name == active.name) renamed else it }
                            )
                            saveLibrary(updated)
                        }
                    },
                    label = { Text("预设名称") },
                    modifier = Modifier.fillMaxWidth()
                )
                active.blocks.forEachIndexed { index, block ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingSwitch(
                                title = "${block.role} 提示词块",
                                checked = block.enabled,
                                onChange = { enabled ->
                                    val updatedBlocks = active.blocks.toMutableList().also { it[index] = block.copy(enabled = enabled) }
                                    saveLibrary(library.copy(presets = library.presets.map { if (it.name == active.name) active.copy(blocks = updatedBlocks) else it }))
                                }
                            )
                            OutlinedTextField(
                                value = block.content,
                                onValueChange = { value ->
                                    val updatedBlocks = active.blocks.toMutableList().also { it[index] = block.copy(content = value) }
                                    saveLibrary(library.copy(presets = library.presets.map { if (it.name == active.name) active.copy(blocks = updatedBlocks) else it }))
                                },
                                label = { Text("模板正文（支持 {{selection}}、{{context}}、{{characters}}、{{style}}、{{focus}}、{{memory}}、{{visualHints}}）") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 5
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val name = "custom-${library.presets.size + 1}"
                        saveLibrary(library.copy(activePresetId = name, presets = library.presets + active.copy(name = name)))
                    }) { Text("复制为新预设") }
                    TextButton(
                        enabled = library.presets.size > 1,
                        onClick = {
                            val remaining = library.presets.filterNot { it.name == active.name }
                            saveLibrary(library.copy(activePresetId = remaining.first().name, presets = remaining))
                        }
                    ) { Text("删除当前预设") }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
