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
        /* read_screen وsearch_web وweb_fetch كانوا هنا ومش موجودين كأدوات نيتف: وكيل بيتعمل
           بيهم بس كان بيموت وقت التشغيل. اللي مش موجود ما يتعلنش. */
        "time_report", "list_skills", "time",
        "capabilities", "task_report", "time", "battery", "storage", "ram", "nova_status",
        "remember", "device_info", "check_engine", "day_digest", "storage_scan", "list_apps",
        "calc", "stats_summary", "monte_carlo", "redact_text", "secret_scan", "compare_text", "link_check"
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
