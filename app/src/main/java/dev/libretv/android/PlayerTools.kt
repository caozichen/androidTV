package dev.libretv.android

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.media.AudioManager
import android.util.Rational
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LONG_PRESS_SPEED = 2
private val cacheLimitPresets = listOf(0, 256, 512, 1024, 2048)

internal fun nextIndex(current: Int, count: Int, auto: Boolean): Int? =
    (current + 1).takeIf { auto && current >= 0 && it < count }

internal fun skipTarget(position: Long, duration: Long, intro: Int, outro: Int): Long? {
    if (duration <= (intro + outro) * 1000L || position >= duration) return null
    return when {
        position < intro * 1000L -> intro * 1000L
        position >= duration - outro * 1000L -> duration
        else -> null
    }
}

internal fun displaySpace(bytes: Long) = when {
    bytes == 0L -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < MIB -> "${bytes / 1024} KiB"
    else -> "${bytes / MIB} MiB"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Choices(labels: List<String>, active: Int, select: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, name ->
            FilterChip(selected = i == active, onClick = { select(i) }, label = { Text(name) })
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun PlayerTools(s: PlaybackSession, series: String?, close: () -> Unit) {
    val activity = checkNotNull(LocalActivity.current)
    val prefs = s.prefs
    var tab by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    fun save(key: String, value: Int) = prefs.edit().putInt(key, value).apply()
    AlertDialog(onDismissRequest = close, title = {
        Choices(listOf("播放", "音画", "缓存"), tab) { tab = it }
    }, text = {
        key(tab) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        Text("播放速度 · 长按画面临时 ${LONG_PRESS_SPEED}×")
                        val speeds = listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f)
                        Choices(speeds.map { "${it}×" }, speeds.indexOf(s.speed)) {
                            s.speed = speeds[it]
                            s.player?.setPlaybackSpeed(s.speed)
                            prefs.edit().putFloat("speed", s.speed).apply()
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("自动播放下一集", Modifier.weight(1f))
                            Switch(s.autoNext, { s.autoNext = it; prefs.edit().putBoolean("next", it).apply() })
                        }
                        if (series != null) {
                            Text("本剧自动跳过 · 秒", style = MaterialTheme.typography.titleSmall)
                            for ((key, label) in listOf("intro" to "片头", "outro" to "片尾")) {
                                var value by remember { mutableIntStateOf(prefs.getInt(key + series, 0)) }
                                Text("$label  $value")
                                Slider(value.toFloat(), { value = it.roundToInt() }, valueRange = 0f..180f,
                                    onValueChangeFinished = { save(key + series, value) })
                            }
                        }
                        Text("双击暂停或继续，水平滑动快进快退。左侧上下滑调亮度，右侧调媒体音量。",
                            style = MaterialTheme.typography.bodySmall)
                        if (activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                            TextButton(onClick = {
                                val ok = runCatching { activity.enterPictureInPictureMode(
                                    PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build()
                                ) }.getOrDefault(false)
                                if (ok) close() else message = "请检查系统画中画权限"
                            }) { Text("进入画中画") }
                        }
                    }
                    1 -> {
                        Text("画面比例")
                        val modes = listOf(AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                            AspectRatioFrameLayout.RESIZE_MODE_FILL)
                        Choices(listOf("原比例", "裁切", "拉伸"), modes.indexOf(s.resize)) {
                            s.resize = modes[it]
                            save("resize", s.resize)
                        }
                        for ((type, label) in listOf(C.TRACK_TYPE_VIDEO to "清晰度", C.TRACK_TYPE_AUDIO to "音轨",
                            C.TRACK_TYPE_TEXT to "字幕")) {
                            val groups = s.availableTracks.groups.filter { it.type == type }
                            Text(if (groups.isEmpty()) "$label · 片源未提供" else label,
                                Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                            val player = s.player ?: continue
                            if (groups.isEmpty()) continue
                            fun choose(override: TrackSelectionOverride?, off: Boolean = false) {
                                val options = player.trackSelectionParameters.buildUpon()
                                    .clearOverridesOfType(type).setTrackTypeDisabled(type, off)
                                if (override != null) options.setOverrideForType(override)
                                player.trackSelectionParameters = options.build()
                            }
                            Row {
                                TextButton({ choose(null) }) { Text("自动") }
                                if (type == C.TRACK_TYPE_TEXT) TextButton({ choose(null, true) }) { Text("关闭字幕") }
                            }
                            groups.forEachIndexed { n, group ->
                                repeat(group.length) { i ->
                                    val f = group.getTrackFormat(i)
                                    val description = listOfNotNull(f.label, f.language,
                                        if (f.height > 0) "${f.height}p" else null,
                                        if (f.bitrate > 0) "${f.bitrate/1000} kbps" else null)
                                        .joinToString(" · ").ifBlank { "$label ${n+1}.${i+1}" }
                                    TextButton({ choose(TrackSelectionOverride(group.mediaTrackGroup, i)) },
                                        enabled = group.isTrackSupported(i)) {
                                        Text((if (group.isTrackSelected(i)) "✓ " else "") + description)
                                    }
                                }
                            }
                        }
                    }
                    else -> PlaybackCacheSettings(onReadAheadChanged = s::refreshPolicy)
                }
                if (message.isNotEmpty()) Text(message)
            }
        }
    }, confirmButton = { TextButton(close) { Text("完成") } })
}

