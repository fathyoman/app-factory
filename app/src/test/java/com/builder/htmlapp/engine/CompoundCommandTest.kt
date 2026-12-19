package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Two commands in one breath are split and run by the rules, and nothing else is: a sentence with a
 * و inside it stays a sentence and goes to the model as before.
 */
class CompoundCommandTest {

    private fun known(vararg cmds: String): (String) -> Boolean {
        val set = cmds.toSet()
        return { it in set }
    }

    @Test
    fun twoCommandsJoinedByWawAreTwoParts() {
        assertEquals(
            listOf("افتح يوتيوب", "الكاميرا"),
            CompoundCommand.split("افتح يوتيوب والكاميرا")
        )
    }

    @Test
    fun theLongerJoiningWordsWorkToo() {
        assertEquals(
            listOf("افتح يوتيوب", "شغل الكشاف", "اقفل الصوت"),
            CompoundCommand.split("افتح يوتيوب ثم شغل الكشاف وبعدين اقفل الصوت")
        )
    }

    @Test
    fun aWawInsideAWordIsNotAJoiner() {
        // «واحد» و«واضح» مش حرف عطف.
        assertEquals(listOf("افتح واحد واضح"), CompoundCommand.split("افتح واحد واضح"))
    }

    @Test
    fun aCompoundIsOnlyCompoundWhenEveryPartIsACommand() {
        val text = "افتح يوتيوب والكاميرا"
        assertEquals(
            listOf("افتح يوتيوب", "الكاميرا"),
            CompoundCommand.parts(text, known("افتح يوتيوب", "الكاميرا"))
        )
        // جزء مش أمر: الجملة كلها بتروح للموديل زي الأول.
        assertEquals(listOf(text), CompoundCommand.parts(text, known("افتح يوتيوب")))
    }

    @Test
    fun aSingleCommandIsASinglePart() {
        assertEquals(listOf("افتح يوتيوب"), CompoundCommand.parts("افتح يوتيوب", known("افتح يوتيوب")))
    }

    @Test
    fun anEmptyRequestIsOneEmptyPart() {
        assertEquals(listOf(""), CompoundCommand.parts("   ", known()))
    }
}
