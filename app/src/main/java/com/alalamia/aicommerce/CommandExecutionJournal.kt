package com.alalamia.aicommerce

import org.json.JSONObject

/** Storage writes must commit to disk before returning true. No Android dependencies. */
internal class CommandExecutionJournal(
    private val read: () -> String?,
    private val write: (String) -> Boolean,
    private val limit: Int = 50
) {
    fun get(id: String): JSONObject? = synchronized(lock) {
        val state = state()
        if (state.has(id)) JSONObject(state.getString(id)) else null
    }

    fun begin(id: String, startedAt: String): Boolean = synchronized(lock) {
        val state = state()
        if (state.has(id)) return@synchronized false
        makeRoom(state, id)
        state.put(id, JSONObject().put("status", "executing").put("startedAt", startedAt).toString())
        persist(state)
        true
    }

    fun record(id: String, payload: JSONObject) = synchronized(lock) {
        val state = state()
        if (!state.has(id)) makeRoom(state, id)
        state.put(id, payload.toString())
        persist(state)
    }

    private fun state(): JSONObject = JSONObject(read() ?: "{}")

    private fun makeRoom(state: JSONObject, id: String) {
        if (state.length() < limit) return
        val removable = state.keys().asSequence().firstOrNull { key ->
            key != id && JSONObject(state.getString(key)).optString("status") != "executing"
        }
        check(removable != null) { "COMMAND_JOURNAL_FULL: توجد أوامر غير مؤكدة؛ لم يبدأ تنفيذ جديد" }
        state.remove(removable)
    }

    private fun persist(state: JSONObject) {
        check(write(state.toString())) { "COMMAND_JOURNAL_WRITE_FAILED: تعذر تثبيت سجل التنفيذ؛ لم يُسمح بإعادة التنفيذ" }
    }

    companion object {
        // All runner instances share one process-wide reservation boundary.
        private val lock = Any()
    }
}