@Composable
internal fun PlaybackCacheSettings(onReadAheadChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(context) { context.playbackPreferences() }
    val scope = rememberCoroutineScope()
    var limit by remember { mutableIntStateOf(prefs.getInt("limit", 512)) }
    var editingLimit by remember { mutableStateOf(false) }
    var limitInput by remember { mutableStateOf("") }
    var space by remember { mutableLongStateOf(-2) }
    var clearing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var ahead by remember { mutableStateOf(prefs.getBoolean("ahead", true)) }
    var mobile by remember { mutableStateOf(prefs.getBoolean("mobile", false)) }

    LaunchedEffect(limit) { space = VideoCache.manage(context) }

    fun applyLimit(value: Int) {
        prefs.edit().putInt("limit", value).apply()
        limit = value
        editingLimit = false
    }

    Text("磁盘上限 · MiB")
    val presetIndex = cacheLimitPresets.indexOf(limit)
    val customLabel = if (presetIndex == -1) "自定义 $limit" else "自定义"
    val selectedIndex = if (editingLimit || presetIndex == -1) cacheLimitPresets.size else presetIndex
    Choices(cacheLimitPresets.map { if (it == 0) "关" else it.toString() } + customLabel, selectedIndex) { index ->
        val preset = cacheLimitPresets.getOrNull(index)
        if (preset != null) {
            applyLimit(preset)
        } else if (!editingLimit) {
            limitInput = if (presetIndex == -1) limit.toString() else ""
            editingLimit = true
        }
    }
    if (editingLimit) {
        val input = limitInput.trim()
        val value = input.takeIf { it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it > 0 }
        val invalid = input.isNotEmpty() && value == null
        OutlinedTextField(
            value = limitInput,
            onValueChange = { limitInput = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("自定义磁盘上限") },
            suffix = { Text("MiB") },
            supportingText = if (invalid) { { Text("请输入 1 到 ${Int.MAX_VALUE} 的整数") } } else null,
            singleLine = true,
            isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { value?.let(::applyLimit) }),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { editingLimit = false }) { Text("取消") }
            Button(onClick = { value?.let(::applyLimit) }, enabled = value != null) { Text("保存") }
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(when (space) {
            -2L -> "读取中"
            -1L -> "缓存不可用"
            else -> "已用 ${displaySpace(space)}"
        }, Modifier.weight(1f))
        OutlinedButton(
            onClick = { confirmClear = true },
            enabled = space >= 0 && !clearing,
            shape = HallmarkControlShape,
        ) { Text(if (clearing) "清理中" else "清理视频缓存") }
    }
    Text("提前加载")
    Choices(listOf("关闭", "仅 Wi-Fi", "所有网络"), if (!ahead) 0 else if (mobile) 2 else 1) {
        ahead = it != 0
        mobile = it == 2
        prefs.edit().putBoolean("ahead", ahead).putBoolean("mobile", mobile).apply()
        onReadAheadChanged()
    }
    Text("预加载最多约 120 秒，受码率和内存限制。关闭时仍保留正常播放缓冲。磁盘开关从下次起播生效，正在播放的内容可能重新写入。",
        style = MaterialTheme.typography.bodySmall)

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("是否清除缓存？") },
            text = { Text("这会清除所有影片的磁盘缓存。") },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    if (!confirmClear) return@TextButton
                    confirmClear = false
                    clearing = true
                    scope.launch {
                        try {
                            space = VideoCache.manage(context, clear = true)
                        } finally {
                            clearing = false
                        }
                    }
                }) { Text("确认清除", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun VideoGestures(
    s: PlaybackSession,
    modifier: Modifier,
    onRightEdgeTap: (() -> Unit)? = null,
    tap: () -> Unit,
) {
    val a = checkNotNull(LocalActivity.current)
    val single by rememberUpdatedState(tap)
    val rightEdgeTap by rememberUpdatedState(onRightEdgeTap)
    val audio = remember(a) { a.getSystemService(AudioManager::class.java) }
    val stream = AudioManager.STREAM_MUSIC
    var hint by remember(s) { mutableStateOf("") }
    var dragging by remember(s) { mutableStateOf(false) }
    LaunchedEffect(hint, dragging) { if (!dragging) { delay(900); hint = "" } }
    Box(modifier.pointerInput(s) {
        fun handleRightEdgeTap(position: Offset): Boolean {
            val action = rightEdgeTap ?: return false
            if (position.x < size.width - 72.dp.toPx()) return false
            action()
            return true
        }
        detectTapGestures(onTap = { if (!handleRightEdgeTap(it)) single() },
            onDoubleTap = { if (!handleRightEdgeTap(it)) s.togglePlay() }, onPress = {
            try { tryAwaitRelease() } finally {
                s.player?.setPlaybackSpeed(s.speed)
                dragging = false
            }
        }, onLongPress = {
            s.player?.setPlaybackSpeed(LONG_PRESS_SPEED.toFloat())
            dragging = true
            hint = "${LONG_PRESS_SPEED}× 快进"
        })
    }.pointerInput(s) {
        var left = false
        var horizontal: Boolean? = null
        var x = 0f
        var y = 0f
        var start = 0L
        var target = 0L
        var volume = 0
        var brightness = .5f
        val maxVolume = audio.getStreamMaxVolume(stream)
        detectDragGestures(onDragStart = {
            left = it.x < size.width / 2
            horizontal = null
            dragging = true
            x = 0f
            y = 0f
            start = s.positionMs
            volume = audio.getStreamVolume(stream)
            brightness = a.window.attributes.screenBrightness.takeIf { b -> b >= 0 } ?:
                (android.provider.Settings.System.getInt(a.contentResolver, "screen_brightness", 128) / 255f)
        }, onDragEnd = {
            if (horizontal == true && s.canSeek) s.seekTo(target)
            dragging = false
        }, onDragCancel = { dragging = false }) { change, delta ->
            change.consume()
            x += delta.x / size.width
            y -= delta.y / size.height
            if (horizontal == null) horizontal = abs(x) > abs(y)
            hint = when {
                horizontal == true -> {
                    target = (start + x * minOf(180000L,s.durationMs)).toLong().coerceIn(0L,s.durationMs)
                    if (s.canSeek) clockText(target) else "不可拖动"
                }
                left -> {
                    val b = (brightness + y).coerceIn(.02f,1f)
                    a.window.attributes = a.window.attributes.apply { screenBrightness = b }
                    "亮度 ${(100*b).roundToInt()}%"
                }
                else -> {
                    val v = (volume + maxVolume * y).roundToInt().coerceIn(0,maxVolume)
                    runCatching { audio.setStreamVolume(stream,v,0) }
                    "音量 ${audio.getStreamVolume(stream)} / $maxVolume"
                }
            }
        }
    }, contentAlignment = Alignment.Center) {
        if (hint.isNotBlank()) Text(hint, Modifier.background(Color.Black.copy(alpha=.65f), HallmarkControlShape)
            .padding(12.dp), color = Color.White)
    }
}
