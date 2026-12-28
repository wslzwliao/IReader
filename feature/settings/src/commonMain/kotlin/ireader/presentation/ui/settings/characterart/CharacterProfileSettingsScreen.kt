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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ireader.domain.preferences.prefs.ReaderPreferences
import ireader.domain.services.characterart.CharacterArtSettingsRepository
import ireader.domain.services.characterart.CharacterMemoryManager
import ireader.domain.services.characterart.CharacterMemoryRecord
import ireader.domain.services.characterart.CharacterMemoryRevision
import ireader.domain.utils.extensions.currentTimeToLong
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterProfileSettingsScreen(onBack: () -> Unit) {
    val preferences: ReaderPreferences = koinInject()
    val repository = remember { CharacterArtSettingsRepository(preferences) }
    var store by remember { mutableStateOf(repository.loadCharacterMemory()) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }

    val selected = store.records.firstOrNull { it.characterId == selectedId }
    val nameState = remember(selected?.characterId) { mutableStateOf(selected?.name.orEmpty()) }
    val aliasesState = remember(selected?.characterId) { mutableStateOf(selected?.aliases.orEmpty().joinToString("，")) }
    val genderState = remember(selected?.characterId) { mutableStateOf(selected?.gender.orEmpty()) }
    val appearanceState = remember(selected?.characterId) { mutableStateOf(selected?.appearance.orEmpty()) }
    val personalityState = remember(selected?.characterId) { mutableStateOf(selected?.personality.orEmpty()) }
    val historyState = remember(selected?.characterId) { mutableStateOf(selected?.history.orEmpty()) }
    val statusState = remember(selected?.characterId) { mutableStateOf(selected?.status.orEmpty()) }

    fun persist(next: ireader.domain.services.characterart.CharacterMemoryStore) {
        store = next
        repository.saveCharacterMemory(next)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("角色档案") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("角色档案按书籍 ID 分组，数据与阅读器角色记忆共用。", style = MaterialTheme.typography.bodySmall)

            if (store.records.isEmpty()) {
                Text("暂无角色档案。阅读章节并执行角色提取后，档案会出现在这里。")
            } else {
                store.records.groupBy { it.bookId }.toSortedMap().forEach { (bookId, records) ->
                    Text("书籍：$bookId", style = MaterialTheme.typography.titleMedium)
                    records.sortedBy { it.name }.forEach { record ->
                        Card(
                            onClick = { selectedId = record.characterId },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(record.name, style = MaterialTheme.typography.titleSmall)
                                    Text(if (record.locked) "外貌已锁定" else "外貌未锁定", style = MaterialTheme.typography.labelSmall)
                                }
                                Text(listOf(record.gender, record.appearance).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                if (record.aliases.isNotEmpty()) Text("别名：${record.aliases.joinToString("、")}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            if (selected != null) {
                Spacer(Modifier.height(8.dp))
                Text("编辑档案：${selected.name}", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = nameState.value, onValueChange = { nameState.value = it }, label = { Text("姓名") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = aliasesState.value, onValueChange = { aliasesState.value = it }, label = { Text("别名（逗号分隔）") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = genderState.value, onValueChange = { genderState.value = it }, label = { Text("性别") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = appearanceState.value, onValueChange = { appearanceState.value = it }, label = { Text("外貌描述") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                if (selected.locked) Text("外貌已锁定，保存时不会覆盖外貌字段。", color = MaterialTheme.colorScheme.secondary)
                OutlinedTextField(value = personalityState.value, onValueChange = { personalityState.value = it }, label = { Text("性格") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                OutlinedTextField(value = historyState.value, onValueChange = { historyState.value = it }, label = { Text("背景 / 经历") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                OutlinedTextField(value = statusState.value, onValueChange = { statusState.value = it }, label = { Text("当前状态") }, modifier = Modifier.fillMaxWidth(), minLines = 2)

                Button(
                    onClick = {
                        val updated = selected.copy(
                            name = nameState.value.trim().ifBlank { selected.name },
                            aliases = aliasesState.value.split(',', '，', '、').map(String::trim).filter(String::isNotBlank).distinct(),
                            gender = genderState.value.trim(),
                            appearance = appearanceState.value.trim(),
                            personality = personalityState.value.trim(),
                            history = historyState.value.trim(),
                            status = statusState.value.trim()
                        )
                        persist(CharacterMemoryManager.saveProfile(store, updated, currentTimeToLong()))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("保存档案") }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            persist(CharacterMemoryManager.setLocked(store, selected.bookId, selected.characterId, !selected.locked))
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (selected.locked) "解锁外貌" else "锁定外貌") }
                    OutlinedButton(onClick = { showHistory = true }, modifier = Modifier.weight(1f)) {
                        Text("历史版本（${selected.revisions.size}）")
                    }
                }
                OutlinedButton(onClick = { showMerge = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("合并重复角色")
                }
            }
        }
    }

    if (showHistory && selected != null) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("${selected.name} · 历史版本") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selected.revisions.isEmpty()) Text("暂无历史版本。")
                    selected.revisions.sortedByDescending { it.timestamp }.forEach { revision ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(revision.summary.ifBlank { revision.source }, style = MaterialTheme.typography.titleSmall)
                                Text("时间戳：${revision.timestamp}", style = MaterialTheme.typography.bodySmall)
                                TextButton(
                                    enabled = revision.previousAppearance != null || revision.previousPersonality != null ||
                                        revision.previousHistory != null || revision.previousStatus != null || revision.previousGender != null,
                                    onClick = {
                                        persist(CharacterMemoryManager.restoreRevision(store, selected.bookId, selected.characterId, revision.id, currentTimeToLong()))
                                        showHistory = false
                                    }
                                ) { Text("恢复到此版本之前") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("关闭") } }
        )
    }

    if (showMerge && selected != null) {
        val duplicates = store.records.filter { it.bookId == selected.bookId && it.characterId != selected.characterId }
        AlertDialog(
            onDismissRequest = { showMerge = false },
            title = { Text("合并到「${selected.name}」") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (duplicates.isEmpty()) Text("这本书没有其他可合并的角色。")
                    duplicates.forEach { duplicate ->
                        TextButton(
                            onClick = {
                                persist(CharacterMemoryManager.mergeProfiles(store, selected.bookId, selected.characterId, duplicate.characterId))
                                showMerge = false
                            }
                        ) { Text("合并「${duplicate.name}」") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMerge = false }) { Text("取消") } }
        )
    }
}
