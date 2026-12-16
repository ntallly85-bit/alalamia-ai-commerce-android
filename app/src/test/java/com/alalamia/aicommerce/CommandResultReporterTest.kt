package com.alalamia.aicommerce

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Exactly the envelope Desktop sends for `/api/v1/android/commands/:id/result` (server.js + capabilities.reportResult). */
private fun desktopAccepted(id: String, duplicate: Boolean = false, status: String = "succeeded") =
    JSONObject().put("ok", true).put("data", JSONObject()
        .put("accepted", true).put("duplicate", duplicate).put("status", status).put("commandId", id))

private fun result(status: String = "succeeded") = JSONObject()
    .put("status", status).put("startedAt", "2026-12-16T10:00:00Z").put("finishedAt", "2026-12-16T10:00:01Z")
    .put("result", JSONObject().put("ok", status == "succeeded"))

/** JVM-only tests. No Android APIs, no network, no real SMS. */
class CommandResultReporterTest {

    private class Disk {
        val data = AtomicReference("{}")
        val writable = AtomicInteger(1)
        fun read(): String? = data.get()
        fun write(value: String): Boolean {
            if (writable.get() == 0) return false
            data.set(value)
            return true
        }
        fun outbox() = CommandResultOutbox({ read() }, { write(it) })
    }

    private class Wire {
        val sent = mutableListOf<Pair<String, JSONObject>>()
        var online = true
        var respond: (String) -> JSONObject = { desktopAccepted(it) }
        fun send(id: String, payload: JSONObject): JSONObject {
            if (!online) throw SocketTimeoutException("network down")
            sent += id to payload
            return respond(id)
        }
    }

    @Test fun resultIsCommittedToDiskBeforeTheFirstNetworkAttempt() {
        val disk = Disk()
        val wire = Wire()
        val outbox = disk.outbox()
        var seenOnDiskAtSendTime: JSONObject? = null
        val reporter = CommandResultReporter(outbox) { id, payload ->
            seenOnDiskAtSendTime = JSONObject(disk.read()!!).let { JSONObject(it.getString(id)) }
            wire.send(id, payload)
        }
        assertTrue(reporter.report("cmd-1", result()))
        assertEquals("succeeded", seenOnDiskAtSendTime!!.getString("status"))
        assertEquals("Removed only after Desktop accepted", 0, outbox.size())
    }

