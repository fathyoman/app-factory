package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * [backup_data] و[restore_data]: نفس اللي زر التصدير/الاستيراد في الإعدادات بيعمله، من الشات.
 *
 * المسار واحد ([Backups] → [AndroidBackup]) — مفيش نسخة تانية من التصدير، عشان الصيغة
 * ماتتفرّقش. والردود أرقام: اسم الملف وحجمه، أو دخل كام واتخطى كام وفشل إيه.
 */
object NativeBackupSkills {

    /** اللي الأدوات محتاجاه من مسار النسخ الاحتياطي. */
    interface Backups {
        /** اسم أحدث ملف تصدير في التنزيلات، أو null. */
        fun latestName(): String?

        /** بيصدّر ويرجّع (نجح؟، الكلام). */
        fun export(): Pair<Boolean, String>

        /** بيستورد أحدث ملف ويرجّع (نجح؟، الكلام). */
        fun restore(): Pair<Boolean, String>
    }

    fun build(enabled: Boolean, backups: Backups?): List<ToolSkill> {
        if (!enabled || backups == null) return emptyList()
        return listOf(
            object : ToolSkill {
                override val id: String = "backup_data"

                override val description: String
                    get() = "صدّر بيانات نوفا لملف في التنزيلات. مفيش وسايط."

                override fun risk(args: Map<String, String>): Risk = Risk.SAFE

                override fun execute(args: Map<String, String>): Pair<Boolean, String> =
                    try { backups.export() } catch (t: Throwable) {
                        false to ("التصدير وقع: " + (t.message ?: t.javaClass.simpleName))
                    }
            },
            object : ToolSkill {
                override val id: String = "restore_data"

                override val description: String
                    get() = "استورد أحدث ملف تصدير من التنزيلات. مفيش وسايط."

                override fun risk(args: Map<String, String>): Risk = Risk.SAFE

                override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                    /* الاستيراد بيكتب فوق بيانات فا، فبيمر من الكارت، والكارت بيقول اسم الملف
                       اللي هيتقرا + إن فيه نسخة احتياطية هتتاخد قبل الكتابة. */
                    val name = try { backups.latestName() } catch (t: Throwable) { null }
                        ?: return false to "مفيش ملف nova-export-*.json في التنزيلات، فمفيش حاجة أستوردها."
                    val card = PendingActions.create(
                        "استيراد بيانات",
                        "هقرا «" + name + "» وأكتب اللي فيه في المخزن الحالي. هاخد نسخة احتياطية " +
                            "من اللي عندك دلوقت قبل أي كتابة، ولو النسخة فشلت مش هكتب حاجة.",
                        System.currentTimeMillis()
                    ) {
                        try { backups.restore() } catch (t: Throwable) {
                            false to ("الاستيراد وقع: " + (t.message ?: t.javaClass.simpleName))
                        }
                    }
                    return false to ("مستني موافقتك: أستورد من «" + name + "»." +
                        "هاخد نسخة احتياطية من بياناتك الحالية الأول، وبعدها أكتب.\n" +
                        "دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
                }
            }
        )
    }

    fun ids(enabled: Boolean, backups: Backups?): List<String> = build(enabled, backups).map { it.id }
}
