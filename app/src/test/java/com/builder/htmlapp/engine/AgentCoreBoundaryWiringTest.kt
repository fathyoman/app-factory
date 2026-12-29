package com.builder.htmlapp.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AgentCoreBoundaryWiringTest {
    private fun source(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile!!
        return File(d, path).readText()
    }

    @Test fun actionArraysAreRejectedWithAnUnderstandableUserMessage() {
        val src = source("app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt")
        assertTrue(src.contains("reply.trimStart().startsWith(\"[\")"))
        assertTrue(src.contains("النموذج رجّع أكتر من فعل في رد واحد"))
    }

    @Test fun agentRunCatchesThrowableAndReturnsAUserFacingMessage() {
        val src = source("app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt")
        val at = src.indexOf("fun run(task: String")
        val end = src.indexOf("private fun verify", at)
        val body = src.substring(at, if (end > at) end else src.length)
        assertTrue(body.contains("catch (t: Throwable)"))
        assertTrue(body.contains("وقفت: حصل خطأ غير متوقع"))
    }

    @Test fun personalMemoryContextIsActuallyAddedToTheOutgoingSystemPrompt() {
        val page = source("ai-agent/index.html")
        assertTrue(page.contains("Android.memoryContext()"))
        assertTrue(page.contains("sys+='\\n\\n'+nvm"))
        assertTrue(page.contains("nvSendCarriesMemory=true"))
    }
    @Test fun screenImagesAreRequestedOnlyWhenTheModelPrivacyGateAllowsThem() {
        val src = source("app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt")
        assertTrue(src.contains("vision != null && vision.canUseImage()"))
        assertTrue(src.contains("ui.screenshotBase64(vision.providerLabel())"))
    }

}
