package dev.libretv.android

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as MediaR
import kotlinx.coroutines.delay
import java.util.Locale

private val playerOverlayColors = darkColorScheme(
    primary = HallmarkTheatreText,
    onPrimary = HallmarkTheatre,
    onSurface = HallmarkTheatreText,
)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun PlaybackScreen(
    title: String,
    series: String?,
    url: String,
    sessionKey: Any,
    episodeNames: List<String>,
    episodeIndex: Int,
    onEpisode: (Int) -> Unit,
    onBack: () -> Unit,
    initialPositionMs: Long = 0L,
    initiallyPaused: Boolean = false,
    onCheckpoint: (Long, Long, Boolean) -> Unit = { _, _, _ -> },
    refreshUrl: (suspend () -> String?)? = null,
    onSwitchSource: (() -> Unit)? = null,
) {
    val activity = checkNotNull(LocalActivity.current)
    val landscape = isLandscapeLayout()
    val originalOrientation = rememberSaveable { activity.requestedOrientation }
    var fullScreen by rememberSaveable { mutableStateOf(landscape) }
    var lastLandscape by rememberSaveable { mutableStateOf(landscape) }
    var choosingEpisode by rememberSaveable { mutableStateOf(false) }
    val session = rememberPlaybackSession(sessionKey, url, initialPositionMs, initiallyPaused, onCheckpoint, refreshUrl)
    val switchEpisode: (Int) -> Unit = { index ->
        session.flush()
        onEpisode(index)
    }
    val pip = (activity as? MainActivity)?.inPip == true
    var tools by remember { mutableStateOf(false) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var lockControlVisible by remember(session) { mutableStateOf(false) }
    val initialBrightness = remember { activity.window.attributes.screenBrightness }
    var introHandled by remember(session) { mutableStateOf(initialPositionMs > 0) }
    var outroHandled by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session, session.positionMs, session.playing, session.canSeek) {
        if (series != null && session.playing && session.canSeek && session.durationMs > 0) {
            val from = session.positionMs
            val target = skipTarget(from, session.durationMs,
                session.prefs.getInt("intro" + series,0), session.prefs.getInt("outro" + series,0))
            if (target != null && target == session.durationMs && !outroHandled) {
                outroHandled = true
                session.seekTo(target)
            } else if (target != null && !introHandled && target < session.durationMs) session.seekTo(target)
            introHandled = true
        }
    }
    LaunchedEffect(session, session.phase) {
        if (session.phase == PlaybackPhase.ENDED) {
            introHandled = false
            outroHandled = false
            nextIndex(episodeIndex, episodeNames.size, session.autoNext)?.let(switchEpisode)
        }
    }
    var controlsVisible by remember(session) { mutableStateOf(true) }
    var scrubbing by remember(session) { mutableStateOf(false) }
    val accessibility = LocalAccessibilityManager.current
    val controlsTimeout = accessibility?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = 5_000L, containsIcons = true, containsText = true, containsControls = true,
    ) ?: 5_000L

    LaunchedEffect(landscape, pip) {
        if (!pip && landscape != lastLandscape) {
            lastLandscape = landscape
            if (!landscape) locked = false
            lockControlVisible = false
            fullScreen = landscape
            controlsVisible = true
        }
    }
    val bars = WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
    val controller = remember(activity) {
        val window = activity.window
        WindowCompat.getInsetsController(window, window.decorView)
    }
    val originalBarsBehavior = remember(controller) { controller.systemBarsBehavior }
    DisposableEffect(activity) {
        onDispose {
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = initialBrightness }
            controller.systemBarsBehavior = originalBarsBehavior
            controller.show(bars)
            activity.requestedOrientation = originalOrientation
        }
    }
    DisposableEffect(controller, fullScreen, landscape) {
        controller.systemBarsBehavior = if (fullScreen) {
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else originalBarsBehavior
        fun applyVisibility(types: Int) {
            if (types != 0) {
                if (fullScreen) controller.hide(types) else controller.show(types)
            }
        }
        // Rotation can transfer bar control after the windowed layout is already on screen.
        val listener = WindowInsetsControllerCompat.OnControllableInsetsChangedListener { _, types ->
            applyVisibility(types and bars)
        }
        controller.addOnControllableInsetsChangedListener(listener)
        applyVisibility(bars)
        onDispose { controller.removeOnControllableInsetsChangedListener(listener) }
    }
    LaunchedEffect(session, fullScreen, session.playing, controlsVisible, scrubbing, choosingEpisode, tools, controlsTimeout) {
        if (session.playing && controlsVisible && !scrubbing && !choosingEpisode && !tools) {
            delay(controlsTimeout)
            controlsVisible = false
        }
    }
    LaunchedEffect(session, session.phase) {
        if (session.phase != PlaybackPhase.PLAYING) controlsVisible = true
    }
    LaunchedEffect(lockControlVisible, locked, controlsTimeout) {
        if (lockControlVisible) {
            delay(controlsTimeout)
            lockControlVisible = false
        }
    }
    val setLocked: (Boolean) -> Unit = { value ->
        locked = value
        lockControlVisible = false
        controlsVisible = !value
    }
    val setFullScreen: (Boolean) -> Unit = { enter ->
        if (!enter) locked = false
        lockControlVisible = false
        fullScreen = enter
        controlsVisible = true
        activity.requestedOrientation = if (enter) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else originalOrientation
    }
    val back = {
        if (locked) lockControlVisible = true else if (fullScreen) setFullScreen(false) else { session.flush(); onBack() }
    }
    BackHandler(onBack = back)

    val toggleControls: () -> Unit = { controlsVisible = !controlsVisible }
    val gestureSemantics = Modifier.semantics {
        contentDescription = "播放画面"
        onClick(label = if (controlsVisible) "隐藏播放控件" else "显示播放控件") {
            toggleControls()
            true
        }
    }
    val timeline: @Composable () -> Unit = {
        PlaybackTimeline(session, fullScreen, onScrub = { scrubbing = it },
            onEnterFullScreen = { setFullScreen(true) })
    }
    val settingsAction: @Composable () -> Unit = {
        TextButton({ tools = true }) { Text("${session.speed}× · 播放设置") }
    }
    val switchSourceAction: @Composable () -> Unit = {
        if (session.failure != null && onSwitchSource != null) {
            TextButton(onClick = { session.flush(); onSwitchSource() }, shape = HallmarkControlShape) { Text("换源") }
        }
    }
    val chooseEpisode: () -> Unit = { choosingEpisode = true }
    val controls: @Composable () -> Unit = {
        PlaybackActions(session, episodeNames.size, episodeIndex, switchEpisode,
            onChoose = if (fullScreen) null else chooseEpisode) {
            if (fullScreen) {
                settingsAction()
                switchSourceAction()
            }
        }
        if (!fullScreen) {
            Row(Modifier.horizontalScroll(rememberScrollState())) { settingsAction() }
            switchSourceAction()
        }
    }
    if (tools && !pip) PlayerTools(session, series) { tools = false }
    if (pip) {
        PlaybackVideo(session, Modifier.fillMaxSize(), Color.Black)
        return
    }
    val failed = session.failure != null
    if (fullScreen) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            PlaybackVideo(session, Modifier.matchParentSize(), Color.Black)
            if (locked) {
                Box(
                    Modifier.matchParentSize().clickable(
                        interactionSource = null, indication = null,
                        onClickLabel = "显示解锁图标", onClick = { lockControlVisible = true },
                    ).semantics { contentDescription = "播放画面" },
                )
            } else if (!failed) {
                VideoGestures(
                    session,
                    Modifier.matchParentSize().then(gestureSemantics),
                    onRightEdgeTap = { if (lockControlVisible) setLocked(true) else lockControlVisible = true },
                ) {
                    lockControlVisible = false
                    toggleControls()
                }
            }
            if (!locked && (controlsVisible || failed)) {
                Text(
                    title,
                    Modifier.align(Alignment.TopStart)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .background(HallmarkTheatreScrim, HallmarkControlShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = HallmarkTheatreText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                session.failure?.let { message ->
                    Text(message, Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
                        .background(HallmarkTheatreScrim, HallmarkControlShape).padding(12.dp),
                        color = HallmarkTheatreText, style = MaterialTheme.typography.bodyMedium)
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .heightIn(max = maxHeight / 4)
                        .background(HallmarkTheatreScrim)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                ) {
                    MaterialTheme(colorScheme = playerOverlayColors) {
                        CompositionLocalProvider(LocalContentColor provides HallmarkTheatreText) {
                            timeline()
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { controls() }
                                TextButton(onClick = chooseEpisode) { Text("选集") }
                                PlayerIcon("退出全屏", MediaR.drawable.exo_ic_fullscreen_exit) { setFullScreen(false) }
                            }
                        }
                    }
                }
            }
            if (lockControlVisible) {
                FilledIconButton(
                    onClick = { setLocked(!locked) },
                    modifier = Modifier.align(AbsoluteAlignment.CenterRight)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Right))
                        .absolutePadding(right = 12.dp).size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = HallmarkTheatreScrim, contentColor = HallmarkTheatreText,
                    ),
                ) {
                    Icon(painterResource(if (locked) R.drawable.ic_playback_unlock else R.drawable.ic_playback_lock),
                        contentDescription = if (locked) "解锁" else "锁屏", modifier = Modifier.size(24.dp))
                }
            }
        }
    } else {
        val windowedVideo: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier) {
                PlaybackVideo(session, Modifier.matchParentSize())
                VideoGestures(session, Modifier.matchParentSize().then(gestureSemantics), tap = toggleControls)
                if (controlsVisible || failed) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, HallmarkTheatreScrim)))
                            .padding(start = 12.dp, top = 12.dp, end = 4.dp),
                    ) {
                        MaterialTheme(colorScheme = playerOverlayColors) {
                            CompositionLocalProvider(LocalContentColor provides HallmarkTheatreText) { timeline() }
                        }
                    }
                }
            }
        }
        Surface(Modifier.fillMaxSize()) {
            val navigationBars = WindowInsets.navigationBars
            val navigationColor = MaterialTheme.colorScheme.surfaceContainerLow
            val content = Modifier.fillMaxSize().drawBehind {
                val bottom = navigationBars.getBottom(this).toFloat()
                drawRect(navigationColor, Offset(0f, size.height - bottom), Size(size.width, bottom))
            }.windowInsetsPadding(WindowInsets.safeDrawing)
            Column(if (landscape) content else content.verticalScroll(rememberScrollState())) {
                if (landscape) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = maxWidth >= 600.dp
                        val controlsWidth = if (wide) (maxWidth / 2.65f).coerceAtLeast(230.dp) else maxWidth * 0.45f
                        val controlsPadding = if (wide) 24.dp else 20.dp
                        Row(Modifier.fillMaxSize()) {
                            windowedVideo(Modifier.weight(1f).fillMaxHeight())
                            if (wide) VerticalDivider()
                            WindowedControls(
                                session,
                                Modifier.width(controlsWidth).fillMaxHeight()
                                    .background(if (wide) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface)
                                    .verticalScroll(rememberScrollState()),
                                padding = PaddingValues(start = controlsPadding, end = controlsPadding,
                                    top = LandscapeHeaderContentGap, bottom = 16.dp),
                                header = {
                                    CompactLandscapeHeader(Modifier.padding(horizontal = 12.dp)) {
                                        CompactHeaderAction("返回", onClick = back)
                                        CompactHeaderTitle(title, Modifier.weight(1f))
                                    }
                                },
                                controls = controls,
                            )
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = back, shape = HallmarkControlShape) { Text("返回") }
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    }
                    InsetPlaybackVideo(windowedVideo)
                    WindowedControls(session, Modifier.fillMaxWidth(), controls = controls)
                }
            }
        }
    }
    if (choosingEpisode) {
        val choices = episodeNames.ifEmpty { listOf(title) }
        val activeIndex = if (episodeNames.isEmpty()) 0 else episodeIndex
        val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        val dialogWidth = (windowWidth * 0.78f).coerceAtMost(560.dp)
        AlertDialog(
            onDismissRequest = { choosingEpisode = false },
            modifier = Modifier.width(dialogWidth)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, HallmarkPanelShape),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = HallmarkPanelShape,
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text("选择剧集", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 24.sp, lineHeight = 32.sp))
            },
            text = {
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIndex.coerceIn(choices.indices))
                LazyColumn(state = listState, modifier = Modifier.heightIn(max = 360.dp)) {
                    items(choices.size) { index ->
                        val current = index == activeIndex
                        TextButton(
                            modifier = Modifier.fillMaxWidth(), onClick = {
                                choosingEpisode = false
                                if (!current) switchEpisode(index)
                            },
                            shape = HallmarkControlShape,
                        ) {
                            Text(choices[index] + if (current) " · 当前" else "", Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingEpisode = false }, shape = HallmarkControlShape) { Text("关闭") } },
        )
    }
}

