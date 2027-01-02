package com.builder.htmlapp.nativeui

import java.util.concurrent.ConcurrentHashMap

/**
 * First rollout is deliberately read-only: agents can inspect and reason, but cannot send,
 * delete, purchase, change settings or write user data without a separate approval workflow.
 */
object AgentToolPolicy {
    val SAFE_TOOL_IDS: Set<String> = setOf(
        "list_notes", "list_tasks", "list_routines", "kb_search", "decision_search",
        "project_status", "recall_person", "upcoming_occasions", "asset_list",
        "time_report", "list_skills", "read_screen", "search_web", "web_fetch", "time",
        "capabilities", "task_report"
    )
}

/** One bounded runtime per app process, not one worker pool per chat tool call. */
object AgentFleetRuntimeRegistry {
    private val runtimes = ConcurrentHashMap<String, AgentFleetRuntime>()

    fun getOrCreate(key: String, create: () -> AgentFleetRuntime): AgentFleetRuntime =
        runtimes[key] ?: synchronized(this) {
            runtimes[key] ?: create().also { runtimes[key] = it }
        }
}