    @Test fun networkLossKeepsTheReportAndRestartDeliversIt() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(1, disk.outbox().size())
        // Process death: a brand-new outbox/reporter over the same disk.
        wire.online = true
        val nextCycle = CommandResultReporter(disk.outbox(), wire::send)
        assertEquals(1, nextCycle.retry())
        assertEquals(listOf("cmd-1"), wire.sent.map { it.first })
        assertEquals(0, disk.outbox().size())
    }

    @Test fun acceptedReportIsNeverResentInLaterCycles() {
        val disk = Disk()
        val wire = Wire()
        assertTrue(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        repeat(3) { CommandResultReporter(disk.outbox(), wire::send).retry() }
        assertEquals(1, wire.sent.size)
    }

    @Test fun desktopDuplicateAcceptanceAlsoReleasesTheReport() {
        val disk = Disk()
        val wire = Wire().apply { respond = { desktopAccepted(it, duplicate = true) } }
        assertTrue(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(0, disk.outbox().size())
    }

    @Test fun failedRemovalKeepsTheReportAndRequiresAnotherCycle() {
        val disk = Disk()
        val wire = Wire().apply {
            respond = { id -> disk.writable.set(0); desktopAccepted(id) }
        }
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(1, disk.outbox().size())
        disk.writable.set(1)
        wire.respond = { desktopAccepted(it, duplicate = true) }
        assertEquals(1, CommandResultReporter(disk.outbox(), wire::send).retry())
        assertEquals(2, wire.sent.size)
        assertEquals(0, disk.outbox().size())
    }

    @Test fun removalExceptionLeavesTheReportQueuedWithoutAbortingRetry() {
        var disk = "{}"
        var failRemoval = false
        val outbox = CommandResultOutbox({ disk }, { next ->
            if (failRemoval) throw IllegalStateException("test disk failure")
            disk = next
            true
        })
        outbox.put("cmd-1", result())
        failRemoval = true
        assertEquals(0, CommandResultReporter(outbox) { id, _ -> desktopAccepted(id) }.retry())
        assertEquals(1, outbox.size())
        failRemoval = false
        assertEquals(1, CommandResultReporter(outbox) { id, _ -> desktopAccepted(id, duplicate = true) }.retry())
        assertEquals(0, outbox.size())
    }

    @Test fun explicitlyUnsuccessfulEnvelopeNeverReleasesTheReport() {
        for (ok in listOf(false, "true", 1)) {
            val disk = Disk()
            val wire = Wire().apply { respond = { desktopAccepted(it).put("ok", ok) } }
            assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
            assertEquals(1, disk.outbox().size())
        }
    }

    @Test fun mismatchedCommandIdKeepsTheReportQueued() {
        val disk = Disk()
        val wire = Wire().apply { respond = { desktopAccepted("some-other-command") } }
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertTrue(disk.outbox().get("cmd-1") != null)
    }

    @Test fun responseWithoutExplicitAcceptanceKeepsTheReportQueued() {
        val disk = Disk()
        val wire = Wire().apply { respond = { JSONObject().put("ok", true).put("data", JSONObject().put("commandId", it).put("accepted", false)) } }
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(1, disk.outbox().size())
        wire.respond = { JSONObject().put("status", "succeeded").put("commandId", it) }
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(1, disk.outbox().size())
    }

    @Test fun failedOutboxWriteBlocksTheNetworkSend() {
        val disk = Disk().apply { writable.set(0) }
        val wire = Wire()
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(0, wire.sent.size)
    }

    @Test fun restorationPassAttemptsEachIdOnlyOnce() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        val first = CommandResultReporter(disk.outbox(), wire::send)
        first.report("cmd-1", result()); first.report("cmd-2", result())
        wire.online = true
        wire.respond = { JSONObject().put("ok", true).put("data", JSONObject().put("accepted", false)) }
        assertEquals(0, CommandResultReporter(disk.outbox(), wire::send).retry())
        assertEquals(listOf("cmd-1", "cmd-2"), wire.sent.map { it.first })
    }

    @Test fun retryThenReportOfTheSameIdInOneCycleSendsOnce() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result())
        wire.online = true
        wire.respond = { throw SocketTimeoutException("dropped") }
        val cycle = CommandResultReporter(disk.outbox(), wire::send)
        assertEquals(0, cycle.retry())
        assertFalse("Same id already attempted this cycle", cycle.report("cmd-1", result()))
        assertEquals(1, wire.sent.size)
    }

    @Test fun outboxIsSeparateFromTheExecutionJournal() {
        var journalDisk = "{}"
        var outboxDisk = "{}"
        val journal = CommandExecutionJournal({ journalDisk }, { journalDisk = it; true })
        val outbox = CommandResultOutbox({ outboxDisk }, { outboxDisk = it; true })
        val wire = Wire().apply { online = false }
        journal.begin("cmd-1", "2026-12-16T10:00:00Z")
        val payload = result()
        journal.record("cmd-1", payload)
        CommandResultReporter(outbox, wire::send).report("cmd-1", payload)
        assertEquals(payload.toString(), journal.get("cmd-1")!!.toString())
        assertTrue(outbox.get("cmd-1") != null)
        // Each store holds only its own command ids: clearing one never touches the other.
        assertTrue(JSONObject(outboxDisk).has("cmd-1"))
        assertFalse(journal.begin("cmd-2", "start") && journal.begin("cmd-2", "retry"))
        assertFalse("Journal still prevents replay", journal.begin("cmd-1", "retry"))
    }

    @Test fun corruptOutboxFailsClosedWithoutSending() {
        val disk = Disk().apply { data.set("broken-json") }
        val wire = Wire()
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result()))
        assertEquals(0, wire.sent.size)
        assertEquals(0, CommandResultReporter(disk.outbox(), wire::send).retry())
    }

    @Test fun fullOutboxNeverSilentlyDropsUnconfirmedReports() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        val outbox = CommandResultOutbox({ disk.read() }, { disk.write(it) }, limit = 2)
        val reporter = CommandResultReporter(outbox, wire::send)
        reporter.report("cmd-1", result()); reporter.report("cmd-2", result())
        assertFalse(reporter.report("cmd-3", result()))
        assertEquals(setOf("cmd-1", "cmd-2"), disk.outbox().ids().toSet())
        assertEquals(0, wire.sent.size)
    }

    @Test fun resendingTheSameIdReplacesItsQueuedPayload() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result())
        // Next cycle: the same command is reported again (e.g. uncertain result) with a final payload.
        CommandResultReporter(disk.outbox(), wire::send).report("cmd-1", result("failed"))
        assertEquals(1, disk.outbox().size())
        assertEquals("failed", disk.outbox().get("cmd-1")!!.getString("status"))
    }

    @Test fun concurrentReportsDoNotLoseEntries() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        val pool = Executors.newFixedThreadPool(4)
        repeat(8) { index ->
            pool.submit { CommandResultReporter(disk.outbox(), wire::send).report("cmd-$index", result()) }
        }
        pool.shutdown(); assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(8, disk.outbox().size())
    }

    @Test fun failureResultsAreQueuedLikeSuccesses() {
        val disk = Disk()
        val wire = Wire().apply { online = false }
        val failed = JSONObject().put("status", "failed").put("startedAt", "s")
            .put("finishedAt", "f").put("error", "UNCERTAIN_EXECUTION: انقطع التنفيذ")
        assertFalse(CommandResultReporter(disk.outbox(), wire::send).report("cmd-9", failed))
        wire.online = true
        wire.respond = { desktopAccepted(it, status = "failed") }
        assertEquals(1, CommandResultReporter(disk.outbox(), wire::send).retry())
        assertEquals("failed", wire.sent.single().second.getString("status"))
        assertEquals(0, disk.outbox().size())
    }
}
