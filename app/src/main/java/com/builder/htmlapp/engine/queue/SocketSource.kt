package com.builder.htmlapp.engine.queue

import org.json.JSONObject

/** البلاغ لمين: البولينج بيبعته HTTP، والسوكت بيبعته على نفس الاتصال. */
interface CommandSink {
    fun report(id: Long, ok: Boolean, output: String): Boolean
}

/**
 * السوكت: المصدر الأساسي للأوامر.
 *
 * البوت بيبعت الأمر على الاتصال المفتوح، فمفيش سؤال كل شوية: الاتصال واحد، والخيط واقف في
 * [WsLink.read] مستني. ده أرخص في البطارية من ١٤٤٠ طلب في اليوم.
 *
 * اللي بيحصل لما يقع:
 *  - الاتصال بيتقفل، واللفة دي بترجع من البولينج (fallback)، فاللي في الطابور مايضيعش.
 *  - إعادة الاتصال بانتظار مضاعف: ثانية، ثانيتين، أربعة… لحد دقيقة. النجاح بيرجّع الانتظار لأوله.
 *
 * والبلاغ: على السوكت لو مفتوح، ومعاه استنى ack. لو مفيش ack (أو السوكت وقع في نص البلاغ)
 * بيتبعت HTTP على /result. الاتنين ممكن يحصلوا مع بعض لو الـack ضاع — السيرفر بيشيل الأمر
 * أول ما يوصل، فالتكرار مش بيضر، والضياع بيضر.
 */
