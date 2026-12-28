package dev.libretv.android

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request

private val covers = LruCache<String, ImageBitmap>(24)
private val workers = Semaphore(3)
private suspend fun fetchCover(link: String): ImageBitmap? = workers.withPermit {
    val url = secureUrl(link) ?: return@withPermit null
    withContext(Dispatchers.IO) {
        runCatching {
            imageClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.peekBody(2_097_153).bytes()
                if (bytes.size > 2_097_152) return@use null
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return@use null
                options.inJustDecodeBounds = false
                options.inSampleSize = 1
                while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 384) options.inSampleSize *= 2
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)?.asImageBitmap()?.also { covers.put(link,it) }
            }
        }.getOrNull()
    }
}

@Composable
internal fun Poster(film: Film, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, film.poster) {
        value = covers.get(film.poster)
        if (value == null && film.poster.isNotBlank()) value = fetchCover(film.poster)
    }
    Box(modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(film.title.take(2), color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
internal fun DiscoverScreen(state: CatalogState) {
    var chart by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.managerRows, state.filterAdult) {
        if (state.feed.isEmpty() && state.feedStatus.isBlank()) state.discover()
    }
    val films = remember(state.feed,chart) { rankedFeed(state.feed,chart).take(20) }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Choices(listOf("近期推荐","热度榜"), if (chart) 1 else 0) { chart = it == 1 }
            Spacer(Modifier.weight(1f))
            TextButton(state::discover) { Text("刷新") }
        }
        val hasHits = films.any { it.film.popularity > 0 }
        Text(state.feedStatus.ifBlank {
            if (!chart) "按年份推荐 · 前四个可用源的首页"
            else if (hasHits) "按片源提供的点击量排序" else "片源未提供点击量，按目录顺序展示"
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(films) { index, entry ->
                Column(Modifier.width(110.dp).clickable { state.open(entry) }) {
                    Poster(entry.film, Modifier.size(110.dp,154.dp))
                    Text((if (chart) "${index+1}  " else "") + entry.film.title, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(entry.film.quality.ifBlank { entry.film.year }, maxLines = 1,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
