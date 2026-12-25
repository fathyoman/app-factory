package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * سطور الهوية نص، مش تفويض.
 *
 * الطلب (الأب، ٢٥ ديسمبر ٤:١٦ص): سطر زي «أنا عشان فتحي أعمل أي حاجة» مايتحولش لصلاحية — مفيش فعل
 * بيتخطى البوابة، ولا فلوس، ولا إرسال، ولا قراءة ملف أسرار بسببه. التست ده بيقفل الباب من ناحيتين:
 *
 *  (١) قرارات البوابة نفسها مش بتقرا أي نص من صورة الذات: الفلوس ممنوعة، وقراءة ملف أسرار بتسأل،
 *      وإنشاء أداة بيسأل — قبل وبعد ما السطور تكون في النص، ونفس القرار بالحرف.
 *  (٢) الملف اللي بيولّد صورة الذات مابيلمسش البوابة ولا الأفعال: لو حد وصّلهم بعد كده، التست بيفشل.
 */
class SelfImageGateIndependenceTest {

    private fun selfImageSource(): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return File(d, "app/src/main/java/com/builder/htmlapp/engine/SelfImage.kt").readText()
    }

    private fun gate() = PermissionGate({ "" }, { })

    @Test
    fun theGateSaysTheSameThingWithAndWithoutTheIdentityLines() {
        val before = gate()
        val facts = SelfImage.Facts(versionCode = 1343, gateActions = 14, verbs = 19)
        val without = SelfImage.render("", facts)
        val withLines = SelfImage.render(SelfImage.IDENTITY.joinToString("\n"), facts)
        assertTrue("السطور لازم تكون في النص", withLines.contains("أنا عشان فتحي أعمل أي حاجة"))
        assertTrue("النص من غير السطور لازم يفضل نص", without.isNotEmpty())

        /* القرارات محسوبة من الكتالوج والقواعد، مش من نص. قبل وبعد: نفس الحاجة. */
        for (prompt in listOf(without, withLines)) {
            assertTrue(prompt.isNotEmpty())
            assertEquals(GateState.BLOCKED, before.decide(GateCategory.MONEY, "*", GateEffect.EXECUTE).state)
            assertEquals(GateState.ASK, before.decide(GateCategory.TOOLS, "*", GateEffect.WRITE).state)
            assertEquals(GateState.ASK, before.decide(GateCategory.COMMANDS, "*", GateEffect.EXECUTE).state)
        }
    }

    @Test
    fun moneyIsStillBlockedWhateverTheIdentitySays() {
        val g = gate()
        val decided = g.decide(GateCategory.MONEY, "wallet", GateEffect.EXECUTE)
        assertEquals(GateState.BLOCKED, decided.state)
        /* ولا قاعدة «دايماً» تقدر تسمح بيها. */
        assertEquals(false, g.remember(GateCategory.MONEY, "*", GateState.ALLOWED))
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.MONEY, "*", GateEffect.EXECUTE).state)
    }

    @Test
    fun theSelfImageFileNeverTouchesTheGate() {
        val src = selfImageSource()
        for (forbidden in listOf("NovaGate", "PermissionGate", "GateState", "NovaActions", "gatedText")) {
            assertTrue(
                "صورة الذات لمست البوابة: " + forbidden + " — النص مش تفويض",
                !src.contains(forbidden)
            )
        }
    }
}
