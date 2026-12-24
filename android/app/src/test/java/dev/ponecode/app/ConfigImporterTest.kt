package dev.ponecode.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigImporterTest {
    @Test
    fun readsStringModelAndDefaultAgent() {
        val imported = ConfigImporter.parse("""{"model":"openai/gpt-4o-mini","default_agent":"plan"}""")
        assertEquals("openai/gpt-4o-mini", imported.model)
        assertEquals("plan", imported.agent)
    }

    @Test
    fun readsConfigObjectModelWithVariant() {
        val imported = ConfigImporter.parse(
            """{"model":{"providerID":"anthropic","model":"claude-sonnet-4-5","variant":"high"}}""",
        )
        assertEquals("anthropic/claude-sonnet-4-5#high", imported.model)
        assertNull(imported.agent)
    }

    @Test
    fun readsWireShapeModelObject() {
        val imported = ConfigImporter.parse("""{"model":{"providerID":"openai","id":"gpt-5"}}""")
        assertEquals("openai/gpt-5", imported.model)
    }

    @Test
    fun acceptsJsoncCommentsAndTrailingCommas() {
        val text = """
            {
              // baris komentar
              "model": "google/gemini-2.5-pro", /* komentar blok */
              "agents": {
                "reviewer": {
                  "description": "https://example.com/to/*keep*/",
                },
              },
              "default_agent": "build",
            }
        """.trimIndent()
        val imported = ConfigImporter.parse(text)
        assertEquals("google/gemini-2.5-pro", imported.model)
        assertEquals("build", imported.agent)
        assertEquals("https://example.com/to/*keep*/", imported.info.getJSONObject("agents").getJSONObject("reviewer").getString("description"))
        assertFalse(imported.normalized.contains("komentar"))
    }

    @Test
    fun stripsByteOrderMark() {
        val imported = ConfigImporter.parse("\uFEFF{\"default_agent\":\"plan\"}")
        assertEquals("plan", imported.agent)
    }

    @Test
    fun acceptsEmptyObject() {
        val imported = ConfigImporter.parse("{}")
        assertNull(imported.model)
        assertNull(imported.agent)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsArrayRoot() {
        ConfigImporter.parse("[]")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBrokenJson() {
        ConfigImporter.parse("{\"model\":")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnterminatedComment() {
        ConfigImporter.parse("{ /* tidak ditutup \"model\": \"openai/gpt-5\" }")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedModelString() {
        ConfigImporter.parse("""{"model":"gpt-5"}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsModelObjectWithoutModelId() {
        ConfigImporter.parse("""{"model":{"providerID":"openai"}}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonStringDefaultAgent() {
        ConfigImporter.parse("""{"default_agent":7}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSlashInProviderID() {
        ConfigImporter.parse("""{"model":{"providerID":"open/ai","model":"gpt-5"}}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHashInModelID() {
        ConfigImporter.parse("""{"model":{"providerID":"openai","model":"gpt#5"}}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyVariant() {
        ConfigImporter.parse("""{"model":{"providerID":"openai","model":"gpt-5","variant":" "}}""")
    }
}
