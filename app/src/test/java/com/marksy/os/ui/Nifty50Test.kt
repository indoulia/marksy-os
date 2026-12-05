package com.marksy.os.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Nifty50Test {
    @Test
    fun theIndexHasFiftyUniqueConstituents() {
        assertEquals(50, Nifty50.SYMBOLS.size)
        assertEquals(50, Nifty50.SYMBOLS.toSet().size)
    }

    @Test
    fun tataMotorsTradesAsTmpvAfterTheDemerger() {
        // TATAMOTORS is gone from Upstox's master; its name alias would resolve to TMCV, the commercial-vehicle company.
        assertTrue("TMPV" in Nifty50.SYMBOLS)
        assertFalse("TATAMOTORS" in Nifty50.SYMBOLS)
        assertFalse("HEROMOTOCO" in Nifty50.SYMBOLS)
    }

    @Test
    fun theBuiltInFallbackHasBseInAndWiproOut() {
        assertTrue("BSE" in Nifty50.SYMBOLS)
        assertFalse("WIPRO" in Nifty50.SYMBOLS)
    }
}
