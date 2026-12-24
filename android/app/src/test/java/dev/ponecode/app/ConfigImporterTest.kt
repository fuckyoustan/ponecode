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

    @Test
    fun readsLegacyProviderKeyForImportedModel() {
        val imported = ConfigImporter.parse(
            """{"model":"openai/gpt-5","provider":{"openai":{"options":{"apiKey":"sk-openai"}}}}""",
        )
        assertEquals("sk-openai", imported.apiKey)
        assertEquals("openai", imported.apiKeyProvider)
    }

    @Test
    fun readsNativeProviderKeyForImportedModel() {
        val imported = ConfigImporter.parse(
            """{"model":"anthropic/claude-sonnet-4-5","providers":{"anthropic":{"settings":{"apiKey":"sk-ant"}}}}""",
        )
        assertEquals("sk-ant", imported.apiKey)
        assertEquals("anthropic", imported.apiKeyProvider)
    }

    @Test
    fun prefersNativeKeyWhenBothShapesExist() {
        val imported = ConfigImporter.parse(
            """{"model":"openai/gpt-5","provider":{"openai":{"options":{"apiKey":"sk-legacy"}}},"providers":{"openai":{"settings":{"apiKey":"sk-native"}}}}""",
        )
        assertEquals("sk-native", imported.apiKey)
    }

    @Test
    fun selectsKeyMatchingImportedModelProvider() {
        val imported = ConfigImporter.parse(
            """{"model":"openai/gpt-5","provider":{"openai":{"options":{"apiKey":"sk-openai"}},"anthropic":{"options":{"apiKey":"sk-ant"}}}}""",
        )
        assertEquals("sk-openai", imported.apiKey)
        assertEquals("openai", imported.apiKeyProvider)
    }

    @Test
    fun usesOnlyProviderKeyWhenConfigHasNoModel() {
        val imported = ConfigImporter.parse(
            """{"providers":{"google":{"settings":{"apiKey":"sk-google"}}}}""",
        )
        assertEquals("sk-google", imported.apiKey)
        assertEquals("google", imported.apiKeyProvider)
    }

    @Test
    fun ignoresAmbiguousProviderKeysWhenConfigHasNoModel() {
        val imported = ConfigImporter.parse(
            """{"provider":{"openai":{"options":{"apiKey":"sk-openai"}},"anthropic":{"options":{"apiKey":"sk-ant"}}}}""",
        )
        assertNull(imported.apiKey)
        assertNull(imported.apiKeyProvider)
    }

    @Test
    fun writesLegacyProviderOptionsAndPreservesOtherFields() {
        val info = ConfigImporter.parseObject("""{"model":"openai/gpt-5","theme":"dark"}""")
        val updated = ConfigImporter.withProviderKey(info, "openai", " sk-new ")
        assertEquals(
            "sk-new",
            updated.getJSONObject("provider").getJSONObject("openai").getJSONObject("options").getString("apiKey"),
        )
        assertEquals("dark", updated.getString("theme"))
        assertFalse(info.has("provider"))
    }

    @Test
    fun writesNativeSettingsWhenFileUsesProviders() {
        val info = ConfigImporter.parseObject(
            """{"providers":{"anthropic":{"settings":{"baseURL":"https://example.test"}}}}""",
        )
        val updated = ConfigImporter.withProviderKey(info, "anthropic", "sk-ant")
        val settings = updated.getJSONObject("providers").getJSONObject("anthropic").getJSONObject("settings")
        assertEquals("sk-ant", settings.getString("apiKey"))
        assertEquals("https://example.test", settings.getString("baseURL"))
    }

    @Test
    fun createsNativeEntryWhenProvidersObjectExistsForAnotherProvider() {
        val info = ConfigImporter.parseObject(
            """{"providers":{"anthropic":{"settings":{"apiKey":"sk-ant"}}}}""",
        )
        val updated = ConfigImporter.withProviderKey(info, "openai", "sk-openai")
        assertEquals(
            "sk-openai",
            updated.getJSONObject("providers").getJSONObject("openai").getJSONObject("settings").getString("apiKey"),
        )
        assertEquals(
            "sk-ant",
            updated.getJSONObject("providers").getJSONObject("anthropic").getJSONObject("settings").getString("apiKey"),
        )
    }

    @Test
    fun updatesBothExistingShapes() {
        val info = ConfigImporter.parseObject(
            """{"provider":{"openai":{"options":{"apiKey":"old"}}},"providers":{"openai":{"settings":{"apiKey":"old"}}}}""",
        )
        val updated = ConfigImporter.withProviderKey(info, "openai", "sk-new")
        assertEquals(
            "sk-new",
            updated.getJSONObject("provider").getJSONObject("openai").getJSONObject("options").getString("apiKey"),
        )
        assertEquals(
            "sk-new",
            updated.getJSONObject("providers").getJSONObject("openai").getJSONObject("settings").getString("apiKey"),
        )
    }

    @Test
    fun clearsKeyOnlyForSelectedProvider() {
        val info = ConfigImporter.parseObject(
            """{"providers":{"openai":{"settings":{"apiKey":"sk-openai"}},"anthropic":{"settings":{"apiKey":"sk-ant"}}}}""",
        )
        val updated = ConfigImporter.withProviderKey(info, "openai", "  ")
        assertFalse(updated.getJSONObject("providers").getJSONObject("openai").getJSONObject("settings").has("apiKey"))
        assertEquals(
            "sk-ant",
            updated.getJSONObject("providers").getJSONObject("anthropic").getJSONObject("settings").getString("apiKey"),
        )
    }
}
