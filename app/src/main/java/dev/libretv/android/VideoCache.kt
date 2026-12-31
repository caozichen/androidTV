package dev.libretv.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.*
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.TreeSet

internal const val MIB = 1048576L
internal fun Context.playbackPreferences() = getSharedPreferences("play", Context.MODE_PRIVATE)

internal fun bufferSeconds(prefetch: Boolean, wifi: Boolean, allowMobile: Boolean) =
    if (prefetch && (wifi || allowMobile)) 120 else 15

// Use one loader for playback and read-ahead so they share the selected rendition,
// byte ranges and cancellation. Bound memory independently of the time target.
@androidx.annotation.OptIn(UnstableApi::class)
internal class ReadAhead(val seconds: () -> Int) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE), 15000, 120000,
    1500, 3000, 48 * 1024 * 1024, false, 0, false
) {
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        parameters.bufferedDurationUs < seconds() * 1_000_000L && super.shouldContinueLoading(parameters)
}

internal fun Context.wifiActive(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java)
    return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
}

@androidx.annotation.OptIn(UnstableApi::class)
private class SizeLimit : CacheEvictor {
    var limit = 512 * MIB
    private val lru = TreeSet(compareBy<CacheSpan>({ it.lastTouchTimestamp }, { it.key }, { it.position }))
    private var size = 0L
    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) =
        trim(cache, length.coerceAtLeast(0))
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (lru.add(span)) size += span.length
        trim(cache)
    }
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (lru.remove(span)) size -= span.length
    }
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }
    fun trim(cache: Cache, extra: Long = 0) {
        while (size + extra > limit && lru.isNotEmpty()) cache.removeSpan(lru.first())
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal object VideoCache {
    private val eviction = SizeLimit()
    private var instance: SimpleCache? = null
    @Synchronized private fun open(context: Context): SimpleCache {
        val app = context.applicationContext
        return instance ?: run {
            eviction.limit = app.playbackPreferences().getInt("limit", 512) * MIB
            SimpleCache(File(app.cacheDir, "episodes"), eviction, StandaloneDatabaseProvider(app))
                .also { instance = it }
        }
    }

    suspend fun manage(context: Context, clear: Boolean = false): Long = withContext(Dispatchers.IO) {
        runCatching {
            val cache = open(context)
            synchronized(cache) {
                cache.checkInitialization()
                eviction.limit = context.playbackPreferences().getInt("limit", 512) * MIB
                if (clear) cache.keys.toList().forEach(cache::removeResource)
                eviction.trim(cache)
                cache.cacheSpace
            }
        }.getOrDefault(-1L)
    }

    suspend fun media(context: Context, upstream: DataSource.Factory, item: MediaItem,
                      mime: String?, enabled: Boolean): MediaSource = withContext(Dispatchers.IO) {
        val cached = if (!enabled) upstream else runCatching {
            val cache = open(context)
            cache.checkInitialization()
            CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }.getOrDefault(upstream)
        // Never persist rotating playlists or encryption keys.
        if (mime == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(HlsDataSourceFactory { type ->
                (if (type == C.DATA_TYPE_MEDIA) cached else upstream).createDataSource()
            }).createMediaSource(item)
        } else DefaultMediaSourceFactory(cached).createMediaSource(item)
    }
}
