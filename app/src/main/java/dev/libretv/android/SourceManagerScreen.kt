package dev.libretv.android

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceManagerScreen(state: CatalogState, onBack: () -> Unit) {
    val landscape = isLandscapeLayout()
    val preview = state.preview
    val pageTitle = if (preview == null) "点播源管理" else "导入预览"
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) state.exportDocument(it)
    }
    if (confirm.isNotBlank()) AlertDialog(onDismissRequest = { confirm = "" },
        title = { Text(if (confirm == "export") "导出全部片源？" else "停用检测失败的片源？") },
        text = { Text(if (confirm == "export") "文件包含完整地址和可能的访问参数，请私下保存。不含历史。成人源重新导入时默认停用。"
            else "共 ${state.failed.size} 个。临时断网也可能导致失败，之后可手动重新启用。") },
        confirmButton = { TextButton({
            if (confirm == "export") export.launch("LibreTV-sources.json") else state.disableFailed()
            confirm = ""
        }) { Text("确认") } }, dismissButton = { TextButton({ confirm = "" }) { Text("取消") } })
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.importDocument(uri)
    }
    val back: () -> Unit = {
        if (preview == null) onBack() else if (!state.busy) state.cancelImport()
    }
    BackHandler(onBack = back)
    Surface(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxSize()
                    .padding(start = 24.dp, top = if (landscape) 0.dp else 20.dp, end = 24.dp, bottom = 32.dp),
            ) {
                val canGoBack = preview == null || !state.busy
                if (landscape) {
                    CompactLandscapeHeader {
                        CompactHeaderAction("返回", onClick = back, enabled = canGoBack)
                        CompactHeaderTitle(pageTitle, Modifier.weight(1f))
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 57.dp).padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(
                            onClick = back,
                            modifier = Modifier.widthIn(min = 58.dp),
                            enabled = canGoBack,
                            shape = MaterialTheme.shapes.small,
                        ) { Text("返回") }
                        Text(pageTitle, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    }
                }
                HorizontalDivider()
                if (landscape) Spacer(Modifier.height(LandscapeHeaderContentGap))
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.migrationWarning.isNotBlank()) Text(
                    state.migrationWarning,
                    modifier = Modifier.padding(vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.managerNotice.isNotBlank()) Text(
                    state.managerNotice,
                    modifier = Modifier.padding(vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (preview != null) {
                    SourceImportPreview(
                        preview, state.managerRows.size, state.busy, state::confirmImport, state::cancelImport,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    val rows = state.managerRows
                    FlowRow(
                        modifier = Modifier.padding(top = if (landscape) 0.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(
                            onClick = { picker.launch(arrayOf("*/*")) },
                            enabled = !state.busy,
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) { Text("从文件导入") }
                        OutlinedButton(
                            onClick = { state.editSource() },
                            enabled = !state.busy,
                            shape = MaterialTheme.shapes.small,
                            border = if (state.busy) ButtonDefaults.outlinedButtonBorder(false)
                                else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) { Text("手动添加") }
                    }
                    Text(
                        if (rows.isEmpty()) "尚无点播源" else "已启用 ${rows.count { it.enabled }} / ${rows.size} 个片源",
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (rows.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ rows.forEach { state.testSource(it.id) } }, enabled = !state.busy && state.testing.isEmpty()) {
                            Text(if (state.testing.isEmpty()) "批量测速" else "检测中 · ${state.testing.size}")
                        }
                        TextButton({ state.sortFast = !state.sortFast }) { Text(if (state.sortFast) "默认顺序" else "按耗时排序") }
                        TextButton({ confirm = "export" }, enabled = !state.busy) { Text("导出") }
                        if (state.failed.isNotEmpty() && state.testing.isEmpty())
                            TextButton({ confirm = "disable" }) { Text("停用失败源") }
                    }
                    SourceList(state, onDelete = { deleteId = it }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    if (state.editing) SourceNameDialog(state)
    val delete = state.managerRows.find { it.id == deleteId }
    if (delete != null) AlertDialog(
        onDismissRequest = { deleteId = null },
        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { SourceDialogTitle("删除点播源？") },
        text = { Text("将移除「${delete.name}」。已有历史和进度会保留，重新添加同一端点后可继续观看。") },
        confirmButton = {
            TextButton(
                onClick = {
                    state.deleteSource(delete.id)
                    deleteId = null
                },
                shape = MaterialTheme.shapes.small,
            ) {
                Text("确认删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { deleteId = null }, shape = MaterialTheme.shapes.small) { Text("取消") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceList(state: CatalogState, onDelete: (String) -> Unit, modifier: Modifier) {
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(if (state.sortFast) state.managerRows.sortedBy { state.delays[it.id] ?: Long.MAX_VALUE } else state.managerRows, key = { it.id }) { source ->
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium)
                    Text("${secureUrl(source.url)?.host} · ${source.id.take(6)}", style = MaterialTheme.typography.bodySmall)
                    if (source.isAdult) Text(
                        "成人源",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Switch(
                    checked = source.enabled,
                    onCheckedChange = { state.setEnabled(source.id, it) },
                    modifier = Modifier.semantics { contentDescription = "启用${source.name}" },
                    enabled = !state.busy,
                )
            }
            FlowRow(
                modifier = Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val testing = source.id in state.testing
                TextButton(
                    onClick = { state.testSource(source.id) },
                    enabled = !testing && !state.busy,
                    shape = MaterialTheme.shapes.small,
                ) { Text(if (testing) "测试中…" else "测试") }
                TextButton(
                    onClick = { state.editSource(source) },
                    enabled = !state.busy,
                    shape = MaterialTheme.shapes.small,
                ) { Text("编辑") }
                TextButton(
                    onClick = { onDelete(source.id) },
                    enabled = !state.busy,
                    shape = MaterialTheme.shapes.small,
                ) { Text("删除") }
            }
            state.checkResults[source.id]?.let { result ->
                Text(
                    result,
                    modifier = Modifier.padding(bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceImportPreview(
    preview: ImportPreview,
    existingCount: Int,
    busy: Boolean,
    confirm: (List<SourceCandidate>) -> Unit,
    cancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selected by rememberSaveable(preview) {
        mutableStateOf(BooleanArray(preview.additions.size) { true })
    }
    val selectedCount = selected.count { it }
    val tooMany = existingCount + selectedCount > SOURCE_LIMIT
    Column(modifier.fillMaxWidth()) {
        Text(
            "可导入 ${preview.additions.size} · 重复 ${preview.duplicates.size} · 无效 ${preview.invalid.size} · 直播跳过 ${preview.liveCount}",
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
        )
        if (tooMany) Text(
            "当前选择将超过 ${SOURCE_LIMIT} 个点播源，请取消部分勾选。",
            color = MaterialTheme.colorScheme.error,
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.medium),
            contentPadding = PaddingValues(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(preview.additions) { index, source ->
                val checked = selected[index]
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                        value = checked, role = Role.Checkbox, enabled = !busy,
                        onValueChange = { enabled -> selected = selected.copyOf().also { it[index] = enabled } },
                    ).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
                    }
                    Text(
                        if (source.isAdult) "可添加 · ${source.name}（成人源，默认停用）" else "可添加 · ${source.name}" + if (source.enabled) "" else "（停用）",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(preview.duplicates) { reason -> Text("重复 · $reason", style = MaterialTheme.typography.bodyMedium) }
            items(preview.invalid) { reason -> Text("无效 · $reason", style = MaterialTheme.typography.bodyMedium) }
            items(preview.skippedLive) { name ->
                Text("跳过 · $name（直播源）", style = MaterialTheme.typography.bodyMedium)
            }
        }
        HorizontalDivider()
        FlowRow(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { confirm(preview.additions.filterIndexed { index, _ -> selected[index] }) },
                enabled = !busy && !tooMany && selectedCount > 0,
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text("确认导入（$selectedCount）")
            }
            OutlinedButton(
                onClick = cancel,
                enabled = !busy,
                shape = MaterialTheme.shapes.small,
                border = if (busy) ButtonDefaults.outlinedButtonBorder(false)
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            ) { Text("取消") }
        }
    }
}

@Composable
private fun SourceNameDialog(state: CatalogState) {
    val adding = state.editingId == null
    val dismiss = { if (!state.busy) state.closeEditor() }
    AlertDialog(
        onDismissRequest = dismiss,
        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { SourceDialogTitle(if (adding) "添加点播源" else "编辑点播源") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.draftName, onValueChange = { state.draftName = it }, label = { Text("名称") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.busy,
                    shape = MaterialTheme.shapes.small,
                )
                OutlinedTextField(
                    value = state.draftUrl, onValueChange = { state.draftUrl = it }, label = { Text("HTTPS 点播源地址") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = MaterialTheme.shapes.small,
                )
                OutlinedTextField(value = state.draftDetail, onValueChange = { state.draftDetail = it },
                    label = { Text("独立详情接口（可选）") }, singleLine = true, enabled = !state.busy)
                if (!adding) Text("更改端点后，旧进度仍属于原端点。", style = MaterialTheme.typography.bodySmall)
                if (state.managerNotice.isNotBlank()) Text(state.managerNotice, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = state::saveSource, enabled = !state.busy, shape = MaterialTheme.shapes.small) {
                Text(if (adding) "添加" else "保存")
            }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !state.busy, shape = MaterialTheme.shapes.small) { Text("取消") } },
    )
}

@Composable
private fun SourceDialogTitle(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 24.sp, lineHeight = 32.sp))
}
