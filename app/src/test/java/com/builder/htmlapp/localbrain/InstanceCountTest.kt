package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Test

/** A second copy of the app is another process of the same package, and the report must count it. */
class InstanceCountTest {
    private val pkg = "com.builder.htmlapp"

    @Test
    fun one_copy_is_one_process() {
        assertEquals(1, InstanceCount.of(listOf(pkg), pkg))
    }

    @Test
    fun a_second_copy_shows_as_a_second_process() {
        assertEquals(2, InstanceCount.of(listOf(pkg, pkg), pkg))
        assertEquals(2, InstanceCount.of(listOf(pkg, "$pkg:remote"), pkg))
    }

    @Test
    fun other_packages_are_not_counted_and_nulls_are_ignored() {
        assertEquals(1, InstanceCount.of(listOf("com.android.chrome", pkg, null, "com.builder.htmlappX"), pkg))
        assertEquals(0, InstanceCount.of(emptyList(), pkg))
    }
}
