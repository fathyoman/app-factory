package com.builder.htmlapp.engine

/**
 * Text front end for `/memory`: list, add, task, confirm, delete, clear.
 * The owner sees and controls everything. Secrets and money text are refused by PersonalMemory itself.
 * Clearing needs the word "yes".
 *
 * Anything the owner types here is his own statement, so it is stored confirmed. An entry the agent
 * saved on its own shows «مش متأكد» in the list and becomes confirmed with `/memory confirm <id>`
 * (or by saying the same thing again).
 */
object MemoryCommand {
    fun handle(arg: String, mem: PersonalMemory): String {
        val a = arg.trim()
        val lower = a.lowercase()
        return when {
            a.isEmpty() || lower == "list" -> mem.viewText()
            lower.startsWith("add ") -> add(mem, PersonalMemory.Kind.PREFERENCE, a.substring(4))
            lower.startsWith("task ") -> add(mem, PersonalMemory.Kind.TASK, a.substring(5))
            lower.startsWith("confirm ") -> {
                val id = a.substring(8).trim().removePrefix("#").toIntOrNull()
                if (id == null) "اكتب رقم الإدخال: /memory confirm 3"
                else if (mem.confirm(id)) "اتأكد #$id" else "مفيش إدخال بالرقم ده"
            }
            lower.startsWith("delete ") -> {
                /* الرقم لوحده بيمسح. لو المستخدم كتب النص كمان، المسح بيتثبت على النص:
                   مش بيمسح غير لو الإدخال لسه بنفس النص ده. */
                val rest = a.substring(7).trim().removePrefix("#")
                val id = rest.takeWhile { it.isDigit() }.toIntOrNull()
                val pin = rest.dropWhile { it.isDigit() }.trim()
                when {
                    id == null -> "اكتب رقم الإدخال: /memory delete 3"
                    pin.isNotEmpty() && !mem.deletePinned(id, pin) -> "مفيش إدخال بالرقم ده بنفس النص"
                    pin.isNotEmpty() -> "اتمسح #$id"
                    mem.delete(id) -> "اتمسح #$id"
                    else -> "مفيش إدخال بالرقم ده"
                }
            }
            lower == "clear yes" -> { mem.clear(); "الذاكرة اتمسحت كلها." }
            lower == "clear" -> "ده بيمسح كل الذاكرة. اكتب: /memory clear yes"
            else -> "/memory [list] | add نص | task نص | confirm رقم | delete رقم | clear yes"
        }
    }

    private fun add(mem: PersonalMemory, kind: PersonalMemory.Kind, text: String): String =
        when (val r = mem.add(kind, text)) {
            is PersonalMemory.Add.Ok -> "اتسجل #${r.id}"
            is PersonalMemory.Add.Refused -> "مش هحفظ: " + r.reason
        }
}
