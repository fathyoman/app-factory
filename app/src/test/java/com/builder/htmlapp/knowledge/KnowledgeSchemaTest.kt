package com.builder.htmlapp.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * شكل قاعدة الكتب قبل الاستبدال (٢٤ ديسمبر).
 *
 * العيب اللي اتصلّح: الاستيراد كان بيتحقق من هيدر ١٦ بايت وحجم ٤٠٩٦ بس، وبعدين بيحذف
 * القاعدة الشغالة. فملف فيه الهيدر وباقيه أي كلام كان بياخد مكانها، وقاعدة بمخطط غلط
 * كانت بتترفض بصمت وترجع نتايج فاضية.
 *
 * اللي بيتقاس: قرار الشكل نفسه على مدخلات مصطنعة.
 * اللي مابيتقاسش: قراية ملف SQLite حقيقي — دي في الجسر ومحتاجة جهاز.
 */
class KnowledgeSchemaTest {

    private val fullTables = KnowledgeSchema.REQUIRED_TABLES
    private val fullMeta = mapOf(
        "items" to "120000", "passages" to "3400000",
        "built_at" to "2026-12-01", "norm_version" to "3", "chunk" to "700"
    )

    @Test fun aCompleteSchemaPasses() {
        assertNull(KnowledgeSchema.verdict(fullTables, fullMeta, emptyList(), emptyList()))
    }

    @Test fun metaSchemaIsNotRequired() {
        /* المفتاح schema مش من ضمن اللي الكود بيقراه — وجوده أو غيابه مايفرقش. */
        assertNull(KnowledgeSchema.verdict(fullTables, fullMeta + ("schema" to "9"), emptyList(), emptyList()))
        assertNull(KnowledgeSchema.verdict(fullTables, fullMeta - "items" + ("items" to "1"), emptyList(), emptyList()))
    }

    @Test fun aMissingTableIsNamed() {
        val why = KnowledgeSchema.verdict(fullTables - "passages", fullMeta, emptyList(), emptyList())
        assertTrue("مفيش سبب", why != null)
        assertTrue("السبب مش بيسمّي الجدول: $why", why!!.contains("passages"))
    }

    @Test fun missingMetaIsNamed() {
        val why = KnowledgeSchema.verdict(fullTables, fullMeta - "norm_version", emptyList(), emptyList())
        assertTrue("السبب: $why", why != null && why!!.contains("norm_version"))
    }

    @Test fun aDisciplineWithoutItsSearchTableIsRejected() {
        val why = KnowledgeSchema.verdict(fullTables, fullMeta, listOf("sufism", "medicine"), emptyList())
        assertTrue("السبب: $why", why != null && why!!.contains("sufism"))
    }

    @Test fun aSearchTableWhoseRowidsDoNotMatchIsRejected() {
        val why = KnowledgeSchema.verdict(fullTables, fullMeta, emptyList(), listOf("fiqh"))
        assertTrue("السبب: $why", why != null && why!!.contains("fiqh"))
    }

    @Test fun theSixTablesTheCodeQueriesAreTheRequiredOnes() {
        assertEquals(listOf("meta", "disciplines", "items", "item_text", "passages", "df"), KnowledgeSchema.REQUIRED_TABLES)
        assertEquals(listOf("items", "passages", "built_at", "norm_version", "chunk"), KnowledgeSchema.META_KEYS)
    }

    @Test fun theLocalFilterDoesNotDropFtsHits() {
        /* الفلتر المحلي كان بيشيل أي مقطع FTS لاقاه لو النص مش فيه التوكن حرفيًا.
           القرار بقى لـFTS: مفيش continue على matched.isEmpty. */
        val src = java.io.File("app/src/main/java/com/builder/htmlapp/knowledge/KnowledgeStore.kt")
            .takeIf { it.exists() }
            ?: java.io.File("src/main/java/com/builder/htmlapp/knowledge/KnowledgeStore.kt")
        val text = src.readText()
        assertTrue("الفلتر لسه حاكم", !text.contains("if (matched.isEmpty()) continue"))
        assertTrue("مفيش شرح للقرار", text.contains("القرار بقى لـFTS"))
    }
}
