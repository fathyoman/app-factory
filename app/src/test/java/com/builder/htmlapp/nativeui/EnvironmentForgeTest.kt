package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class EnvironmentForgeTest {
    private lateinit var root: File
    private lateinit var forge: EnvironmentForge

    @Before fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "nova-forge-test-" + System.nanoTime())
        forge = EnvironmentForge(root)
    }

    @After fun tearDown() { root.deleteRecursively() }

    @Test fun createsKotlinJvmProjectWithGradleAndTests() {
        val made = forge.create("Sample Kotlin", "A test project", "kotlin-jvm")
        assertTrue(made.text, made.ok)
        assertTrue(File(root, made.projectId + "/settings.gradle.kts").isFile)
        assertTrue(File(root, made.projectId + "/src/main/kotlin/Main.kt").isFile)
        assertTrue(File(root, made.projectId + "/src/test/kotlin/MainTest.kt").isFile)
        assertTrue(forge.inspect(made.projectId).ok)
    }

    @Test fun createsAndroidKotlinProjectSkeleton() {
        val made = forge.create("Android Sample", "Android app", "android-kotlin")
        assertTrue(made.text, made.ok)
        assertTrue(File(root, made.projectId + "/app/build.gradle.kts").isFile)
        assertTrue(File(root, made.projectId + "/app/src/main/AndroidManifest.xml").isFile)
        assertTrue(forge.inspect(made.projectId).ok)
    }

    @Test fun createsWebProjectSkeleton() {
        val made = forge.create("Web Sample", "Website", "web")
        assertTrue(made.text, made.ok)
        assertTrue(File(root, made.projectId + "/index.html").isFile)
        assertTrue(forge.inspect(made.projectId).ok)
    }

    @Test fun rejectsTraversalAndAbsolutePaths() {
        val made = forge.create("Safe Project", "Goal", "kotlin-jvm")
        assertTrue(made.ok)
        assertFalse(forge.writeNew(made.projectId, "../escape.txt", "bad").ok)
        assertFalse(forge.writeNew(made.projectId, "/absolute.txt", "bad").ok)
        assertFalse(File(root.parentFile, "escape.txt").exists())
    }

    @Test fun neverOverwritesAnExistingFile() {
        val made = forge.create("No Overwrite", "Goal", "web")
        assertTrue(made.ok)
        val first = forge.writeNew(made.projectId, "src/new.kt", "first")
        assertTrue(first.text, first.ok)
        val second = forge.writeNew(made.projectId, "src/new.kt", "second")
        assertFalse(second.ok)
        assertEquals("first", forge.read(made.projectId, "src/new.kt").text)
    }

    @Test fun projectRegistryAndTreeArePersistentOnDisk() {
        val made = forge.create("Registry", "Goal", "web")
        assertTrue(made.ok)
        assertEquals(1, forge.projects().size)
        assertTrue(forge.tree(made.projectId).text.contains("index.html"))
    }

    @Test fun rejectsUnknownTemplatesAndMissingProjects() {
        assertFalse(forge.create("Bad", "Goal", "shell").ok)
        assertFalse(forge.read("missing-12345678", "README.md").ok)
    }
}
