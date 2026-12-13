package com.builder.htmlapp.outbox

import android.content.Context

class Outbox {
    data class Row(val id: Long, val state: String)
    fun get(id: Long): Row? = null
    companion object {
        @JvmStatic fun get(ctx: Context): Outbox = Outbox()
    }
}
