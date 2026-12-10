package com.builder.htmlapp.engine

/**
 * Compact screen rendering for the agent loop.
 *
 * Adapted from a11ypilot's ScreenSerializer (https://github.com/azizahmed45/a11ypilot,
 * Apache-2.0, commit 66bb271, file agent/ScreenSerializer.kt). Rewritten for Nova: the tree is
 * read through [DslNode] so the renderer is plain Kotlin and testable without Android, and
 * secret-looking text is masked here, before any model can see it. See third_party/a11ypilot.
 */
interface DslNode {
    val packageName: String?
    val className: String?
    val text: String?
    val contentDescription: String?
    val hint: String?
    val isPassword: Boolean
    val isVisible: Boolean
    val clickable: Boolean
    val editable: Boolean
    val scrollable: Boolean
    val checked: Boolean
    val enabled: Boolean
    val left: Int
    val top: Int
    val right: Int
    val bottom: Int
    val childCount: Int
    fun child(index: Int): DslNode?
}

object ScreenDsl {
    const val MAX_LINES = 200
    const val MAX_TEXT = 80
    const val MASK = "••••"

    private val secretRe = Regex(
        "(\\b(?:\\d[ -]?){13,19}\\b)|password|passcode|\\bpin\\b|\\botp\\b|cvv|cvc|api[ _-]?key|" +
            "secret|token|private key|seed phrase|recovery code|كلمة السر|كلمه السر|الرقم السري|" +
            "باسورد|رمز التحقق|كود التحقق",
        RegexOption.IGNORE_CASE
    )

    data class Rendered(
        val text: String,
        val nodes: List<DslNode>,
        val foregroundPackage: String,
        val truncated: Boolean,
        /**
         * Which read of the screen this is. The numbers in [text] only mean anything against the read
         * they came from, so a press carries this back and is refused if the screen has been read
         * again since. Zero means the caller did not number its reads.
         */
        val version: Long = 0L
    )

    fun render(
        root: DslNode?,
        screenW: Int,
        screenH: Int,
        maxLines: Int = MAX_LINES,
        maxText: Int = MAX_TEXT,
        version: Long = 0L
    ): Rendered {
        if (root == null) return Rendered("(no active window)", emptyList(), "", false, version)
        val pkg = root.packageName ?: "?"
        val nodes = ArrayList<DslNode>(64)
        val sb = StringBuilder()
        sb.append("foreground: ").append(pkg).append('\n')
        sb.append("screen: ").append(screenW).append('x').append(screenH).append('\n')
        var truncated = false

        fun emit(node: DslNode?, depth: Int) {
            if (node == null) return
            if (nodes.size >= maxLines) { truncated = true; return }
            if (!node.isVisible || !onScreen(node, screenW, screenH)) {
                for (i in 0 until node.childCount) {
                    if (nodes.size >= maxLines) { truncated = true; break }
                    emit(safeChild(node, i), depth)
                }
                return
            }
            val body = bodyText(node, maxText)
            val actionable = node.clickable || node.editable || node.scrollable || node.checked
            if (body.isEmpty() && !actionable) {
                for (i in 0 until node.childCount) {
                    if (nodes.size >= maxLines) { truncated = true; break }
                    emit(safeChild(node, i), depth)
                }
                return
            }
            val id = nodes.size
            nodes.add(node)
            sb.append(" ".repeat(depth.coerceAtMost(8)))
            sb.append('[').append(id).append("] ").append(shortClass(node.className))
            if (body.isNotEmpty()) sb.append(" \"").append(escape(body)).append('"')
            val hint = node.hint?.trim().orEmpty()
            if (hint.isNotEmpty() && !hint.equals(node.text?.trim(), ignoreCase = true)) {
                sb.append(" ?").append(if (node.isPassword) MASK else escape(clip(maskIfSecret(hint), maxText)))
            }
            val flags = buildString {
                if (node.checked) append('*')
                if (!node.enabled) append('!')
                if (node.editable) append('…')
                if (node.scrollable) append('↕')
            }
            if (flags.isNotEmpty()) sb.append(' ').append(flags)
            sb.append('\n')
            for (i in 0 until node.childCount) {
                    if (nodes.size >= maxLines) { truncated = true; break }
                    emit(safeChild(node, i), depth + 1)
                }
        }
        emit(root, 0)
        if (truncated) sb.append("(… tree truncated at ").append(nodes.size).append(" nodes)\n")
        return Rendered(sb.toString().trimEnd(), nodes, pkg, truncated, version)
    }

    // Accessibility trees can change between counting and reading children.
    // Skip stale child reads without logging exception messages or losing siblings.
    private fun safeChild(node: DslNode, index: Int): DslNode? = try {
        node.child(index)
    } catch (_: Exception) {
        null
    }

    /** True when the node's text looks like a secret or a card number and must never reach a model. */
    fun looksSensitive(text: String): Boolean = secretRe.containsMatchIn(text)

    private fun bodyText(node: DslNode, maxText: Int): String {
        if (node.isPassword) return MASK
        val t = node.text?.trim().orEmpty()
        if (t.isNotEmpty()) return clip(maskIfSecret(t), maxText)
        val d = node.contentDescription?.trim().orEmpty()
        if (d.isNotEmpty()) return clip(maskIfSecret(d), maxText)
        return ""
    }

    private fun maskIfSecret(text: String): String = if (looksSensitive(text)) MASK else text

    private fun clip(text: String, maxText: Int): String = if (text.length > maxText) text.substring(0, maxText) else text

    private fun escape(text: String): String = text.replace('\n', ' ').replace('"', '\'')

    private fun onScreen(node: DslNode, screenW: Int, screenH: Int): Boolean {
        if (node.right <= node.left || node.bottom <= node.top) return false
        if (screenW <= 0 || screenH <= 0) return true
        return node.right > 0 && node.bottom > 0 && node.left < screenW && node.top < screenH
    }

    private fun shortClass(name: String?): String {
        if (name.isNullOrEmpty()) return "View"
        val tail = name.substringAfterLast('.')
        return tail.removeSuffix("Compat").ifEmpty { "View" }
    }
}