@Composable
private fun WindowedControls(
    session: PlaybackSession,
    modifier: Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    header: @Composable () -> Unit = {},
    controls: @Composable () -> Unit,
) {
    Column(modifier) {
        header()
        Column(Modifier.padding(padding)) {
            Text(session.failure ?: session.status, style = MaterialTheme.typography.titleMedium)
            controls()
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val audio = when {
                session.audioAdvanced -> "已输出"
                session.audioTrack -> "已选择"
                else -> "等待"
            }
            val picture = if (session.audioOnly) "纯音频" else "首帧 " + (if (session.firstFrame) "已显示" else "等待")
            Text("$picture  ·  音轨 $audio",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("清单 " + session.manifests + "  ·  媒体加载 " + session.mediaLoads,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InsetPlaybackVideo(content: @Composable (Modifier) -> Unit) {
    val surface = MaterialTheme.colorScheme.surface
    // The Media3 SurfaceView composites separately, so paint the rounded corners above it.
    content(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).aspectRatio(16f / 9f)
            .drawWithCache {
                val outline = HallmarkPanelShape.createOutline(size, layoutDirection, this)
                val corners = if (outline is Outline.Rounded) Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    addRoundRect(outline.roundRect)
                } else null
                onDrawWithContent {
                    drawContent()
                    if (corners != null) drawPath(corners, surface)
                }
            },
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlaybackVideo(session: PlaybackSession, modifier: Modifier, background: Color = HallmarkTheatre) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setBackgroundColor(background.toArgb())
                setShutterBackgroundColor(background.toArgb())
            }
        },
        update = { view ->
            view.resizeMode = session.resize
            if (view.player !== session.player) view.player = session.player
            view.keepScreenOn = session.wantsPlay && session.phase != PlaybackPhase.ENDED && session.failure == null
        },
        onRelease = { it.keepScreenOn = false; it.player = null },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackTimeline(
    session: PlaybackSession, fullScreen: Boolean, onScrub: (Boolean) -> Unit, onEnterFullScreen: () -> Unit,
) {
    var drag by remember(session) { mutableStateOf<Float?>(null) }
    val duration = session.durationMs
    val position = drag?.let { (duration * it.toDouble()).toLong() } ?: session.positionMs
    val fraction = drag ?: if (duration > 0) (session.positionMs.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
    val buffered = if (duration > 0) (session.buffered.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
    val canSeek = session.canSeek && duration > 0 && session.failure == null
    val tint = MaterialTheme.colorScheme.primary
    DisposableEffect(session) { onDispose { onScrub(false) } }
    val readout: @Composable () -> Unit = {
        Text(clockText(position) + " / " + if (duration > 0) clockText(duration) else "--:--",
            modifier = Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val seekBar: @Composable (Modifier) -> Unit = { modifier ->
        Slider(
            value = fraction,
            enabled = canSeek,
            onValueChange = { drag = it; onScrub(true) },
            onValueChangeFinished = {
                drag?.let { session.seekTo((duration * it.toDouble()).toLong()) }
                drag = null
                onScrub(false)
            },
            thumb = {
                Box(Modifier.size(12.dp).background(tint.copy(alpha = if (canSeek) 1f else .45f), CircleShape))
            },
            track = { slider ->
                Box(Modifier.fillMaxWidth().height(4.dp).background(tint.copy(alpha = .24f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(buffered).fillMaxHeight().background(tint.copy(alpha = .45f), CircleShape))
                    Box(Modifier.fillMaxWidth(slider.value).fillMaxHeight().background(tint, CircleShape))
                }
            },
            modifier = modifier.semantics { contentDescription = "播放进度" },
        )
    }
    if (fullScreen) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            readout()
            seekBar(Modifier.weight(1f).height(36.dp))
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                readout()
                seekBar(Modifier.fillMaxWidth())
            }
            PlayerIcon("全屏", MediaR.drawable.exo_ic_fullscreen_enter, onClick = onEnterFullScreen)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlaybackActions(
    session: PlaybackSession, count: Int, index: Int, onEpisode: (Int) -> Unit, onChoose: (() -> Unit)?,
    trailingActions: @Composable () -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (session.failure != null) {
            if (session.valid) TextButton(onClick = session::retry, shape = HallmarkControlShape) { Text("重试") }
        } else {
            val ended = session.phase == PlaybackPhase.ENDED
            val pause = session.wantsPlay && !ended
            PlayerIcon(if (ended) "重播" else if (pause) "暂停" else "播放",
                if (pause) MediaR.drawable.exo_ic_pause_circle_filled else MediaR.drawable.exo_ic_play_circle_filled,
                enabled = session.player != null, large = true, onClick = session::togglePlay)
        }
        if (count > 0) {
            PlayerIcon("上一集", MediaR.drawable.exo_ic_skip_previous, enabled = index > 0, large = true) { onEpisode(index - 1) }
            PlayerIcon("下一集", MediaR.drawable.exo_ic_skip_next, enabled = index < count - 1, large = true) { onEpisode(index + 1) }
            if (onChoose != null) TextButton(onClick = onChoose, shape = HallmarkControlShape) { Text("选集") }
        }
        trailingActions()
    }
}

@Composable
private fun PlayerIcon(label: String, drawable: Int, enabled: Boolean = true, large: Boolean = false, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(drawable), contentDescription = label, modifier = Modifier.size(if (large) 40.dp else 24.dp))
    }
}

internal fun clockText(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return if (seconds < 3600) String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
