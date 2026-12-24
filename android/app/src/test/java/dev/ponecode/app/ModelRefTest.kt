package dev.ponecode.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelRefTest {
    @Test
    fun parsesProviderAndModel() {
        val parsed = ModelRef.parse("anthropic/claude-sonnet-4-5")
        assertEquals("anthropic", parsed.providerID)
        assertEquals("claude-sonnet-4-5", parsed.id)
        assertNull(parsed.variant)
    }

    @Test
    fun keepsSlashesInsideModelIdAndReadsVariant() {
        val parsed = ModelRef.parse("openrouter/anthropic/claude-3.5#fast")
        assertEquals("openrouter", parsed.providerID)
        assertEquals("anthropic/claude-3.5", parsed.id)
        assertEquals("fast", parsed.variant)
    }

    @Test
    fun roundTripsWireReference() {
        assertEquals("openai/gpt-5#high", ModelRef.parse("openai/gpt-5#high").wireRef)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingSlash() {
        ModelRef.parse("gpt-5")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyProvider() {
        ModelRef.parse("/gpt-5")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyModel() {
        ModelRef.parse("openai/")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyVariant() {
        ModelRef.parse("openai/gpt-5#")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSecondHashInVariant() {
        ModelRef.parse("openai/gpt-5#a#b")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHashInProvider() {
        ModelRef.parse("open#ai/gpt-5")
    }
}
