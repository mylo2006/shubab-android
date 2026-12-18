package com.shubab.app
import org.junit.Test
import org.junit.Assert.*

class AiExitDiagnosticsTest {
    @Test fun reportDoesNotIncludePrivateMessagesOrFileNames(){
        val cause=IllegalStateException("private song path /storage/emulated/0/my-song.wav").apply{
            stackTrace=arrayOf(
                StackTraceElement("com.shubab.app.AiPanelKt","open","private-path.kt",123),
                StackTraceElement("androidx.compose.Mock","render",null,9),
                StackTraceElement("third.party.Secret","entry","hidden.kt",77)
            )
        }
        val report=AiExitDiagnostics.renderException(RuntimeException("private chat message",cause))
        assertTrue(report.startsWith("java.lang.IllegalStateException"))
        assertTrue(report.contains("com.shubab.app.AiPanelKt.open:123"))
        assertTrue(report.contains("androidx.compose.Mock.render:9"))
        assertFalse(report.contains("private"))
        assertFalse(report.contains("my-song"))
        assertFalse(report.contains("third.party"))
    }
}
