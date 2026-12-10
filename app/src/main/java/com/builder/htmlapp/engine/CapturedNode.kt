package com.builder.htmlapp.engine

/**
 * One accessibility node flattened to plain values, at the Nova level.
 *
 * Nova's own accessibility service produces these, so anything else in Nova that wants to read
 * the screen (the share button today, a skill or the agent tomorrow) can take the same list
 * without depending on a feature module. No Android types and no share types in here on purpose:
 * it has to stay readable from a plain JVM test.
 */
data class CapturedNode(
    val text: String,
    val className: String = "",
    val viewId: String = "",
    val clickable: Boolean = false,
    val top: Int = 0
)
