package com.builder.htmlapp.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The failure codes are the whole point of the classification requirement: a timeout, a missing
 * grant, an old server and a dead binder must not read the same on the diagnostics line. These tests
 * keep the set closed, distinct, and covered by a sentence the owner can act on.
 */
class NovaExecFailureTest {

    @Test
    fun everyCodeIsDistinctAndStable() {
        val codes = FailureCode.values().map { it.code }
        assertEquals(codes.size, codes.toSet().size)
        assertEquals("shizuku_missing", FailureCode.SHIZUKU_MISSING.code)
        assertEquals("bind_timeout", FailureCode.BIND_TIMEOUT.code)
        assertEquals("bootstrap_identity_mismatch", FailureCode.BOOTSTRAP_IDENTITY.code)
    }

    @Test
    fun everyCodeSaysWhatToDoInTheOwnersWords() {
        for (code in FailureCode.values()) {
            assertTrue("no sentence for " + code.name, code.why.isNotBlank())
            assertTrue("sentence is not Arabic for " + code.name, code.why.any { it in '\u0600'..'\u06FF' })
        }
    }

    @Test
    fun lookupByNameFindsTheCodeAndRefusesAnythingElse() {
        assertEquals(FailureCode.PERMISSION_DENIED, FailureCode.of("shizuku_permission_denied"))
        assertNull(FailureCode.of("something else"))
    }

    @Test
    fun theServiceConnectionReasonsBecomeTheirOwnCodes() {
        assertEquals(FailureCode.NULL_BINDER, ExecFailure.fromReason(REASON_NULL_BINDER).code)
        assertEquals(FailureCode.SERVICE_DISCONNECTED, ExecFailure.fromReason(REASON_DISCONNECTED).code)
        assertEquals(FailureCode.BINDING_DIED, ExecFailure.fromReason(REASON_BINDING_DIED).code)
        val thrown = ExecFailure.fromReason(REASON_BIND_EXCEPTION + ":java.lang.SecurityException")
        assertEquals(FailureCode.BIND_EXCEPTION, thrown.code)
        assertEquals("java.lang.SecurityException", thrown.detail)
    }

    @Test
    fun anEmptyAnswerIsANullBinderNotASilentSuccess() {
        assertEquals(FailureCode.NULL_BINDER, ExecFailure.fromReason("").code)
    }

    /** Named to match the real android.os.DeadObjectException, without needing Android to build it. */
    private class DeadObjectException : Exception("binder died")

    @Test
    fun aDeadBinderIsNamedAsOne() {
        val dead = ExecFailure.fromThrowable(FailureCode.NO_TRANSPORT, DeadObjectException())
        assertEquals(FailureCode.DEAD_BINDER, dead.code)
        assertTrue(dead.detail.contains("DeadObjectException"))
    }

    @Test
    fun aSecurityRefusalIsAPermissionProblem() {
        val denied = ExecFailure.fromThrowable(FailureCode.BOOTSTRAP_FAILED, SecurityException("permission denied"))
        assertEquals(FailureCode.PERMISSION_DENIED, denied.code)
    }

    @Test
    fun anythingElseKeepsTheCallersFallback() {
        val other = ExecFailure.fromThrowable(FailureCode.EXEC_LAUNCH_FAILED, IllegalStateException("boom"))
        assertEquals(FailureCode.EXEC_LAUNCH_FAILED, other.code)
        assertNotNull(other.detail)
    }

    @Test
    fun theLineCarriesTheCodeAndTheDetail() {
        assertEquals("bind_timeout: waited 15000 ms", ExecFailure(FailureCode.BIND_TIMEOUT, "waited 15000 ms").line())
        assertEquals("null_binder", ExecFailure(FailureCode.NULL_BINDER).line())
    }
}
