package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * One model, two reservations: the fault of 23 December.
 *
 * The manager reserves the heavy-model slot for the model it is about to load, and the llama.cpp
 * engine it creates reserves the same slot again under a name of its own ("llama-jni"). The second
 * reservation is refused by the first, so the offline brain answered every question with
 *
 *     فيه موديل تقيل شغال على الموبايل دلوقتي (دماغ نوفا)
 *
 * three attempts, three refusals. The engine below reserves exactly like JniLlamaEngine does
 * (JniLlamaEngine.kt:79-80), which is what makes this a test of the real shape rather than of a fake
 * that never reserves anything.
 */
class HeavySlotDoubleReserveTest {
    @get:Rule val tmp = TemporaryFolder()

    /** JniLlamaEngine's behaviour in one class: reserve on load under [owner], release on close. */
    private class SlotReservingEngine(
        private val slot: HeavyModelSlot,
        private var owner: String = "llama-jni"
    ) : LlmEngine, SlotBound {
        var loads = 0
        var generates = 0
        private var reserved = false

        override fun bindSlot(owner: String) {
            if (!reserved) this.owner = owner
        }

        override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
            if (!slot.tryReserve(owner, "موديل الأوامر المحلي")) {
                throw IllegalStateException(HeavyModelSlot.busyMessage(slot.holderLabel() ?: "موديل تاني"))
            }
            reserved = true
            loads++
        }

        override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
            generates++
            onChunk("تمام")
            return "تمام"
        }

        override fun close() {
            if (reserved) {
                slot.release(owner)
                reserved = false
            }
        }
    }

    private fun manager(slot: HeavyModelSlot, file: java.io.File, engine: LlmEngine) =
        LocalBrainManager(
            engineFactory = { engine },
            modelFile = { file },
            cacheDir = { tmp.root },
            freeSpaceBytes = { 5_000_000_000L },
            slot = slot
        )

    @Test fun theEngineInsideTheManagerIsNotRefusedByItsOwnManager() {
        val slot = HeavyModelSlot()
        val engine = SlotReservingEngine(slot)
        val m = manager(slot, TestModel.valid(tmp.root, "brain.litertlm"), engine)
        val r = m.generate(null, "اهلا")
        assertTrue(
            "the reply must not be refused by the manager that loaded the model: " + (r as? GenResult.Failed)?.reason,
            r is GenResult.Ok
        )
        assertEquals(1, engine.loads)
        assertEquals(1, engine.generates)
    }

    @Test fun aTierChangeThenALocalReplyIsAnswered() {
        // 0.6B loaded, then the owner picks 1.7B: GgufBrain.manager unloads the old manager and builds
        // a new one (GgufBrain.kt:143). The new manager must load its own file and answer.
        val slot = HeavyModelSlot()
        val small = TestModel.valid(tmp.root, "qwen3-0.6b.litertlm")
        val big = TestModel.valid(tmp.root, "qwen3-1.7b.litertlm")
        val first = manager(slot, small, SlotReservingEngine(slot))
        assertTrue(first.generate(null, "اهلا") is GenResult.Ok)
        first.unload()                                   // what a tier change does
        val second = manager(slot, big, SlotReservingEngine(slot))
        val r = second.generate(null, "اهلا تاني")
        assertTrue("after a tier change the new model must answer: " + (r as? GenResult.Failed)?.reason, r is GenResult.Ok)
        assertTrue("the new model holds the slot while it is loaded", slot.isHeld())
    }

    @Test fun aSecondManagerIsStillRefusedWhileThisOneIsLoaded() {
        // The binding must not weaken the guard: a different manager is still a different model.
        val slot = HeavyModelSlot()
        val first = manager(slot, TestModel.valid(tmp.root, "a.litertlm"), SlotReservingEngine(slot))
        assertTrue(first.generate(null, "hi") is GenResult.Ok)
        val second = manager(slot, TestModel.valid(tmp.root, "b.litertlm"), SlotReservingEngine(slot))
        val r = second.load() as LoadResult.Failed
        assertEquals(FailureKind.BUSY, r.kind)
    }

    @Test fun theStandaloneEngineKeepsItsOwnNameAndIsStillRefused() {
        // A JniLlamaEngine created outside a manager (the command router) never gets bound, so it
        // reserves "llama-jni" and is refused while the brain holds the slot — unchanged behaviour.
        val slot = HeavyModelSlot()
        val brain = manager(slot, TestModel.valid(tmp.root, "brain2.litertlm"), SlotReservingEngine(slot))
        assertTrue(brain.generate(null, "hi") is GenResult.Ok)
        val router = SlotReservingEngine(slot)           // never bound
        assertThrows(IllegalStateException::class.java) {
            router.load("/tmp/whatever.gguf", null, 512)
        }
    }
}
