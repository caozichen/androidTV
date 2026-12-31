package dev.libretv.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val compactWordmark = HallmarkWordmark.copy(fontSize = 21.sp, lineHeight = 24.sp, letterSpacing = 0.sp)

@Composable
internal fun CatalogScreen(state: CatalogState) {
    val homeScroll = rememberLazyListState()
    val controlsScroll = rememberLazyListState()
    val detailScroll = key(state.detail?.ref) { rememberLazyListState() }
    val introScroll = key(state.detail?.ref) { rememberLazyListState() }
    val switchScroll = key(state.detail?.ref) { rememberLazyListState() }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var showProgress by rememberSaveable { mutableStateOf(false) }
    val player = state.player
    val hit = state.detail
    BackHandler(enabled = player == null && (hit != null || state.settingsPage != null), onBack = state::back)
    when {
        player != null -> {
            val line = if (player.ref == null) null else state.lines.getOrNull(state.lineIndex)
            val labels = remember(line) { line?.episodeLabels().orEmpty() }
            PlaybackScreen(
                title = player.title,
                series = player.ref?.video?.let { "${it.sourceId}:${it.vodId}" },
                url = player.url,
                sessionKey = player.watch ?: CONTROL_HLS_URL,
                initialPositionMs = player.startMs,
                initiallyPaused = player.initiallyPaused,
                onCheckpoint = { position, duration, complete -> state.checkpoint(player, position, duration, complete) },
                refreshUrl = if (player.ref == null) null else suspend { state.refreshEpisodeUrl(player) },
                onSwitchSource = if (player.ref == null) null else state::chooseOtherSource,
                episodeNames = labels,
                episodeIndex = player.index,
                onEpisode = { index -> if (state.player == player && index in labels.indices) state.play(index) },
                onBack = state::back,
            )
        }
        state.managing -> SourceManagerScreen(state, state::back)
        state.settingsPage == SettingsPage.ENVIRONMENT -> EnvironmentScreen(onBack = state::back)
        state.settingsPage == SettingsPage.CACHE -> SettingsScreen(state::back, state::openEnvironmentCheck)
        else -> Surface(Modifier.fillMaxSize()) {
            val compactHeader = isLandscapeLayout()
            val sources = remember(state.managerRows) { state.managerRows.associateBy { it.id } }
            val repeated = remember(sources) { sources.values.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys }
            val sourceLabel = { record: WatchRecord -> historySourceLabel(record, sources, repeated) }
            var limit by rememberSaveable(state.filterAdult) { mutableIntStateOf(3) }
            val records = if (hit == null) key(state.filterAdult) {
                val flow = remember(limit) { state.homeHistory(state.filterAdult, limit + 1) }
                flow.collectAsState(emptyList()).value
            } else emptyList()
            var clearing by remember { mutableStateOf(false) }
            var deleting by remember { mutableStateOf<WatchRecord?>(null) }
            deleting?.let { record ->
                HistoryConfirmation(
                    "删除观看记录？", "删除《${record.title}》 ${record.year}\n${sourceLabel(record)} 下所有分集的进度。",
                    "确认删除", { state.deleteHistory(record.ref.video); deleting = null }, { deleting = null },
                )
            }
            if (clearing) HistoryConfirmation(
                "清空观看历史？", "同时删除所有来源及分集的播放进度，包括过滤隐藏的记录。",
                "确认清空", { state.clearHistory(); clearing = false }, { clearing = false },
            )

            CatalogLayout(
                hasContent = if (hit == null) {
                    state.managerRows.any { it.enabled } || records.isNotEmpty() || state.updates.isNotEmpty() || state.notice.isNotBlank()
                } else state.choosingSource || state.lines.isNotEmpty(),
                mainScroll = if (hit == null) homeScroll else if (state.choosingSource) switchScroll else detailScroll,
                controlsScroll = if (hit == null) controlsScroll else introScroll,
                header = { CatalogHeader(state, filmTitle = hit?.film?.title, compact = compactHeader) },
                compactHeader = compactHeader,
                maxControlsWidth = if (hit == null) 520.dp else 1112.dp,
                controls = {
                    if (hit == null) {
                        homeControls(state, showSources) { showSources = !showSources }
                    } else {
                        item(key = "film-intro") { FilmIntroduction(state, hit, sourceLabel, showTitle = !compactHeader) }
                    }
                },
            ) { wide, columns ->
                if (hit == null) {
                    homeContent(
                        state, records, limit, sourceLabel, showProgress, wide,
                        onShowProgress = { showProgress = !showProgress },
                        onClear = { clearing = true },
                        onDelete = { deleting = it },
                        onLimit = { limit = it },
                    )
                } else {
                    filmContent(state, wide, columns)
                }
            }
        }
    }
}

