package com.alalamia.aicommerce

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class CommandExecutionJournalTest {
    @Test fun durableReservationSurvivesProcessDeathBeforeCompletionAndPreventsReplay() {
        var disk = "{}"
        val journal = CommandExecutionJournal({ disk }, { disk = it; true })
        var effects = 0
        if (journal.begin("sms-test", "test-start")) {
            assertEquals("executing", JSONObject(JSONObject(disk).getString("sms-test")).getString("status"))
            effects += 1 // fake effect only; no Android/SMS API is used
        }
        val restored = CommandExecutionJournal({ disk }, { disk = it; true })
        if (restored.begin("sms-test", "retry")) effects += 1
        assertEquals(1, effects)
        assertEquals("executing", restored.get("sms-test")!!.getString("status"))
    }
    @Test fun failedReservationNeverAllowsTheEffect() {
        val journal = CommandExecutionJournal({ "{}" }, { false })
        var effects = 0
        try {
            if (journal.begin("sms-test", "test-start")) effects += 1
            fail("Expected failed disk write")
        } catch (error: IllegalStateException) { assertTrue(error.message!!.contains("WRITE_FAILED")) }
        assertEquals(0, effects)
    }
    @Test fun failedCompletionKeepsTheDurableUncertainMarker() {
        var disk = "{}"
        var writable = true
        val journal = CommandExecutionJournal({ disk }, { if (writable) { disk = it; true } else false })
        assertTrue(journal.begin("command", "test-start"))
        writable = false
        try { journal.record("command", JSONObject().put("status", "succeeded")); fail("Expected failed completion write") }
        catch (_: IllegalStateException) { }
        assertEquals("executing", CommandExecutionJournal({ disk }, { true }).get("command")!!.getString("status"))
    }
    @Test fun completedPayloadSurvivesRestartWithoutExecutingAgain() {
        var disk = "{}"
        val journal = CommandExecutionJournal({ disk }, { disk = it; true })
        journal.begin("command", "test-start")
        val result = JSONObject().put("status", "succeeded").put("result", JSONObject().put("ok", true))
        journal.record("command", result)
        val restored = CommandExecutionJournal({ disk }, { disk = it; true })
        assertFalse(restored.begin("command", "retry"))
        assertEquals(result.toString(), restored.get("command")!!.toString())
    }
    @Test fun capacityCannotEvictAnUncertainExecution() {
        var disk = "{}"
        val journal = CommandExecutionJournal({ disk }, { disk = it; true }, limit = 2)
        assertTrue(journal.begin("first", "start")); assertTrue(journal.begin("second", "start"))
        try { journal.begin("third", "start"); fail("Expected full journal") }
        catch (error: IllegalStateException) { assertTrue(error.message!!.contains("JOURNAL_FULL")) }
        assertNotNull(journal.get("first")); assertNotNull(journal.get("second")); assertNull(journal.get("third"))
    }
    @Test fun corruptStorageFailsClosedInsteadOfDiscardingDeduplication() {
        val journal = CommandExecutionJournal({ "broken-json" }, { fail("Must not overwrite corrupted ledger"); false })
        try { journal.begin("command", "start"); fail("Expected corruption failure") }
        catch (_: org.json.JSONException) { }
    }
    @Test fun concurrentRunnerInstancesReserveTheSameCommandOnlyOnce() {
        val disk = AtomicReference("{}")
        val effects = AtomicInteger()
        val pool = Executors.newFixedThreadPool(2)
        repeat(2) {
            pool.submit {
                val journal = CommandExecutionJournal({ disk.get() }, { disk.set(it); true })
                if (journal.begin("command", "start")) effects.incrementAndGet()
            }
        }
        pool.shutdown(); assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1, effects.get())
    }
}
