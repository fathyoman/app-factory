package com.builder.htmlapp.engine

/**
 * The sampling chain the native loop runs, in the order llama.cpp applies it: penalties, then the
 * truncations, then the temperature, then the draw.
 *
 * This type lives next to the engine, not next to the brain, because it is the engine's own contract:
 * it is exactly what LlamaEngine.generate hands to the C loop. The brain's GenParams maps onto it.
 *
 * Defaults are greedy on purpose. A caller that asks for nothing gets exactly the loop this app had
 * before the chain existed, so nothing changes by accident.
 */
data class SamplingParams(
    /** 0 = greedy. Above 0 the logits are divided by it before the draw. */
    val temperature: Float = 0f,
    /** Nucleus cutoff, applied after top_k. 1.0 = off. */
    val topP: Float = 1f,
    /** Keep the k best candidates. 0 = off, 1 = greedy. */
    val topK: Int = 0,
    /** Repetition penalty over the last [repeatLastN] tokens. 1.0 = off. */
    val repeatPenalty: Float = 1f,
    /** How many tokens back the repetition penalty looks. 0 = off. */
    val repeatLastN: Int = 0,
    /** Seed of the draw. Only matters when [greedy] is false. */
    val seed: Int = 42,
    /**
     * Sequences that end the turn. Each one is handed to the native loop, which stops on it: a stop
     * that is a single token is enforced on the token id before it is written, and a longer one is
     * matched on the text as it arrives.
     */
    val stop: List<String> = emptyList()
) {
    /**
     * True when the chain reduces to the argmax: temperature 0, or top_k 1 with no nucleus cut.
     * The native loop builds the greedy sampler in that case, which is the loop this app had before.
     */
    val greedy: Boolean get() = temperature <= 0f || (topK == 1 && topP >= 1f)

    /** The same chain with a different seed. The repetition retry uses it to ask again. */
    fun withSeed(other: Int): SamplingParams = copy(seed = other)

    companion object {
        /** Exactly the old loop: no chain, argmax. */
        val GREEDY = SamplingParams()
    }
}
