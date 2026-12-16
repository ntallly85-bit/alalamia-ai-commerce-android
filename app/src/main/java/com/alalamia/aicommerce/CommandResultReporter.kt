package com.alalamia.aicommerce

import org.json.JSONObject

/**
 * Delivers command results through [CommandResultOutbox].
 *
 * Order of operations: enqueue durably -> send -> remove only after Desktop explicitly
 * answers `accepted=true` with the matching `commandId`. A report is never removed on a
 * network error, a non-accepting response, or a mismatched command id. Each instance keeps a
 * per-cycle set of attempted ids, so a restoration pass never retries the same id twice in
 * one cycle. No Android dependencies.
 */
internal class CommandResultReporter(
    private val outbox: CommandResultOutbox,
    private val send: (String, JSONObject) -> JSONObject
) {
    private val lock = Any()
    private val attempted = HashSet<String>()

    /** Resends each queued id at most once. Counts only accepted reports durably removed. */
    fun retry(): Int {
        var accepted = 0
        // An unreadable outbox fails closed: nothing is sent and nothing is discarded.
        val ids = runCatching { outbox.ids() }.getOrElse { return 0 }
        for (id in ids) {
            if (attempt(id)) accepted += 1
        }
        return accepted
    }

    /**
     * Durably queues [payload] for [id] before the first send, then reports it.
     * Returns true only when Desktop accepted the result and local removal committed.
     * An id already attempted in this cycle is skipped and returns false.
     */
    fun report(id: String, payload: JSONObject): Boolean {
        synchronized(lock) {
            if (id in attempted) return false
            attempted.add(id)
        }
        runCatching { outbox.put(id, payload) }.getOrElse { return false }
        return deliver(id, payload)
    }

    fun hasQueued(id: String): Boolean = outbox.get(id) != null

    private fun attempt(id: String): Boolean {
        val payload = runCatching { outbox.get(id) }.getOrNull() ?: return false
        synchronized(lock) {
            if (id in attempted) return false
            attempted.add(id)
        }
        return deliver(id, payload)
    }

    private fun deliver(id: String, payload: JSONObject): Boolean {
        val response = runCatching { send(id, payload) }.getOrNull() ?: return false
        if (!accepted(response, id)) return false
        // Failed cleanup leaves the result queued for an idempotent retry next cycle.
        return runCatching { outbox.remove(id) }.getOrDefault(false)
    }

    companion object {
        /**
         * Desktop answers `/api/v1/android/commands/:id/result` with
         * `{ ok: true, data: { accepted: true, duplicate, status, commandId } }`.
         * Only that explicit acceptance for this exact command releases the queued report.
         */
        fun accepted(response: JSONObject, id: String): Boolean {
            // Keep the existing unwrapped response compatibility, but never accept an
            // envelope that explicitly reports failure or has a malformed success flag.
            if (response.has("ok") && response.opt("ok") != true) return false
            val data = response.optJSONObject("data") ?: response
            val commandId = data.opt("commandId")?.toString() ?: return false
            return data.opt("accepted") == true && commandId == id
        }
    }
}
