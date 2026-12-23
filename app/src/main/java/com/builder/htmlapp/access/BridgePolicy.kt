package com.builder.htmlapp.access

/**
 * The allowlist as data: which command shapes the bridge may run, how much each one can change, and
 * the one class of command it refuses before any pattern is looked at.
 *
 * Pure Kotlin, no Android types on purpose: every rule here is driven by a JVM test (and by a plain
 * kotlinc run), so the security-critical half of the bridge is provable without a phone.
 */
internal object BridgePolicy {

    /** How much a command can change, which is what the screen confirms before it runs. */
    enum class Risk { READ, CHANGE, DESTRUCTIVE }

    /** Settings keys the bridge may write, and the exact values each one accepts. */
    private val SETTINGS_VALUES = mapOf(
        "accessibility_enabled" to "0|1",
        "ui_night_mode" to "0|1|2",
        "adb_enabled" to "0|1",
        "adb_wifi_enabled" to "0|1",
        "development_settings_enabled" to "0|1",
        "vpn_enabled" to "0|1",
        "private_dns_mode" to "off|opportunistic|hostname",
        "screen_off_timeout" to "[0-9]{1,9}"
    )

    private class Rule(val pattern: Regex, val risk: Risk)

    /**
     * The exact shapes allowed. Anything else is refused before it reaches the shell, so a bug in the
     * page cannot turn this into a general shell.
     */
    private val RULES = listOf(
        Rule(Regex("^pm list packages( -[a-z0-9]+)*$"), Risk.READ),
        Rule(Regex("^pm list permissions( -[a-z0-9]+)*$"), Risk.READ),
        Rule(Regex("^pm grant [A-Za-z0-9_.]+ android\\.permission\\.[A-Z_0-9]+$"), Risk.CHANGE),
        Rule(Regex("^pm revoke [A-Za-z0-9_.]+ android\\.permission\\.[A-Z_0-9]+$"), Risk.CHANGE),
        Rule(Regex("^pm (enable|install-existing) [A-Za-z0-9_.]+$"), Risk.CHANGE),
        Rule(Regex("^pm (clear|disable-user|uninstall) [A-Za-z0-9_.]+$"), Risk.DESTRUCTIVE),
        Rule(Regex("^appops get [A-Za-z0-9_.]+( [A-Z_0-9]+)?$"), Risk.READ),
        Rule(Regex("^appops set [A-Za-z0-9_.]+ [A-Z_0-9]+ (allow|deny|ignore|default)$"), Risk.CHANGE),
        Rule(Regex("^appops reset [A-Za-z0-9_.]+( [A-Z_0-9]+)?$"), Risk.CHANGE),
        Rule(Regex("^dumpsys package( [A-Za-z0-9_.]+)?$"), Risk.READ),
        Rule(Regex("^dumpsys (activity|window|battery|meminfo|notification)$"), Risk.READ),
        Rule(Regex("^dumpsys deviceidle( [a-z]+)?$"), Risk.READ),
        Rule(Regex("^am start( -[a-z]+ [^ ]+)* -n [A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$"), Risk.CHANGE),
        Rule(Regex("^am start( -[a-z]+ [^ ]+)* -a android\\.intent\\.action\\.[A-Z_]+$"), Risk.CHANGE),
        Rule(Regex("^am force-stop [A-Za-z0-9_.]+$"), Risk.CHANGE),
        Rule(Regex("^settings get (system|secure|global) [A-Za-z0-9_.]+$"), Risk.READ),
        Rule(Regex("^cmd notification (allow_listener|disallow_listener) [A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$"), Risk.CHANGE),
        Rule(Regex("^input (tap|swipe|keyevent|text) [A-Za-z0-9 _.\\-]{1,80}$"), Risk.DESTRUCTIVE),
        Rule(Regex("^svc (power|data|wifi) [a-z]+$"), Risk.DESTRUCTIVE),
        Rule(Regex("^wm (size|density)$"), Risk.READ),
        Rule(Regex("^wm (size|density) [0-9]{3,5}x[0-9]{3,5}$"), Risk.CHANGE),
        Rule(Regex("^ls -l /sdcard/Android/data$"), Risk.READ),
        Rule(Regex("^id$"), Risk.READ),
        Rule(Regex("^getprop [A-Za-z0-9_.\\[\\]-]{1,60}$"), Risk.READ)
    )

    /** Characters that would let one allowed command become several. */
    private val SHELL_META = listOf(";", "&&", "|", "`", "$(", "\n")

    /**
     * Commands that can place a call, send a message or start a payment. Refused before the allowlist,
     * so no future rule can quietly open a money path. Package names are not touched: a `pm uninstall`
     * of an app with "sms" or "pay" in its name still runs.
     */
    private val MONEY = listOf(
        Regex("(?i)\\bussd\\b"),
        Regex("(?i)\\b(tel|sms|smsto|mailto|mms):"),
        Regex("(?i)android\\.intent\\.action\\.(CALL|DIAL|SEND|SENDTO)\\b")
    )

    private val SETTINGS_PUT = Regex("^settings put (system|secure|global) ([A-Za-z0-9_.]+) ([^ ]{1,60})$")

    fun moneyPath(command: String): Boolean = MONEY.any { it.containsMatchIn(command) }

    /** The risk of one command, or null when the bridge may not run it at all. */
    fun risk(command: String): Risk? {
        val c = command.trim()
        if (c.isEmpty() || c.length > 300) return null
        for (meta in SHELL_META) if (c.contains(meta)) return null
        if (moneyPath(c)) return null
        if (c.startsWith("settings put ")) return settingsRisk(c)
        return RULES.firstOrNull { it.pattern.matches(c) }?.risk
    }

    fun allowed(command: String): Boolean = risk(command) != null

    /** A settings write is allowed only for a named key and a value that key actually takes. */
    private fun settingsRisk(command: String): Risk? {
        val m = SETTINGS_PUT.matchEntire(command) ?: return null
        val key = m.groupValues[2]
        val value = m.groupValues[3]
        val accepted = SETTINGS_VALUES[key] ?: return null
        return if (Regex("^(" + accepted + ")$").matches(value)) Risk.CHANGE else null
    }
}
