package dev.usbharu.tolo_staff.logging

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppLoggerJvmTest {
    @Test
    fun `gates output by minimum level on jvm`() {
        val previous = AppLogger.minLevel
        AppLogger.minLevel = LogLevel.INFO
        try {
            val output = captureStdout {
                val logger = AppLogger.withTag("Test")
                logger.trace { "trace-secret" }
                logger.debug { "debug-secret" }
                logger.log(LogLevel.DEBUG, "direct-debug-secret")
                logger.info { "info-visible" }
            }

            assertFalse(output.contains("trace-secret"))
            assertFalse(output.contains("debug-secret"))
            assertFalse(output.contains("direct-debug-secret"))
            assertTrue(output.contains("[INFO][Test] info-visible"))
        } finally {
            AppLogger.minLevel = previous
        }
    }

    @Test
    fun `includes stack traces for warn and error when debug logging is enabled`() {
        val previous = AppLogger.minLevel
        AppLogger.minLevel = LogLevel.DEBUG
        try {
            val throwableOutput = captureStdout {
                val logger = AppLogger.withTag("Test")
                logger.warn(IllegalStateException("boom")) { "warn-message" }
                logger.error(IllegalArgumentException("bad")) { "error-message" }
            }
            assertTrue(throwableOutput.contains("[WARN][Test] warn-message"))
            assertTrue(throwableOutput.contains("IllegalStateException"))
            assertTrue(throwableOutput.contains("[ERROR][Test] error-message"))
            assertTrue(throwableOutput.contains("\tat "))

            val plainOutput = captureStdout {
                AppLogger.withTag("Test").warn { "plain-warn" }
            }
            assertTrue(plainOutput.contains("[WARN][Test] plain-warn"))
            assertTrue(plainOutput.contains("\tat "))
        } finally {
            AppLogger.minLevel = previous
        }
    }

    @Test
    fun `omits stack traces for warn and error unless debug logging is enabled`() {
        val previous = AppLogger.minLevel
        AppLogger.minLevel = LogLevel.INFO
        try {
            val output = captureStdout {
                val logger = AppLogger.withTag("Test")
                logger.warn(IllegalStateException("boom")) { "warn-message" }
                logger.error(IllegalStateException("boom")) { "error-message" }
                logger.warn { "plain-warn" }
            }
            assertTrue(output.contains("[WARN][Test] warn-message cause=IllegalStateException:boom"))
            assertTrue(output.contains("[ERROR][Test] error-message cause=IllegalStateException:boom"))
            assertFalse(output.contains("\tat "))
        } finally {
            AppLogger.minLevel = previous
        }
    }

    private fun captureStdout(block: () -> Unit): String {
        val original = System.out
        val buffer = ByteArrayOutputStream()
        System.setOut(PrintStream(buffer, true, Charsets.UTF_8.name()))
        try {
            block()
        } finally {
            System.out.flush()
            System.setOut(original)
        }
        return buffer.toString(Charsets.UTF_8.name())
    }
}