@Composable
private fun CatalogLayout(
    hasContent: Boolean,
    mainScroll: LazyListState,
    controlsScroll: LazyListState,
    header: @Composable () -> Unit,
    compactHeader: Boolean,
    maxControlsWidth: Dp,
    controls: LazyListScope.() -> Unit,
    content: LazyListScope.(wide: Boolean, columns: Int) -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val expanded = maxWidth >= 850.dp
        val wide = maxWidth >= 600.dp
        val gutter = if (expanded) 44.dp else if (wide) 36.dp else 24.dp
        val top = if (compactHeader) 0.dp else if (wide) 24.dp else 20.dp
        val headerGap = if (compactHeader) LandscapeHeaderContentGap else 24.dp
        val gap = if (expanded) 36.dp else 24.dp
        val columns = if (expanded) 4 else if (wide) 3 else 2
        val catalogWidth = maxWidth.coerceAtMost(1112.dp)
        val innerWidth = catalogWidth - gutter * 2
        val leftWidth = if (hasContent) ((innerWidth - gap) * (.8f / 2.2f)).coerceAtLeast(218.dp)
            else innerWidth.coerceAtMost(maxControlsWidth)
        val frame = Modifier.widthIn(max = 1112.dp).fillMaxSize().padding(horizontal = gutter)
        if (wide) {
            Column(frame.padding(top = top)) {
                header()
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(top = headerGap),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    LazyColumn(
                        modifier = Modifier.width(leftWidth).fillMaxHeight(),
                        state = controlsScroll,
                        contentPadding = PaddingValues(bottom = 36.dp),
                        content = controls,
                    )
                    if (hasContent) LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .catalogSideRule(MaterialTheme.colorScheme.outlineVariant)
                            .padding(start = if (expanded) 32.dp else 24.dp),
                        state = mainScroll,
                        contentPadding = PaddingValues(bottom = 36.dp),
                    ) {
                        content(true, columns)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = frame,
                state = mainScroll,
                contentPadding = PaddingValues(top = top, bottom = 32.dp),
            ) {
                item(key = "catalog-header") { header() }
                item(key = "catalog-controls-gap") { Spacer(Modifier.height(headerGap)) }
                controls()
                content(false, columns)
            }
        }
    }
}

