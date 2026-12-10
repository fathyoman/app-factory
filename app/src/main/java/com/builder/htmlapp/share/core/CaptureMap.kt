package com.builder.htmlapp.share.core

import com.builder.htmlapp.engine.CapturedNode as EngineNode

/**
 * The one place a Nova-level capture becomes a share-module capture.
 *
 * Nova's accessibility service returns [EngineNode] because the screen belongs to Nova, not to
 * the share button. The share module keeps its own node type so the picker and the excerpt stay
 * pure Kotlin, and this object does the crossing: no other share file may take an engine node.
 */
object CaptureMap {

    /** The screen as the share module sees it: which app it came from, and what was on it. */
    data class Capture(val sourcePackage: String, val nodes: List<CapturedNode>)

    fun node(node: EngineNode): CapturedNode = CapturedNode(
        text = node.text,
        className = node.className,
        viewId = node.viewId,
        clickable = node.clickable,
        top = node.top
    )

    fun nodes(nodes: List<EngineNode>): List<CapturedNode> = nodes.map { node(it) }

    fun capture(sourcePackage: String, nodes: List<EngineNode>): Capture =
        Capture(sourcePackage, nodes(nodes))
}
