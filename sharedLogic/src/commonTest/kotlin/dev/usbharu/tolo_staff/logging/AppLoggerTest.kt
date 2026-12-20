package dev.usbharu.tolo_staff.logging

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppLoggerTest {
    @Test
    fun `does not evaluate inline message lambdas below minimum level`() {
        val logger = AppLogger.withTag("test")
        val previous = AppLogger.minLevel
        AppLogger.minLevel = LogLevel.INFO
        try {
            var traceEvaluated = false
            var debugEvaluated = false

            logger.trace {
                traceEvaluated = true
                "trace"
            }
            logger.debug {
                debugEvaluated = true
                "debug"
            }

            assertFalse(traceEvaluated)
            assertFalse(debugEvaluated)
        } finally {
            AppLogger.minLevel = previous
        }
    }

    @Test
    fun `evaluates inline message lambdas at or above minimum level`() {
        val logger = AppLogger.withTag("test")
        val previous = AppLogger.minLevel
        AppLogger.minLevel = LogLevel.DEBUG
        try {
            var debugEvaluated = false
            logger.debug {
                debugEvaluated = true
                "debug"
            }
            assertTrue(debugEvaluated)
        } finally {
            AppLogger.minLevel = previous
        }
    }
}
