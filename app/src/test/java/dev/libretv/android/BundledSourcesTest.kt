package dev.libretv.android

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BundledSourcesTest {
    private fun bundledAdditions(text: String, ids: Set<String>) = presetPlan(text, ids).additions
    private val json = File("src/main/assets/bundled-sources.json").readText()
    private val all = bundledAdditions(json, emptySet())

    @Test fun freshInstallUsesValidatedUniquePresets() {
        val preview = parseSourceList(json, emptySet())
        assertTrue(preview.invalid.isEmpty() && preview.duplicates.isEmpty())
        assertEquals(39, all.map { it.id }.toSet().size)
        assertTrue(all.all { it.url.startsWith("https://") && !it.isAdult })
        assertTrue(all.all { it.enabled })
        assertEquals(preview.additions.filter { it.enabled }.map { it.url }, all.filter { it.enabled }.map { it.url })
    }

    @Test fun upgradeAddsAllNewSourcesEnabled() {
        val existing = all.take(10).map { it.id }.toSet()
        val (extra, enableIds) = presetPlan(json, existing + "custom")
        assertEquals(existing, enableIds.toSet())
        assertEquals(29, extra.size)
        assertTrue(extra.all { it.enabled && it.id !in existing })
        assertTrue(bundledAdditions(json, all.map { it.id }.toSet()).isEmpty())
    }

    @Test fun equivalentEndpointsAreNotReinserted() {
        val id = bundledAdditions("""[{"name":"用户命名","url":"${all.first().url}/"}]""", emptySet()).single().id
        assertEquals(all.first().id, id)
        assertEquals(38, bundledAdditions(json, setOf(id)).size)
    }

    @Test fun quotaIsAppliedAfterSkippingExistingEntries() {
        val existing = List(98) { "user-$it" }.toSet() + all.first().id
        assertEquals(all[1].id, bundledAdditions(json, existing).single().id)
        assertTrue(bundledAdditions(json, existing + "user-99").isEmpty())
    }
}
