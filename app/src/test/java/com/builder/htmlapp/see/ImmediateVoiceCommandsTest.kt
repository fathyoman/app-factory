package com.builder.htmlapp.see

import org.junit.Assert.assertEquals
import org.junit.Test

class ImmediateVoiceCommandsTest {
    @Test fun stopHasPriorityAndNeedsNoModel() {
        assertEquals(ImmediateVoiceCommands.Kind.STOP, ImmediateVoiceCommands.parse("وقّف").kind)
        assertEquals(ImmediateVoiceCommands.Kind.STOP, ImmediateVoiceCommands.parse("اقفلي نوفا").kind)
    }

    @Test fun pauseResumeAndSilenceAreDistinct() {
        assertEquals(ImmediateVoiceCommands.Kind.WAIT, ImmediateVoiceCommands.parse("استني").kind)
        assertEquals(ImmediateVoiceCommands.Kind.RESUME, ImmediateVoiceCommands.parse("كمّل").kind)
        assertEquals(ImmediateVoiceCommands.Kind.SILENCE, ImmediateVoiceCommands.parse("اسكتي يا نوفا").kind)
    }

    @Test fun appAndGlobalStopAreNotConfused() {
        assertEquals(ImmediateVoiceCommands.Kind.CLOSE_APP, ImmediateVoiceCommands.parse("اقفل التطبيق").kind)
        assertEquals(ImmediateVoiceCommands.Kind.STOP_ALL, ImmediateVoiceCommands.parse("اقفل الكل").kind)
    }

    @Test fun statusAndSplitScreenAreRecognized() {
        assertEquals(ImmediateVoiceCommands.Kind.STATUS, ImmediateVoiceCommands.parse("بتعملي إيه؟").kind)
        assertEquals(ImmediateVoiceCommands.Kind.SPLIT_SCREEN, ImmediateVoiceCommands.parse("الشاشة مقسومة").kind)
    }

    @Test fun unknownSpeechIsNotGuessedAsAControl() {
        assertEquals(ImmediateVoiceCommands.Kind.NONE, ImmediateVoiceCommands.parse("افتح واتساب وابعت رسالة").kind)
        assertEquals(ImmediateVoiceCommands.Kind.NONE, ImmediateVoiceCommands.parse("").kind)
    }
}
