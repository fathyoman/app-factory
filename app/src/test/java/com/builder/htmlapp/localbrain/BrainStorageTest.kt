package com.builder.htmlapp.localbrain

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The storage check has to measure the volume the model is written to. The model lives under
 * getExternalFilesDir(null)/models; filesDir is a different directory and can be a different
 * volume, which is how a full phone passed the check and an empty one failed it.
 */
class BrainStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theMeasuredDirectoryIsTheOneHoldingTheModelFile() {
        val models = File(tmp.root, "external/models")
        val file = File(models, "Qwen3-4B-Instruct-2507-Q4_K_M.gguf")
        assertEquals(models.absoluteFile, BrainStorage.dirFor(file))
        assertNotEquals(File(tmp.root, "files").absoluteFile, BrainStorage.dirFor(file))
    }

    @Test fun aRelativeModelPathIsMeasuredWhereItReallyIs() {
        val d = BrainStorage.dirFor(File("models/x.gguf"))
        assertTrue(d.isAbsolute)
        assertEquals(File("models").absoluteFile, d)
    }

    @Test fun aPathWithNoParentIsMeasuredOnItself() {
        val root = File("/")
        assertEquals(root, BrainStorage.dirFor(root))
    }
}
