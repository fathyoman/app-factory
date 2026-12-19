package com.builder.htmlapp.engine

import java.security.MessageDigest

/**
 * The ticket that proves an answer belongs to the question that was asked.
 *
 * A pending question used to be a number in a map: whoever could call the answer path with that
 * number could approve a send, a file write or a device command, and a question nobody answered
 * waited in the map for ever. The ticket fixes both: it carries the hash of the exact action (id,
 * resource and every argument the user was shown) and it expires.
 *
 * Pure: the clock arrives as a parameter, so both rules are provable on the JVM.
 */
object GateTicket {

    /** How long a question stays answerable. Long enough to read it, short enough to matter. */
    const val TTL_MS = 90_000L

    /** A ticket: which question, what it is about, and until when. */
    class Ticket(val id: String, val hash: String, val expiresAt: Long)

    /**
     * The hash of the action the user is being asked about. Same action and same arguments give the
     * same hash; a changed argument gives a different one, so an answer cannot be carried over to
     * another action that happens to reuse the number.
     */
    @JvmStatic
    fun hash(id: String, resource: String, args: Map<String, String>): String {
        val canonical = StringBuilder()
        canonical.append(id).append('\u0000').append(resource).append('\u0000')
        for (k in args.keys.sorted()) {
            canonical.append(k).append('=').append(args[k]).append('\u0001')
        }
        return digest(canonical.toString())
    }

    /** True while the ticket can still be answered. */
    @JvmStatic
    fun fresh(ticket: Ticket?, now: Long): Boolean = ticket != null && now < ticket.expiresAt

    /**
     * True when [token] is the ticket's hash and the ticket has not expired. Anything else - a
     * missing token, another action's token, an old one - is refused.
     */
    @JvmStatic
    fun accepts(ticket: Ticket?, token: String, now: Long): Boolean =
        fresh(ticket, now) && ticket != null && token.isNotEmpty() && token == ticket.hash

    /** SHA-256 of the canonical form, hex, first 32 characters: short enough to pass through a bridge. */
    private fun digest(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 16) hex.append('0')
            hex.append(Integer.toHexString(v))
        }
        return hex.substring(0, 32)
    }
}
