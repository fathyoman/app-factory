package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/**
 * مسار الكشف الحقيقي، على ملفات على الديسك — مش مناداة مباشرة على [BrainInstaller.inspect].
 *
 * السبب: البوابة لقت إن الفرع الأول كان بيقارن الملف القديم ببصمة **الجديد**، فالكشف كان دايمًا
 * false والميزة كلها كود ميت — وتستاته عدّت لأنها كانت بتنده inspect مباشرة ومابتلمسش الكشف.
 */
class LegacyDetectTest {

    private fun intLE(v: Int) = byteArrayOf(
        (v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(),
        ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte()
    )

    private fun longLE(v: Long) = ByteArray(8) { i -> ((v shr (8 * i)) and 0xff).toByte() }

    private fun model(f: File, size: Long, validHeader: Boolean) {
        RandomAccessFile(f, "rw").use { r ->
            r.setLength(size)
            r.seek(0)
            r.write(if (validHeader) "LITERTLM".toByteArray() else "NOTAMODEL".toByteArray())
            r.write(intLE(1)); r.write(intLE(0)); r.write(intLE(0))
            r.write(ByteArray(4))
            r.write(longLE(1024L))
        }
    }

    @Test fun aLegacyFileWithAGoodHeaderButAnUnknownHashIsUnknownNotCorrupt() {
        val dir = createTempDir()
        try {
            val f = File(dir, BrainModelPin.LEGACY_FILE)
            model(f, BrainModelPin.LEGACY_BYTES, validHeader = true)
            assertEquals(LegacyIdentity.UNKNOWN, LegacyDetect.identity(f))
        } finally { dir.deleteRecursively() }
    }

    @Test fun aLegacyFileWithABadHeaderIsAVerifiedFailure() {
        val dir = createTempDir()
        try {
            val f = File(dir, BrainModelPin.LEGACY_FILE)
            model(f, BrainModelPin.LEGACY_BYTES, validHeader = false)
            assertEquals(LegacyIdentity.FAILED, LegacyDetect.identity(f))
        } finally { dir.deleteRecursively() }
    }

    @Test fun theWrongSizeOrNameOrNoFileAtAllIsNotTheOldModel() {
        val dir = createTempDir()
        try {
            val right = File(dir, BrainModelPin.LEGACY_FILE)
            model(right, BrainModelPin.LEGACY_BYTES - 1, validHeader = true)
            assertEquals(LegacyIdentity.NONE, LegacyDetect.identity(right))

            val wrongName = File(dir, "other.litertlm")
            model(wrongName, BrainModelPin.LEGACY_BYTES, validHeader = true)
            assertEquals(LegacyIdentity.NONE, LegacyDetect.identity(wrongName))

            assertEquals(LegacyIdentity.NONE, LegacyDetect.identity(File(dir, "missing.litertlm")))
        } finally { dir.deleteRecursively() }
    }

    /* شرط القبول (الأب ١٠:٣٧ص): فصل البيانات عن القرار — الإنتاج بينده نفس الدالة بقايمة البصمات
       الحقيقية، والتست بيكتب ملف صغير على الديسك وبينده نفس الدالة بقايمة فيها بصمته هو → LEGACY.
       مفيش حقن: اللي بيتغيّر بيانات، والدالة واحدة. */
    @Test fun aSmallFileIsTheOldModelWhenItsOwnHashIsInTheList() {
        val dir = createTempDir()
        try {
            val f = File(dir, "tiny.litertlm")
            model(f, 4096L, validHeader = true)
            val sha = ModelFileCheck.sha256(f)
            val facts = LegacyDetect.Facts(
                names = listOf(f.name), bytes = listOf(f.length()), hashes = listOf(sha)
            )
            assertEquals("بصمته في القايمة → الموديل القديم", LegacyIdentity.KNOWN, LegacyDetect.identity(f, facts))
            assertEquals("ونفس الملف بالقايمة الحقيقية مش القديم", LegacyIdentity.NONE, LegacyDetect.identity(f))
        } finally { dir.deleteRecursively() }
    }

    @Test fun productionUsesTheRealDocumentedFingerprints() {
        assertEquals(listOf(BrainModelPin.LEGACY_SHA256), LegacyDetect.PRODUCTION.hashes)
        assertEquals(listOf(BrainModelPin.LEGACY_FILE), LegacyDetect.PRODUCTION.names)
        assertEquals(listOf(BrainModelPin.LEGACY_BYTES), LegacyDetect.PRODUCTION.bytes)
    }

    /* الغلطة نفسها: البصمة اللي بنقارن بيها لازم تكون بصمة القديم، مش بصمة الجديد. */
    @Test fun theOldFileIsComparedWithTheOldDocumentedHash() {
        assertTrue(BrainModelPin.isLegacyHash(BrainModelPin.LEGACY_SHA256))
        assertFalse("بصمة الجديد مش بصمة قديم", BrainModelPin.isLegacyHash(BrainModelPin.SHA256))
    }

    /* والنتيجة اللي المستخدم بيشوفها بتيجي من نفس الكشف. */
    @Test fun theStateShownToTheUserComesFromTheRealDetection() {
        val dir = createTempDir()
        try {
            val f = File(dir, BrainModelPin.LEGACY_FILE)
            model(f, BrainModelPin.LEGACY_BYTES, validHeader = true)
            val st = BrainInstaller.inspect(
                configured = true, finalBytes = 0L, partialBytes = 0L, check = null, downloading = false,
                legacyBytes = f.length(), legacyIdentity = LegacyDetect.identity(f)
            )
            assertEquals(BrainModelState.LEGACY, st.state)
            assertTrue(st.label.contains("مش معروف"))
        } finally { dir.deleteRecursively() }
    }

    /* ---------- الحكم المؤقت (٣٠ ديسمبر): الحالة من غير بصمة على خيط الصفحة ---------- */

    /** حكم نهائي متزامن بيملا الكاش، فالحكم المؤقت بعده بيرد نفس الحاجة فورًا. */
    @Test fun theDeferredVerdictReturnsTheCachedAnswerImmediately() {
        val dir = createTempDir()
        try {
            val f = File(dir, BrainModelPin.LEGACY_FILE)
            model(f, TEST_BYTES, validHeader = true)
            val sha = ModelFileCheck.sha256(f)
            val facts = LegacyDetect.Facts(listOf(f.name), listOf(f.length()), listOf(sha))
            assertEquals(LegacyIdentity.KNOWN, LegacyDetect.identity(f, facts))
            assertEquals(LegacyIdentity.KNOWN, LegacyDetect.identityDeferred(f, facts))
        } finally { dir.deleteRecursively() }
    }

    /**
     * ملف بصمته هي البصمة الموثّقة لكن **اسمه متغيّر**: الحكم المؤقت مابيقولش «مفيش موديل»
     * (ده كان بيدي «الملف مش موجود» على ملف موجود)، وبعد ما البصمة تخلص بيبقى معروف.
     */
    @Test fun aRenamedFileIsNeverCalledAbsentAndBecomesKnownWhenTheHashLands() {
        val dir = createTempDir()
        try {
            val f = File(dir, "renamed-copy.litertlm")
            model(f, TEST_BYTES, validHeader = true)
            val sha = ModelFileCheck.sha256(f)
            val facts = LegacyDetect.Facts(listOf(BrainModelPin.LEGACY_FILE), listOf(BrainModelPin.LEGACY_BYTES), listOf(sha))
            assertNotEquals("اسم متغيّر مش «مفيش موديل»", LegacyIdentity.NONE, LegacyDetect.identityDeferred(f, facts))
            assertEquals(LegacyIdentity.KNOWN, awaitVerdict(f, facts, LegacyIdentity.KNOWN))
        } finally { dir.deleteRecursively() }
    }

    /** وملف سليم الهيدر ببصمة مش موثّقة: مؤقتًا «مش معروف»، وبعد الفحص بيبان إنه مش القديم. */
    @Test fun aStrangeModelFileEndsAsNotTheOldModelAfterTheHash() {
        val dir = createTempDir()
        try {
            val f = File(dir, BrainModelPin.LEGACY_FILE)
            model(f, TEST_BYTES, validHeader = true)
            val facts = LegacyDetect.Facts(
                listOf(BrainModelPin.LEGACY_FILE), listOf(BrainModelPin.LEGACY_BYTES), listOf("00".repeat(32))
            )
            assertNotEquals("ملف سليم الهيدر مش «فشل»", LegacyIdentity.FAILED, LegacyDetect.identityDeferred(f, facts))
            assertEquals(LegacyIdentity.NONE, awaitVerdict(f, facts, LegacyIdentity.NONE))
        } finally { dir.deleteRecursively() }
    }

    /** بيستنى الحكم الخلفي لحد ١٥ ثانية، وبيرجّع آخر حكم شافه. */
    private fun awaitVerdict(f: File, facts: LegacyDetect.Facts, want: LegacyIdentity): LegacyIdentity {
        var last = LegacyDetect.identityDeferred(f, facts)
        val until = System.currentTimeMillis() + 15_000L
        while (last != want && System.currentTimeMillis() < until) {
            Thread.sleep(50)
            last = LegacyDetect.identityDeferred(f, facts)
        }
        return last
    }

    private companion object {
        /** ٦٠ ميجا (فوق حد [ModelFileCheck.MIN_BYTES]) بملف متباعد: قرايته في التست رخيصة. */
        const val TEST_BYTES = 60L * 1024L * 1024L
    }

    private fun createTempDir(): File = java.nio.file.Files.createTempDirectory("legacy-detect").toFile()
}
