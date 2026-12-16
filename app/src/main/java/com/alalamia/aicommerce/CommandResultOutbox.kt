package com.alalamia.aicommerce

import org.json.JSONObject

/**
 * Durable queue of command results that have not yet been confirmed by Desktop.
 *
 * It is intentionally separate from [CommandExecutionJournal]: the journal records what was
 * executed (deduplication), while this outbox records what still has to be delivered.
 * Every mutation must be committed to disk before it returns true. No Android dependencies.
 */
internal class CommandResultOutbox(
    private val read: () -> String?,
    private val write: (String) -> Boolean,
    private val limit: Int = 200
) {
    fun ids(): List<String> = synchronized(lock) { state().keys().asSequence().toList() }

    fun get(id: String): JSONObject? = synchronized(lock) {
        val state = state()
        if (state.has(id)) JSONObject(state.getString(id)) else null
    }

    fun size(): Int = synchronized(lock) { state().length() }

    /** Persists [payload] for [id] before anything is sent. Throws if the disk write fails. */
    fun put(id: String, payload: JSONObject) = synchronized(lock) {
        val state = state()
        if (!state.has(id)) check(state.length() < limit) { "RESULT_OUTBOX_FULL: لم يُحفظ التقرير؛ الطابور ممتلئ" }
        state.put(id, payload.toString())
        persist(state)
    }

    /** Removes a report only after Desktop accepted it. Returns false if the disk write failed. */
    fun remove(id: String): Boolean = synchronized(lock) {
        val state = state()
        if (!state.has(id)) return@synchronized true
        state.remove(id)
        write(state.toString())
    }

    private fun state(): JSONObject = JSONObject(read() ?: "{}")

    private fun persist(state: JSONObject) {
        check(write(state.toString())) { "RESULT_OUTBOX_WRITE_FAILED: تعذر تثبيت نتيجة الأمر على القرص؛ لم يُرسل التقرير" }
    }

    companion object {
        // All outbox instances share one process-wide mutation boundary.
        private val lock = Any()
    }
}
