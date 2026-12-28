package dev.libretv.android

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.time.TimeSource

internal fun encodeSources(rows: List<StoredSource>): String = JsonArray().apply {
    rows.forEach { row ->
        add(JsonObject().apply {
            addProperty("name", row.name)
            addProperty("url", row.url)
            row.detail?.let { addProperty("detail", it) }
            addProperty("isAdult", row.isAdult)
            addProperty("enabled", row.enabled)
        })
    }
}.toString().also { require(it.toByteArray().size <= 1048576) { "导出内容超过 1 MiB" } }

internal fun recentTerms(old: List<String>, term: String) =
    (listOf(term) + old.filterNot { it.equals(term, true) }).take(12)

internal fun groupedFilms(hits: List<FilmHit>): List<List<FilmHit>> =
    hits.groupBy { hit ->
        val normalized = normalizeCatalogTitle(hit.film.title)
        // Keep unknown years and punctuation-only titles separate.
        if (hit.film.year.isBlank() || normalized.isBlank()) hit.ref else normalized to hit.film.year
    }.values.toList()

internal fun rankedFeed(hits: List<FilmHit>, chart: Boolean): List<FilmHit> {
    val groups = groupedFilms(hits)
    val representatives = groups.map { group -> group.maxBy { it.film.popularity } }
    return if (chart) representatives.sortedByDescending { it.film.popularity }
    else representatives.sortedByDescending { it.film.year.toIntOrNull() ?: 0 }
}

internal suspend fun feedFor(source: CmsSource, filterAdult: Boolean): List<FilmHit> {
    val body = fetchCatalog(catalogUrl(source, mapOf("pg" to "1")))
    return withContext(Dispatchers.Default) {
        parseFilms(body).filterNot { filterAdult && isAdultCategory(it.category) }
            .take(40).map { FilmHit(source, it) }
    }
}

private val htmlMedia = Regex("""(?i)https://[^\s"'<>#]{1,2048}?\.(?:m3u8|mp4)(?:\?[^\s"'<>#]{0,2048})?(?=[\s"'<>#]|$)""")
internal fun htmlDetail(html: String): CatalogDetail {
    val text = html.take(1024 * 1024).replace("\\/", "/").replace("&amp;", "&")
    val entries = htmlMedia.findAll(text).map { it.value }.distinct().take(200)
        .mapIndexedNotNull { i, value -> parseEpisode(i, value) }.toList()
    // Unverified HTML never establishes a video identity for automatic resume.
    return CatalogDetail(null, if (entries.isEmpty()) emptyList() else listOf(PlayLine("网页直链", entries, false)))
}

internal fun secureUrl(value: String) = value.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.username.isEmpty() && it.password.isEmpty()
}

internal val imageClient = catalogClient.newBuilder()
    .callTimeout(6, TimeUnit.SECONDS).followRedirects(false).build()
private val measurements = Semaphore(2)
internal suspend fun mediaLatency(hit: FilmHit): Long = measurements.withPermit {
    withTimeout(12000) {
        val detail = loadCatalogDetail(hit.source, hit.film.id, hit.film.webDetail)
        val link = detail.lines.firstOrNull()?.episodes?.firstOrNull()?.url ?: error("no episode")
        val url = secureUrl(link) ?: error("no https")
        withContext(Dispatchers.IO) {
            val start = TimeSource.Monotonic.markNow()
            val request = Request.Builder().url(url).header("Range","bytes=0-1023").build()
            imageClient.newCall(request).execute().use {
                check(it.isSuccessful && it.body?.source()?.request(1) == true)
                start.elapsedNow().inWholeMilliseconds
            }
        }
    }
}
