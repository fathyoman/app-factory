package com.builder.htmlapp.engine

/** Formats a non-active Android app window as read-only context, never as active tap targets. */
object SplitWindowContext {
    fun format(windowId: Int, packageName: String, bounds: String, renderedText: String): String {
        val namespaced = renderedText.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("[") && trimmed.indexOf("] ") > 1) {
                val end = trimmed.indexOf("] ")
                val localId = trimmed.substring(1, end)
                if (localId.all { it.isDigit() }) {
                    line.replaceFirst("[$localId]", "[W$windowId:$localId]")
                } else line
            } else line
        }
        return buildString {
            append("نافذة ثانوية للقراءة فقط — window=").append(windowId)
            append(" package=").append(packageName)
            append(" bounds=").append(bounds).append('\n')
            append("تنبيه: أرقام W").append(windowId)
                .append(" سياقية فقط وليست صالحة لأمر tap؛ لا تستخدمها كأرقام عناصر النافذة النشطة.\n")
            append(namespaced)
        }
    }
}
