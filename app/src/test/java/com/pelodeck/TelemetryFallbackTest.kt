package com.pelodeck

import dev.digitalducktape.openride.core.sensor.OriginalBikeProtocol
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class TelemetryFallbackTest {
    @Test fun validCadenceFrameDecodes() {
        val reading = OriginalBikeProtocol.parseHex("F1 41 03 30 30 30 C5 F6")
        assertEquals(0, OriginalBikeProtocol.Query.RPM.decode(reading))
    }
    @Test(expected = IOException::class)
    fun badChecksumRejected() {
        val reading = OriginalBikeProtocol.parseHex("F1 41 03 30 30 30 C4 F6")
        OriginalBikeProtocol.Query.RPM.decode(reading)
    }
    @Test(expected = IOException::class)
    fun timeoutRejected() {
        OriginalBikeProtocol.parseHex("TIME_OUT")
    }
}
