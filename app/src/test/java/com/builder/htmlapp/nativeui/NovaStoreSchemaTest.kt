package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** شكل المخزن نفسه: ٢٥ جدول، أسماء فريدة، وعمود id في الأول، ومفاتيح الصفحة معروفة. */
class NovaStoreSchemaTest {

    @Test
    fun thereAreTwentyFiveTablesWithUniqueNames() {
        assertEquals(25, NovaStoreSchema.tables.size)
        val names = NovaStoreSchema.tables.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun everyTableStartsWithItsOwnIdColumn() {
        for (t in NovaStoreSchema.tables) {
            assertEquals("ترتيب أعمدة " + t.name, NovaStoreSchema.ID, t.columns.first())
            assertEquals("عمود id مكرر في " + t.name, 1, t.columns.count { it == NovaStoreSchema.ID })
        }
    }

    @Test
    fun noTableHasColumnTwice() {
        for (t in NovaStoreSchema.tables) {
            assertEquals("عمود مكرر في " + t.name, t.columns.size, t.columns.toSet().size)
        }
    }

    @Test
    fun thePageDataKeysAreTheEighteenToolKeys() {
        assertEquals(18, NovaStoreSchema.pageDataKeys.size)
        assertEquals(NovaStoreSchema.pageDataKeys.size, NovaStoreSchema.pageDataKeys.toSet().size)
        for (k in NovaStoreSchema.pageDataKeys) assertTrue("مفتاح مش من مفاتيح البيانات: " + k, k.startsWith("ai"))
    }

    @Test
    fun anUnknownTableOrColumnIsNotFound() {
        assertEquals(null, NovaStoreSchema.table("nope"))
        assertTrue(!NovaStoreSchema.hasColumn("notes", "nope"))
        assertTrue(NovaStoreSchema.hasColumn("notes", "text"))
    }

    @Test
    fun numbersFromDifferentKotlinTypesCompareEqual() {
        assertEquals("12", canon(12))
        assertEquals("12", canon(12L))
        assertEquals("12", canon(12.0))
        assertEquals(null, canon(null))
        assertEquals("1", canon(true))
        assertTrue(canon("12") != canon(12.5))
    }
}
