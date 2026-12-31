package dev.libretv.android

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.room.Room
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    var inPip by mutableStateOf(false)
        private set

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    private val catalog: CatalogState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        inPip = isInPictureInPictureMode
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        setContent {
            HallmarkTheme {
                Box(Modifier.fillMaxSize()) {
                    CatalogScreen(catalog)
                    if (catalog.player == null) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .windowInsetsBottomHeight(WindowInsets.navigationBars)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun EnvironmentScreen(onBack: () -> Unit) {
    val landscape = isLandscapeLayout()
    val context = LocalContext.current.applicationContext
    val pending = stringResource(R.string.pending)
    var databaseResult by remember { mutableStateOf(pending) }
    var playerResult by remember { mutableStateOf(pending) }

    LaunchedEffect(context) {
        databaseResult = checkResult(context, R.string.database_ok) {
            withContext(Dispatchers.IO) { checkRoom(context) }
        }
        playerResult = checkResult(context, R.string.player_ok) { checkPlayback(context) }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = if (landscape) 0.dp else 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(if (landscape) LandscapeHeaderContentGap else 12.dp),
            ) {
                if (landscape) {
                    Column {
                        CompactLandscapeHeader {
                            CompactHeaderAction("返回设置", onClick = onBack)
                            CompactHeaderTitle(stringResource(R.string.stage_title), Modifier.weight(1f))
                        }
                        HorizontalDivider()
                    }
                } else {
                    TextButton(onClick = onBack, shape = HallmarkControlShape) { Text("返回设置") }
                    HorizontalDivider()
                    Text(stringResource(R.string.app_name), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.stage_title), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.database_title), style = MaterialTheme.typography.titleMedium)
                    Text(databaseResult, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.player_title), style = MaterialTheme.typography.titleMedium)
                    Text(playerResult, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private suspend fun checkResult(context: Context, successMessage: Int, check: suspend () -> Unit): String {
    return try {
        check()
        context.getString(successMessage)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        context.getString(R.string.check_failed, failure.javaClass.simpleName)
    }
}

private fun checkRoom(context: Context) {
    val database = Room.inMemoryDatabaseBuilder(context, ProbeDatabase::class.java).build()
    try {
        val record = ProbeRecord(id = 1, value = "libretv-room-probe")
        val records = database.records()
        records.insert(record)
        check(records.read(record.id) == record)
    } finally {
        database.close()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun checkPlayback(context: Context) {
    val player = ExoPlayer.Builder(context).build()
    try {
        val item = MediaItem.Builder()
            .setMediaId("hls-probe")
            .setUri("https://example.invalid/stage-zero.m3u8")
            .build()
        val source = HlsMediaSource.Factory(DefaultDataSource.Factory(context)).createMediaSource(item)
        // Stage zero checks initialization only. Preparing this item would start a network request.
        player.setMediaSource(source)
        check(player.mediaItemCount == 1 && player.currentMediaItem?.mediaId == item.mediaId)
    } finally {
        player.release()
    }
}
