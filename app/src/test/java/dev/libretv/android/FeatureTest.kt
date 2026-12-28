package dev.libretv.android

import org.junit.Assert.*
import org.junit.Test

class FeatureTest {
    @Test fun smallCacheIsVisible() {
        assertEquals("0 B", displaySpace(0))
        assertEquals("719 KiB", displaySpace(719 * 1024L))
        assertEquals("2 MiB", displaySpace(2 * MIB))
    }
    @Test fun sourceStateRestoredWithoutEnablingRestrictedRows() {
        val first = StoredSource("1","A","https://a.example/",null,false,false)
        val second = StoredSource("2","B","https://b.example/",null,true,true)
        val data = parseSourceList(encodeSources(listOf(first,second)), emptySet())
        assertEquals(listOf(false,false), data.additions.map { it.enabled })
    }
    @Test fun networkPolicyKeepsNormalBuffer() {
        assertEquals(15, bufferSeconds(false,true,true))
        assertEquals(15, bufferSeconds(true,false,false))
        assertEquals(120, bufferSeconds(true,false,true))
        assertEquals(120, bufferSeconds(true,true,false))
    }
    @Test fun autoplayStopsAtLastAndOnControlSample() {
        assertEquals(1, nextIndex(0,2,true))
        assertNull(nextIndex(1,2,true))
        assertNull(nextIndex(-1,0,true))
        assertNull(nextIndex(0,2,false))
    }
    @Test fun skipIntervalsNeverConsumeShortEpisode() {
        assertNull(skipTarget(0,20000,10,10))
        assertNull(skipTarget(0,0,10,10))
        assertEquals(10000L, skipTarget(500,60000,10,5))
        assertNull(skipTarget(10000,60000,10,5))
        assertEquals(60000L, skipTarget(55000,60000,10,5))
        assertNull(skipTarget(60000,60000,10,5))
    }
    @Test fun dedupAndLimitSearchHistory() {
        val terms = recentTerms(listOf("a","b","c"), "B")
        assertEquals(listOf("B","a","c"), terms)
        assertEquals(12,recentTerms(List(20) { it.toString() },"new").size)
    }
    private fun entry(id: String, year: String, hits: Long) =
        FilmHit(CmsSource(id,"https://$id.example"), Film(id,"样片",year,popularity=hits))
    @Test fun aggregateWithoutMergingRemakesOrUnknownYears() {
        val list = listOf(entry("a","2020",3), entry("b","2020",90), entry("c","2025",12),
            entry("d","",0), entry("e","",0))
        assertEquals(listOf(2,1,1,1),groupedFilms(list).map { it.size })
        assertEquals("b",rankedFeed(list,true).first().film.id)
        assertEquals("c",rankedFeed(list,false).first().film.id)
    }
    @Test fun parseMetadataAndBlockUnsafePosters() {
        val json = """{"list":[{"vod_id":1,"vod_name":"测试","vod_pic":"http://x.example/1","vod_hits":"52","vod_remarks":"高清"}]}"""
        val film = parseFilms(json).single()
        assertTrue(film.poster.isEmpty())
        assertEquals(52L,film.popularity)
        assertEquals("高清",film.quality)
        assertNull(secureUrl("https://user:pass@example.org"))
    }
    @Test fun htmlOnlyAcceptsDirectHttpsAndDoesNotInventIdentity() {
        val page = """<a href="http://bad.example/1.mp4">x</a><video src="https://one.example/movie.mp4"></video>
            <input value="https://two.example/video.m3u8?a=1&amp;b=2">
            <input value="https://two.example/video.m3u8?a=1&amp;b=2">"""
        val result = htmlDetail(page)
        assertNull(result.film)
        assertEquals(listOf("https://one.example/movie.mp4","https://two.example/video.m3u8?a=1&b=2"),
            result.lines.single().episodes.map { it.url })
        assertTrue(htmlDetail("<a href='https://x.example/a.html'>").lines.isEmpty())
    }
    @Test fun exportRoundTripPreservesDetailAndFilterFlag() {
        val row = StoredSource("id","测试","https://a.example/","https://a.example/detail",true,false)
        val exported = encodeSources(listOf(row))
        assertEquals(SourceCandidate(row.name,row.url,row.detail,true),parseSourceList(exported, emptySet()).additions.single())
        assertTrue(parseSourceList(exported,setOf(row.url)).additions.isEmpty())
    }
}