@Composable
private fun CatalogHeader(state: CatalogState, filmTitle: String?, compact: Boolean) {
    val backLabel = if (state.choosingSource) "返回详情" else "返回搜索"
    Column {
        if (compact) {
            CompactLandscapeHeader {
                if (filmTitle == null) {
                    Text("LibreTV", Modifier.weight(1f).semantics { heading() }, style = compactWordmark)
                    CompactHeaderAction("设置", onClick = state::openSettings)
                } else {
                    CompactHeaderAction(backLabel, onClick = state::back)
                    Spacer(Modifier.weight(1f))
                    CompactHeaderTitle(filmTitle)
                }
            }
        } else if (filmTitle != null) {
            TextButton(onClick = state::back, shape = MaterialTheme.shapes.small) { Text(backLabel) }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "LibreTV",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = HallmarkWordmark,
                )
                TextButton(onClick = state::openSettings, shape = MaterialTheme.shapes.small) {
                    Text("设置")
                }
            }
        }
        HorizontalDivider()
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.homeControls(state: CatalogState, showSources: Boolean, toggleSources: () -> Unit) {
    item(key = "search-field") {
        SearchField(state)
    }
    item(key = "search-samples") {
        FlowRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { state.search(SAMPLE) }, enabled = !state.busy, shape = MaterialTheme.shapes.small) {
                Text(SAMPLE)
            }
            if (!state.searching && (state.updates.isNotEmpty() || state.notice.isNotBlank())) {
                TextButton(onClick = state::showFeed) { Text("返回推荐") }
            }
            if (state.searching) TextButton(onClick = state::stopSearch, shape = MaterialTheme.shapes.small) {
                Text("取消搜索")
            }
        }
    }
    if (state.terms.isNotEmpty()) item(key = "recent-terms") {
        var expanded by rememberSaveable { mutableStateOf(false) }
        TextButton({ expanded = !expanded }) { Text(if (expanded) "收起搜索历史" else "搜索历史") }
        if (expanded) FlowRow {
            state.terms.forEach { term -> TextButton({ state.search(term) }) { Text(term, maxLines = 1) } }
            TextButton({ state.changeTerms(emptyList()) }) { Text("清空搜索历史") }
        }
    }
    if (state.managerRows.isNotEmpty()) {
        val count = state.managerRows.size
        item(key = "source-toggle") {
            Box(Modifier.sourcePanelRow(top = true, bottom = !showSources)) {
                TextButton(onClick = toggleSources, shape = MaterialTheme.shapes.small) {
                    Text("搜索片源 · 已启用 ${state.managerRows.count { it.enabled }} / $count")
                }
            }
        }
        if (showSources) {
            item(key = "source-filter") {
                Row(Modifier.sourcePanelRow(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.filterAdult, onCheckedChange = state::updateFilter)
                    Text("过滤成人源及成人分类")
                }
            }
            itemsIndexed(state.managerRows, key = { _, source -> "source:${source.id}" }) { index, source ->
                Box(Modifier.sourcePanelRow(bottom = index == count - 1).padding(start = 8.dp, bottom = 4.dp)) {
                    CatalogChip(source.enabled, !state.busy, { state.setEnabled(source.id, !source.enabled) }) {
                        Text(if (source.isAdult) "${source.name}（成人源）" else source.name)
                    }
                }
            }
        }
    }
    item(key = "catalog-actions") {
        Column(Modifier.padding(top = if (state.managerRows.isNotEmpty()) 12.dp else 0.dp)) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                CatalogUtility(
                    if (state.managerRows.isEmpty()) "添加点播源" else "点播源管理",
                    { state.managing = true },
                    Modifier.weight(1f),
                    Alignment.CenterStart,
                )
                VerticalDivider(Modifier.fillMaxHeight())
                CatalogUtility("播放对照样片", state::playControl, Modifier.weight(1f), Alignment.CenterEnd)
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Modifier.sourcePanelRow(top: Boolean = false, bottom: Boolean = false): Modifier {
    val topRadius = if (top) 16.dp else 0.dp
    val bottomRadius = if (bottom) 16.dp else 0.dp
    return fillMaxWidth()
        .background(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topRadius, topRadius, bottomRadius, bottomRadius),
        )
        .padding(horizontal = 12.dp)
        .padding(top = if (top) 8.dp else 0.dp, bottom = if (bottom) 8.dp else 0.dp)
}

@Composable
private fun SearchField(state: CatalogState) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.small
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("片名", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Surface(
            color = colors.surfaceContainerLow,
            shape = shape,
            modifier = Modifier.fillMaxWidth().border(
                if (focused) 2.dp else 1.dp,
                if (focused) colors.primary else colors.outline,
                shape,
            ),
        ) {
            Row(
                modifier = Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicTextField(
                    value = state.query,
                    onValueChange = { state.query = it.take(100) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "片名" },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (!state.busy) state.search() }),
                    decorationBox = { input -> Box(contentAlignment = Alignment.CenterStart) { input() } },
                )
                Button(
                    onClick = { state.search() },
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = shape,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                ) { Text("搜索") }
            }
        }
    }
}

@Composable
private fun CatalogUtility(title: String, action: () -> Unit, modifier: Modifier, alignment: Alignment) {
    TextButton(
        onClick = action,
        modifier = modifier.fillMaxHeight().heightIn(min = 54.dp),
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = alignment) {
            Text(title, textAlign = if (alignment == Alignment.CenterEnd) TextAlign.End else TextAlign.Start)
        }
    }
}

