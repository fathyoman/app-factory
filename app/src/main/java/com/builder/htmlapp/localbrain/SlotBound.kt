package com.builder.htmlapp.localbrain

/**
 * An engine that reserves the one-heavy-model slot for itself, told which owner it belongs to.
 *
 * The manager that creates an engine has already reserved the slot for the model it is about to
 * load. An engine that reserves again under a name of its own is refused by its own manager, and
 * that is the fault of 23 December: the offline brain answered
 *
 *     فيه موديل تقيل شغال على الموبايل دلوقتي (دماغ نوفا)
 *
 * because the llama.cpp engine inside the GGUF brain reserved `llama-jni` while the manager held
 * `دماغ نوفا#7`. Binding the engine to the manager's owner keeps one reservation per loaded model
 * and still one model per phone: a second manager, or the command router's own engine, keeps its
 * own name and is still refused while the brain is loaded.
 */
interface SlotBound {
    /** The slot owner this engine reserves and releases under. Called by the manager before load. */
    fun bindSlot(owner: String)
}