class SocketSource(
    private val open: () -> WsLink,
    private val client: CommandQueueClient,
    private val fallback: CommandSource,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val alive: () -> Boolean = { true },
    private val log: (String) -> Unit = {}
) : CommandSource, CommandSink {

    @Volatile
    private var link: WsLink? = null

    private var retryAt = 0L
    private var backoff = MIN_BACKOFF

    /** أمر وصل في نص البلاغ: بيتسلّم في اللفة اللي بعده بدل ما يضيع. */
    private var held: CommandQueueClient.Pending? = null

    /** حالة مقروءة للشاشة: «سوكت» أو «سوكت وقع، بولينج». */
    @Volatile
    var state: String = "متوقف"
        private set

    override fun next(): CommandQueueClient.Pending {
        if (!alive()) return CommandQueueClient.Pending.Failed("متوقف")
        held?.let {
            held = null
            return it
        }
        val l = link ?: connect() ?: return fallbackOrStop()
        return try {
            pump(l)
        } catch (t: Throwable) {
            drop(t)
            fallbackOrStop()
        }
    }

    /** بيقرا لحد ما يلاقي أمر. القراءة نفسها هي الانتظار، فمفيش لف على الفاضي. */
    private fun pump(l: WsLink): CommandQueueClient.Pending {
        var odd = 0
        while (true) {
            val f = l.read()
            when (f.opcode) {
                WsFrame.PING -> l.write(WsFrame.pong(f.payload))
                WsFrame.PONG -> Unit
                WsFrame.CLOSE -> {
                    drop(IllegalStateException("السيرفر قفل السوكت"))
                    return fallbackOrStop()
                }
                WsFrame.TEXT, WsFrame.BINARY -> {
                    val o = json(f)
                    /* keepalive البوت إطار نص فيه type=ping (مش ping بتاع الـRFC): بيرد عليه
                       pong، وإلا السيرفر بيقفل الاتصال اللي شكله ساكت. */
                    if (o != null && o.optString("type") == "ping") {
                        l.write(WsFrame.text(PONG_JSON))
                        continue
                    }
                    val p = commandOf(o)
                    if (p is CommandQueueClient.Pending.One || p is CommandQueueClient.Pending.Unauthorized ||
                        p is CommandQueueClient.Pending.Failed
                    ) {
                        state = "سوكت"
                        return p
                    }
                    /* إطار مش أمر (ack أو تحية): بنكمل. السقف بيمنع لف مالهوش آخر لو السيرفر
                       بقى يبعت إطارات مش مفهومة. */
                    odd++
                    if (odd >= MAX_ODD_FRAMES) return CommandQueueClient.Pending.Empty
                }
                else -> Unit
            }
        }
    }

    /** البولينج لو لسه شغالين. بعد الوقوف مفيش طلب شبكة زيادة. */
    private fun fallbackOrStop(): CommandQueueClient.Pending =
        if (alive()) fallback.next() else CommandQueueClient.Pending.Failed("متوقف")

    override fun report(id: Long, ok: Boolean, output: String): Boolean {
        val l = link
        if (l == null) return client.result(id, ok, output)
        try {
            l.write(WsFrame.text(resultJson(id, ok, output)))
            for (i in 0 until ACK_FRAMES) {
                val f = l.read()
                when (f.opcode) {
                    WsFrame.PING -> l.write(WsFrame.pong(f.payload))
                    WsFrame.CLOSE -> {
                        drop(IllegalStateException("السوكت قفل وسط البلاغ"))
                        return client.result(id, ok, output)
                    }
                    WsFrame.TEXT, WsFrame.BINARY -> {
                        val o = json(f)
                        if (o != null && o.optString("type") == "ping") {
                            l.write(WsFrame.text(PONG_JSON))
                            continue
                        }
                        if (o != null && o.optString("type") == "ack" && o.optLong("id", -1L) == id) return true
                        val p = commandOf(o)
                        if (p is CommandQueueClient.Pending.One) held = p
                    }
                    else -> Unit
                }
            }
        } catch (t: Throwable) {
            drop(t)
        }
        return client.result(id, ok, output)
    }

    fun close() {
        try { link?.close() } catch (_: Throwable) {}
        link = null
        state = "متوقف"
    }

    /** إطار من السيرفر → أمر، أو null لو مش أمر. */
    fun commandOf(o: JSONObject?): CommandQueueClient.Pending? {
        if (o == null) return null
        when (o.optString("type", "")) {
            "command" -> {
                val body = o.optJSONObject("command") ?: return CommandQueueClient.Pending.Failed("أمر من غير جسم")
                val cmd = CommandQueueClient.parseCommand(body)
                    ?: return CommandQueueClient.Pending.Failed("أمر من غير رقم أو نص")
                return CommandQueueClient.Pending.One(cmd)
            }
            "unauthorized" -> return CommandQueueClient.Pending.Unauthorized(o.optString("error", "unauthorized"))
            else -> return null
        }
    }

    fun resultJson(id: Long, ok: Boolean, output: String): String = JSONObject()
        .put("type", "result")
        .put("id", id)
        .put("ok", ok)
        .put("output", output.take(CommandQueueClient.OUTPUT_CAP))
        .toString()

    private fun json(f: WsFrame): JSONObject? = try {
        JSONObject(f.text())
    } catch (t: Throwable) {
        null
    }

    private fun connect(): WsLink? {
        val now = clock()
        if (now < retryAt) return null
        return try {
            val l = open()
            l.connect()
            link = l
            backoff = MIN_BACKOFF
            retryAt = 0L
            state = "سوكت"
            log("socket: متصل")
            l
        } catch (t: Throwable) {
            state = "سوكت وقع، بولينج"
            log("socket: " + (t.message ?: t.javaClass.simpleName))
            retryAt = now + backoff
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
            null
        }
    }

    private fun drop(t: Throwable) {
        try { link?.close() } catch (_: Throwable) {}
        link = null
        state = "سوكت وقع، بولينج"
        log("socket dropped: " + (t.message ?: t.javaClass.simpleName))
        retryAt = clock() + backoff
        backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
    }

    companion object {
        const val MIN_BACKOFF = 1_000L
        const val MAX_BACKOFF = 60_000L

        /** إطارات مش مفهومة ورا بعض: بعدهم بنرجع «مفيش أمر» بدل لف مالهوش آخر. */
        const val MAX_ODD_FRAMES = 20

        /** استنى ack على البلاغ: السيرفر بيرد على طول، فالسقف ده للتستات وللرد الضايع. */
        const val ACK_FRAMES = 5

        /** الرد على keepalive البوت، بالشكل اللي العقد بيقوله. */
        const val PONG_JSON = "{\"type\":\"pong\"}"
    }
}