private fun LazyListScope.homeContent(
    state: CatalogState,
    records: List<WatchRecord>,
    limit: Int,
    sourceLabel: (WatchRecord) -> String,
    showProgress: Boolean,
    wide: Boolean,
    onShowProgress: () -> Unit,
    onClear: () -> Unit,
    onDelete: (WatchRecord) -> Unit,
    onLimit: (Int) -> Unit,
) {
    if (state.managerRows.any { it.enabled } && state.updates.isEmpty() && state.notice.isBlank())
        item(key = "discover") { DiscoverScreen(state) }
    if (records.isNotEmpty()) {
        item(key = "history-heading") {
            Column {
                if (!wide) Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CatalogSectionHeading("最近观看", Modifier.weight(1f))
                    TextButton(onClick = onClear, shape = MaterialTheme.shapes.small) { Text("清空历史") }
                }
            }
        }
        items(records.take(limit), key = { "history:${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { record ->
            Column {
                HorizontalDivider()
                RecentWatchRow(record, sourceLabel(record), !state.busy, { state.openHistory(record) }, { onDelete(record) })
            }
        }
        if (records.size > limit || limit > 3) item(key = "history-more") {
            Row {
                if (records.size > limit) TextButton(onClick = { onLimit(limit + 20) }, shape = MaterialTheme.shapes.small) {
                    Text("查看更多历史")
                }
                if (limit > 3) TextButton(onClick = { onLimit(3) }, shape = MaterialTheme.shapes.small) { Text("收起历史") }
            }
        }
    }
    if (state.updates.isEmpty() && state.notice.isBlank()) return
    item(key = "search-heading") {
        Column {
            if (!wide || records.isNotEmpty()) Spacer(Modifier.height(24.dp))
            if (state.updates.isNotEmpty()) CatalogSectionHeading("搜索结果")
        }
    }
    if (state.searching) item(key = "search-progress") {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                trackColor = MaterialTheme.colorScheme.secondaryContainer,
            )
            Text("搜索中 · 已完成 ${state.updates.values.count { it.done }} / ${state.updates.size} 个片源")
        }
    }
    if (state.notice.isNotBlank()) item(key = "search-notice") {
        CatalogNotice(state.notice, Modifier.padding(vertical = 8.dp))
    }
    if (state.updates.isNotEmpty()) item(key = "search-actions") {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onShowProgress, shape = MaterialTheme.shapes.small) { Text("各源状态") }
            if (!state.searching) TextButton(
                onClick = { state.search(state.searchedTerm, refresh = true) },
                shape = MaterialTheme.shapes.small,
            ) { Text("重新搜索") }
        }
    }
    if (showProgress || state.hits.isEmpty()) items(state.updates.values.toList(), key = { "status:${it.source.id}" }) { update ->
        val outcome = update.error ?: when {
            update.done -> "完成"
            state.searching -> "加载中"
            else -> "已取消"
        }
        val cap = if (update.truncated) " · 仅前 5 页" else ""
        Column {
            HorizontalDivider()
            Text(
                "${update.source.name} · ${update.pages} 页 · ${update.films.size} 条 · $outcome$cap",
                modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (update.done && update.error != null) TextButton(
                onClick = { state.retrySource(update.source.id) },
                shape = MaterialTheme.shapes.small,
            ) { Text("重试此源") }
        }
    }
    items(groupedFilms(state.hits), key = { "film:${it.first().source.id}:${it.first().film.id}" }) { group ->
        val entry = group.first()
        var expanded by rememberSaveable { mutableStateOf(false) }
        val label = if (group.size == 1) state.sourceLabel(entry)
            else if (expanded) "收起来源" else "${group.size} 条匹配 · 选择来源"
        FilmButton(entry, label) {
            if (group.size == 1) state.open(entry) else expanded = !expanded
        }
        if (expanded && group.size > 1) group.forEach { match ->
            TextButton({ state.open(match) }) { Text(state.sourceLabel(match) + " · " + match.film.id) }
        }
    }
    if (state.hits.isNotEmpty()) item(key = "results-rule") { HorizontalDivider() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilmIntroduction(state: CatalogState, hit: FilmHit, sourceLabel: (WatchRecord) -> String, showTitle: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showTitle) Text(
            hit.film.title,
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            listOf(state.sourceLabel(hit), hit.film.year, hit.film.category).filter { it.isNotBlank() }.joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.choosingSource) return@Column
        TextButton(onClick = state::chooseOtherSource, shape = MaterialTheme.shapes.small) { Text("换源") }
        if (state.detailStatus.isNotBlank()) CatalogNotice(state.detailStatus)
        if (!state.loadingDetail && state.lines.isEmpty()) TextButton(
            onClick = { state.reloadDetail(hit) },
            shape = MaterialTheme.shapes.small,
        ) { Text("重新加载") }
        EpisodeHistoryActions(state, hit, sourceLabel)
        if (state.lines.isNotEmpty() && !state.requiresEpisodeSelection()) {
            val previous = state.detailHistory()
            val label = when {
                state.lastEpisode != null && state.lastEpisode != previous?.ref -> "播放已选剧集"
                previous == null -> "播放第一集"
                previous.completed -> "重播 ${previous.episodeName}"
                else -> "继续 ${previous.episodeName}"
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = state::primaryPlay, shape = MaterialTheme.shapes.small) { Text(label) }
                if (state.nextAfterCompletion() != null) TextButton(
                    onClick = state::playNextAfterCompletion,
                    shape = MaterialTheme.shapes.small,
                ) { Text("播放下一集") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.filmContent(state: CatalogState, wide: Boolean, columns: Int) {
    if (!state.choosingSource && state.lines.isEmpty()) return
    item(key = "detail-section-rule") {
        if (!wide) Column(Modifier.padding(top = 24.dp, bottom = 20.dp)) { HorizontalDivider() }
    }
    if (state.choosingSource) {
        item(key = "switch-heading") {
            CatalogSectionHeading("选择其他来源", Modifier.padding(bottom = 12.dp))
        }
        val options = state.sourceOptions()
        if (options.isNotEmpty()) item(key = "test-options") {
            TextButton(state::probeOptions) { Text("测首集首包并排序") }
            Text("每源首条候选 · HLS 测清单，非视频带宽", style = MaterialTheme.typography.bodySmall)
        }
        if (options.isEmpty()) item(key = "switch-empty") {
            Text(if (state.searching) "正在等待其他片源" else "当前搜索没有其他来源，请返回搜索调整关键词或片源")
        }
        items(options, key = { "switch:${it.source.id}:${it.film.id}" }) { option ->
            val result = when (val ms = state.latency[option.ref]) {
                null -> ""
                -2L -> "测速中 · "
                -1L -> "不可用 · "
                else -> "$ms ms · "
            }
            FilmButton(option, result + state.sourceLabel(option) + " · 条目 " + option.film.id) { state.open(option, switch = true) }
        }
        return
    }

    item(key = "lines-heading") {
        CatalogSectionHeading("播放线路", Modifier.padding(bottom = 12.dp))
    }
    item(key = "lines") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.lines.forEachIndexed { index, line ->
                CatalogChip(state.lineIndex == index, true, { state.selectLine(index) }) { Text(line.name) }
            }
        }
    }
    item(key = "episodes-heading") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CatalogSectionHeading("选择剧集", Modifier.weight(1f).padding(top = 20.dp, bottom = 12.dp))
            TextButton({ state.reverse = !state.reverse }) { Text(if (state.reverse) "恢复正序" else "倒序排列") }
        }
    }
    val labels = state.lines[state.lineIndex].episodeLabels()
    items((labels.size + columns - 1) / columns, key = { row -> "episodes:${row * columns}" }) { rowIndex ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(columns) { column ->
                val cell = rowIndex * columns + column
                val index = if (state.reverse) labels.lastIndex - cell else cell
                val label = labels.getOrNull(index)
                if (label == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val selected = state.lastEpisode != null && state.lastEpisode == state.episodeRef(index)
                    val colors = MaterialTheme.colorScheme
                    OutlinedButton(
                        onClick = { state.play(index) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        border = BorderStroke(1.dp, if (selected) colors.outline else colors.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (selected) colors.secondaryContainer else colors.surface,
                            contentColor = colors.onSurface,
                        ),
                    ) {
                        Text(if (selected) "$label · 已选" else label, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

private fun CatalogState.sourceLabel(hit: FilmHit): String =
    if (managerRows.count { it.name == hit.source.name } > 1) "${hit.source.name} · ${hit.source.id.take(6)}" else hit.source.name

@Composable
private fun FilmButton(hit: FilmHit, sourceLabel: String, onClick: () -> Unit) {
    Column {
        HorizontalDivider()
        TextButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 65.dp),
            shape = MaterialTheme.shapes.small,
            contentPadding = PaddingValues(12.dp),
        ) {
            Poster(hit.film, Modifier.size(44.dp,62.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(hit.film.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    listOf(sourceLabel, hit.film.year, hit.film.category, hit.film.quality).filter { it.isNotBlank() }.joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun CatalogChip(selected: Boolean, enabled: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    FilterChip(
        selected = selected,
        enabled = enabled,
        onClick = onClick,
        label = label,
        modifier = Modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.small,
        leadingIcon = if (selected) ({ Text("✓") }) else null,
    )
}

@Composable
private fun CatalogSectionHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun CatalogNotice(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(message, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun Modifier.catalogSideRule(color: Color): Modifier = drawBehind {
    val x = if (layoutDirection == LayoutDirection.Ltr) 0.5.dp.toPx() else size.width - 0.5.dp.toPx()
    drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
}
