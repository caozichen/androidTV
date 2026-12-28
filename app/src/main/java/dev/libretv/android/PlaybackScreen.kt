package dev.libretv.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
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

private val fullScreenColors = darkColorScheme(
    primary = HallmarkTheatreText,
    onPrimary = HallmarkTheatre,
    onSurface = HallmarkTheatreText,
    secondaryContainer = Color(0xFF49454F),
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
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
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
        if (session.phase == PlaybackPhase.FAILED || session.phase == PlaybackPhase.ENDED) locked = false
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
    LaunchedEffect(session, fullScreen, session.playing, controlsVisible, scrubbing, choosingEpisode, controlsTimeout) {
        if (fullScreen && session.playing && controlsVisible && !scrubbing && !choosingEpisode) {
            delay(controlsTimeout)
            controlsVisible = false
        }
    }
    LaunchedEffect(session, session.phase) {
        if (session.phase != PlaybackPhase.PLAYING) controlsVisible = true
    }
    val setFullScreen: (Boolean) -> Unit = { enter ->
        if (!enter) locked = false
        fullScreen = enter
        controlsVisible = true
        activity.requestedOrientation = if (enter) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else originalOrientation
    }
    val back = { if (locked) locked = false else if (fullScreen) setFullScreen(false) else { session.flush(); onBack() } }
    BackHandler(onBack = back)

    val controls: @Composable () -> Unit = {
        PlaybackControls(session, episodeNames.size, episodeIndex, switchEpisode,
            onChoose = { choosingEpisode = true }, onScrub = { scrubbing = it })
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ tools = true }) { Text("${session.speed}× · 播放设置") }
            if (fullScreen) TextButton({ locked = true }) { Text("锁屏") }
        }
        if (session.failure != null && onSwitchSource != null) {
            TextButton(onClick = { session.flush(); onSwitchSource() }, shape = HallmarkControlShape) { Text("换源") }
        }
    }
    if (tools && !pip) PlayerTools(session, series) { tools = false }
    if (pip) {
        PlaybackVideo(session, Modifier.fillMaxSize(), Color.Black, gestures = false)
        return
    }
    if (fullScreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PlaybackVideo(session, Modifier.fillMaxSize(), Color.Black, gestures = false)
            val failed = session.failure != null
            if (locked) {
                FilledTonalButton(onClick = { locked = false },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(24.dp)) { Text("解锁") }
            } else if (!failed) {
                VideoGestures(session, Modifier.matchParentSize().semantics { contentDescription = "播放画面" }) {
                    controlsVisible = !controlsVisible
                }
            }
            if (!locked && (controlsVisible || failed)) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(HallmarkTheatreScrim)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                ) {
                    MaterialTheme(colorScheme = fullScreenColors) {
                        CompositionLocalProvider(LocalContentColor provides HallmarkTheatreText) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                PlayerIcon("退出全屏", MediaR.drawable.exo_ic_fullscreen_exit) { setFullScreen(false) }
                            }
                            Text(session.failure ?: session.status, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            controls()
                        }
                    }
                }
            }
        }
    } else {
        Surface(Modifier.fillMaxSize()) {
            val navigationBars = WindowInsets.navigationBars
            val navigationColor = MaterialTheme.colorScheme.surfaceContainerLow
            val content = Modifier.fillMaxSize().drawBehind {
                val bottom = navigationBars.getBottom(this).toFloat()
                drawRect(navigationColor, Offset(0f, size.height - bottom), Size(size.width, bottom))
            }.windowInsetsPadding(WindowInsets.safeDrawing)
            Column(if (landscape) content else content.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = back, shape = HallmarkControlShape) { Text("返回") }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        maxLines = if (landscape) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                    PlayerIcon("全屏", MediaR.drawable.exo_ic_fullscreen_enter) { setFullScreen(true) }
                }
                if (landscape) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = maxWidth >= 600.dp
                        val controlsWidth = if (wide) (maxWidth / 2.65f).coerceAtLeast(230.dp) else maxWidth * 0.45f
                        Row(Modifier.fillMaxSize()) {
                            PlaybackVideo(session, Modifier.weight(1f).fillMaxHeight())
                            if (wide) VerticalDivider()
                            WindowedControls(
                                session,
                                Modifier.width(controlsWidth).fillMaxHeight()
                                    .background(if (wide) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface)
                                    .verticalScroll(rememberScrollState()),
                                padding = if (wide) PaddingValues(24.dp) else PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                                controls = controls,
                            )
                        }
                    }
                } else {
                    InsetPlaybackVideo(session)
                    WindowedControls(session, Modifier.fillMaxWidth(), controls = controls)
                }
            }
        }
    }
    if (choosingEpisode && episodeNames.isNotEmpty()) {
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
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = episodeIndex.coerceIn(episodeNames.indices))
                LazyColumn(state = listState, modifier = Modifier.heightIn(max = 360.dp)) {
                    items(episodeNames.size) { index ->
                        val current = index == episodeIndex
                        TextButton(
                            modifier = Modifier.fillMaxWidth(), onClick = {
                                choosingEpisode = false
                                if (!current) switchEpisode(index)
                            },
                            shape = HallmarkControlShape,
                        ) {
                            Text(episodeNames[index] + if (current) " · 当前" else "", Modifier.weight(1f))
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
    controls: @Composable () -> Unit,
) {
    Column(modifier.padding(padding)) {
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

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun InsetPlaybackVideo(session: PlaybackSession) {
    val surface = MaterialTheme.colorScheme.surface
    // The Media3 SurfaceView composites separately, so paint the rounded corners above it.
    PlaybackVideo(
        session,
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
private fun PlaybackVideo(session: PlaybackSession, modifier: Modifier, background: Color = HallmarkTheatre, gestures: Boolean = true) {
    Box(modifier) {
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
            modifier = Modifier.matchParentSize(),
        )
        if (gestures) VideoGestures(session, Modifier.matchParentSize()) {}
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlaybackControls(
    session: PlaybackSession, count: Int, index: Int, onEpisode: (Int) -> Unit,
    onChoose: () -> Unit, onScrub: (Boolean) -> Unit,
) {
    var drag by remember(session) { mutableStateOf<Float?>(null) }
    val duration = session.durationMs
    val fraction = drag ?: if (duration > 0) (session.positionMs.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
    DisposableEffect(session) { onDispose { onScrub(false) } }
    if (duration > 0) LinearProgressIndicator(
        progress = { (session.buffered.toFloat() / duration).coerceIn(0f,1f) },
        modifier = Modifier.fillMaxWidth().height(3.dp).semantics { contentDescription = "已缓冲" },
        color = MaterialTheme.colorScheme.primary.copy(alpha = .55f))
    Slider(
        value = fraction,
        enabled = session.canSeek && duration > 0 && session.failure == null,
        onValueChange = { drag = it; onScrub(true) },
        onValueChangeFinished = {
            drag?.let { session.seekTo((duration * it.toDouble()).toLong()) }
            drag = null
            onScrub(false)
        },
        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "播放进度" },
    )
    Text(clockText(drag?.let { (duration * it.toDouble()).toLong() } ?: session.positionMs) +
        " / " + if (duration > 0) clockText(duration) else "--:--",
        style = MaterialTheme.typography.labelMedium)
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
            TextButton(onClick = onChoose, shape = HallmarkControlShape) { Text("选集") }
        }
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
