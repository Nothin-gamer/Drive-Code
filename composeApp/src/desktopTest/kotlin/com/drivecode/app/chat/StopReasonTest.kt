package com.drivecode.app.chat

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StopReasonTest {

    @Test
    fun outputLimitsAreRecognized() {
        assertTrue(stopReasonHitLimit("length"))
        assertTrue(stopReasonHitLimit("max_tokens"))
        assertTrue(stopReasonHitLimit("MAX_TOKENS"))
        assertTrue(stopReasonHitLimit("max_output_tokens"))
        assertTrue(stopReasonHitLimit("Length"))
    }

    @Test
    fun normalStopsAreNot() {
        assertFalse(stopReasonHitLimit(null))
        assertFalse(stopReasonHitLimit(""))
        assertFalse(stopReasonHitLimit("stop"))
        assertFalse(stopReasonHitLimit("end_turn"))
        assertFalse(stopReasonHitLimit("tool_use"))
        assertFalse(stopReasonHitLimit("STOP"))
    }
}
