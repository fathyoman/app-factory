package com.builder.htmlapp.localbrain

/** [VecStore] on the app's own SQLite file. One row per indexed text; nothing is ever trimmed. */
class SqliteVecStore(private val store: SqliteMemoryStore) : VecStore {
    override fun put(ref: String, text: String, model: String, v: FloatArray): Boolean =
        store.putVec(ref, text, model, v)

    override fun all(limit: Int): List<VecRow> = store.allVecs(limit)

    override fun count(): Int = store.vecCount()

    override fun clear() { store.clearVec() }
}
