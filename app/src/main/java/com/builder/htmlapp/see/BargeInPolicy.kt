package com.builder.htmlapp.see

/** Conservative barge-in gate: only local interruption commands survive during TTS. */
object BargeInPolicy {
    const val MIN_CONFIDENCE = 0.78f

    fun accepts(confidence: Float, command: ImmediateVoiceCommands.Command): Boolean {
        if (!confidence.isFinite() || confidence < MIN_CONFIDENCE) return false
        return command.kind == ImmediateVoiceCommands.Kind.STOP ||
            command.kind == ImmediateVoiceCommands.Kind.WAIT ||
            command.kind == ImmediateVoiceCommands.Kind.SILENCE
    }
}
