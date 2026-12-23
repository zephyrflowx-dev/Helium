package com.helium.assistant

import com.helium.assistant.actions.ActionExecutor
import com.helium.assistant.actions.MathConverter
import com.helium.assistant.llm.ChatTurn
import com.helium.assistant.llm.LlamaBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeliumUnitTests {

    @Test
    fun mathConverter_evaluatesArithmeticAndConversions() {
        assertEquals("360", MathConverter.evaluate("15 * 24").getOrThrow())
        assertEquals("1024", MathConverter.evaluate("2 ^ 10").getOrThrow())
        assertEquals("12", MathConverter.evaluate("sqrt(144)").getOrThrow())
        assertEquals("62.14 mi", MathConverter.evaluate("100 km to miles").getOrThrow())
        assertEquals("22.22 c", MathConverter.evaluate("72 F to C").getOrThrow())
        assertEquals("177.8 cm", MathConverter.evaluate("5 ft 10 in to cm").getOrThrow())
    }

    @Test
    fun actionExecutor_enforcesStrictAllowlist() {
        assertEquals(25, ActionExecutor.ALLOWED_ACTIONS.size)
        val valid = ActionExecutor.parseActionJson("""{"action":"call","target":"Mom","say":"Calling Mom!"}""")
        assertNotNull(valid)
        assertNull(ActionExecutor.parseActionJson("""{"action":"wipe_phone","say":"Oops"}"""))
        assertNull(ActionExecutor.parseActionJson("""{"action":"call", broken json"""))
        assertNull(ActionExecutor.parseActionJson("Just a regular chat reply, sugar!"))
    }

    @Test
    fun llamaBridge_formatsNonThinkingPromptWithoutSystemPrompt() {
        val turns = listOf(
            ChatTurn("user", "Hey Helium"),
            ChatTurn("assistant", "Hey sugar!"),
            ChatTurn("user", "Call Mom")
        )
        val prompt = LlamaBridge.buildQwen35Prompt(turns, useBaseModelSystemPrompt = false)
        assertFalse(prompt.contains("<|im_start|>system"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))
        assertEquals("Hey hon!", LlamaBridge.cleanResponse("<think>\n\n</think>\nHey hon!<|im_end|>"))
    }
}
