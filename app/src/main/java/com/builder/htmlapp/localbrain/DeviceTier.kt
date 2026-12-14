package com.builder.htmlapp.localbrain

/**
 * The device ladder: which on-device brain this phone runs, worked out from the phone's own
 * resources every time it is asked.
 *
 * There is no fixed budget in this file, on purpose. A number written here would be the wrong number
 * on the next phone: too small for a 12 GB device, and dangerous on a 4 GB one, where promising a
 * 2.5 GB model turns into a process kill. So a level says what it *needs* - free RAM, context, cores,
 * the sandbox it can carry - and the caller feeds it the live numbers. The same install therefore
 * runs the light brain on a busy 8 GB phone and the strong one on the same phone after a reboot, and
 * a stronger phone gets a stronger brain with one download instead of a new APK.
 *
 * Two rules keep that from becoming the old bug (one phone, two answers):
 *
 * 1. **[TierLevel.minTotalRamBytes] is physical.** A 4 GB phone cannot hold a 4 B model whatever is
 *    free right now, so it is the one hard ceiling - and it is a fact about the device, not a budget.
 * 2. **The live reading may move the level up and down inside that ceiling.** Free RAM falls and
 *    comes back; the level follows it, in both directions. [TierPlan.moved] says which way it went,
 *    so the screen can explain a change instead of looking possessed.
 *
 * The only number that is a floor rather than a preference is [RESERVE_BYTES]: storage this app never
 * fills, because a phone with no free space cannot write its own databases and starts failing in ways
 * that look like our bug. Everything above the floor is the owner's, spent when it is needed.
 */
object DeviceTier {

    /** Storage never taken: below this the phone's own writes start failing. A floor, not a budget. */
    const val RESERVE_BYTES = 1024L * 1024L * 1024L

    /** Share of the free-RAM reading a model may claim. The rest is the page, the UI and the OS. */
    const val RAM_SHARE_NORMAL = 0.90
    const val RAM_SHARE_LOW = 0.60
    const val RAM_SHARE_CRITICAL = 0.0

    /** What the system says about memory pressure right now (ActivityManager.onTrimMemory levels). */
    enum class Pressure { NORMAL, LOW, CRITICAL }

    /** How much of the phone a level is allowed to use for running code that is not the model. */
    enum class Sandbox(val label: String) {
        OFF("مقفول"),
        WASM("WASM"),
        WASM_AND_SHELL("WASM + شل")
    }

    /**
     * One rung. [pin] is the strongest brain on this rung; the lighter rungs stay available below it,
     * because a rung is a ceiling, not a single answer.
     */
    data class TierLevel(
        val id: String,
        val label: String,
        /** Physical floor: below this much total RAM the rung does not exist. Not a budget. */
        val minTotalRamBytes: Long,
        val pin: GgufPin,
        /** Context to open with, before any growth. */
        val openCtx: Int,
        /** The most context this rung asks for, whatever the engine would allow. */
        val maxCtx: Int,
        /** Cores the model gets, or 0 to keep [GgufEngine.defaultThreads]. */
        val threads: Int,
        val sandbox: Sandbox,
        /** How many local agents can hold a model at once on this rung. */
        val agentSlots: Int
    )

    val BASIC = TierLevel(
        id = "t0",
        label = "أساسي",
        minTotalRamBytes = 0L,
        pin = BrainPins.SMALL,
        openCtx = 2048,
        maxCtx = 3072,
        threads = 2,
        sandbox = Sandbox.WASM,
        agentSlots = 1
    )

    /** POCO C85 and its class: 8 GB, eight cores, 1.7 B in comfort and 4 B not at all. */
    val ECONOMY = TierLevel(
        id = "t1",
        label = "اقتصادي",
        minTotalRamBytes = 5_500_000_000L,
        pin = BrainPins.MEDIUM,
        openCtx = 2048,
        maxCtx = 6144,
        threads = 6,
        sandbox = Sandbox.WASM,
        agentSlots = 2
    )

    val MID = TierLevel(
        id = "t2",
        label = "متوسط",
        minTotalRamBytes = 9_500_000_000L,
        pin = BrainPins.POWER,
        openCtx = 2048,
        maxCtx = 6144,
        threads = 6,
        sandbox = Sandbox.WASM_AND_SHELL,
        agentSlots = 3
    )

    /**
     * The top rung. Same model pin as [MID] today because no larger brain has been measured to load
     * and answer; what it adds is the room to keep two models on disk and to run the bigger context
     * without eating the page. A second pin is one line here when it is measured, not a new build.
     */
    val HIGH = TierLevel(
        id = "t3",
        label = "عالي",
        minTotalRamBytes = 13_000_000_000L,
        pin = BrainPins.POWER,
        openCtx = 4096,
        maxCtx = 6144,
        threads = 6,
        sandbox = Sandbox.WASM_AND_SHELL,
        agentSlots = 4
    )

    /** Weakest first, so the walk down is a walk to safety. */
    val LEVELS: List<TierLevel> = listOf(BASIC, ECONOMY, MID, HIGH)

    fun byId(id: String?): TierLevel? {
        val k = id?.trim()?.lowercase().orEmpty()
        return LEVELS.firstOrNull { it.id == k }
    }

    /**
     * The strongest rung this phone could ever run, from what the phone *is*.
     *
     * A low-RAM device never gets above [BASIC], whatever its total says: Android itself has already
     * decided that phone cannot hold a big process, and arguing with it is how the app gets killed.
     */
    fun ceiling(facts: DeviceFacts, respectHeat: Boolean = true): TierLevel {
        if (facts.totalRamBytes <= 0L) return BASIC
        if (facts.lowRamDevice) return BASIC
        val physical = LEVELS.lastOrNull { facts.totalRamBytes >= it.minTotalRamBytes } ?: BASIC
        if (!respectHeat || !facts.thermalSevere()) return physical
        /* Heat takes a rung away the same way a small battery does, and the step is the phone's, not
           a preference: at SEVERE one rung goes, and at CRITICAL no rung above the smallest one is
           allowed at all. An unread thermal status (-1) is not heat and changes nothing. */
        if (facts.thermalCritical()) return BASIC
        val i = LEVELS.indexOf(physical)
        return LEVELS[maxOf(0, i - 1)]
    }

    /**
     * RAM a model may claim right now.
     *
     * [DeviceFacts.availRamBytes] is the OS's own "what a new process can have"; a share of it is what
     * a model may take without the page and the system paying for it. An unreadable reading is not
     * zero memory - it is an unknown - so it falls back to a share of total RAM, which is the same
     * conservative guess the context ceiling already makes.
     */
    fun usableRam(facts: DeviceFacts, pressure: Pressure = Pressure.NORMAL): Long {
        val share = when (pressure) {
            Pressure.NORMAL -> RAM_SHARE_NORMAL
            Pressure.LOW -> RAM_SHARE_LOW
            Pressure.CRITICAL -> RAM_SHARE_CRITICAL
        }
        if (share <= 0.0) return 0L
        val base = if (facts.ramKnown()) facts.availRamBytes
        else if (facts.totalRamBytes > 0L) (facts.totalRamBytes * 2 / 5)
        else 0L
        return (base * share).toLong()
    }

    /** Storage this app may write into: free space above the floor, never below zero. */
    fun usableStorage(facts: DeviceFacts): Long =
        if (facts.freeStorageBytes <= 0L) 0L else (facts.freeStorageBytes - RESERVE_BYTES).coerceAtLeast(0L)

    /**
     * The level to run, worked out now.
     *
     * Order of answers, each one a phone state rather than a preference:
     * 1. the strongest rung at or below the ceiling whose model fits [usableRam] and whose files fit
     *    [usableStorage];
     * 2. failing that, the strongest rung at or below the ceiling whose model is *already on disk*,
     *    because a file that is here runs paging from storage even when RAM is short;
     * 3. failing that, the weakest rung, with the download offered - never a level that cannot run.
     *
     * [previousPin] is the tier that was running before this call. It is not an input to the choice;
     * it is what makes "it moved up" or "it moved down" sayable.
     */
    fun plan(
        facts: DeviceFacts,
        pressure: Pressure = Pressure.NORMAL,
        override: String? = null,
        installed: (GgufPin) -> Boolean = { false },
        previousPin: String? = null
    ): TierPlan {
        val ceil = ceiling(facts)
        val ram = usableRam(facts, pressure)
        val storage = usableStorage(facts)
        val notes = ArrayList<String>()

        val ceilIndex = LEVELS.indexOf(ceil).coerceAtLeast(0)
        val candidates = LEVELS.subList(0, ceilIndex + 1)

        /* The rung the phone could run right now: the strongest one whose model fits both the RAM
           share and the storage above the floor. When none fits both, the strongest whose file is
           already here still runs - the weights are mmapped, so a short-of-RAM phone pages them in
           and answers slower instead of not answering. */
        val fitsBoth = candidates.lastOrNull { level ->
            ram >= level.pin.needFreeRamBytes && storage >= level.pin.needDiskBytes()
        }
        /* Under critical pressure nothing is chosen by "the file is here" either: paging a model in
           from storage is exactly what gets the process killed when the system is already out of
           memory, so the plan closes the model instead of pretending the file makes it safe. */
        val closed = pressure == Pressure.CRITICAL || facts.thermalCritical()
        val fitsOnDisk = if (closed) null
        else candidates.lastOrNull { installed(it.pin) && storage >= it.pin.needDiskBytes() }
        val chosen = fitsBoth ?: fitsOnDisk ?: BASIC

        /* What is actually on disk decides what runs. The rung may be the 4B and the file the 1.7B:
           that is the normal state right after a phone upgrade, and it has to read as "download the
           4B" rather than as a plan that names a file which is not there. */
        val here = if (closed) emptyList() else candidates.filter { installed(it.pin) }
        val installedNow = !closed && installed(chosen.pin)
        val fallbackLevel = if (installedNow) null else here.lastOrNull { it.id != chosen.id }
        val effectiveTier = when {
            installedNow -> chosen.pin.tier
            fallbackLevel != null -> fallbackLevel.pin.tier
            else -> chosen.pin.tier
        }

        if (fitsBoth == null && fitsOnDisk != null) {
            notes.add("الرام الفاضية مش كفاية للمستوى الأعلى، فبيرد من الملف اللي على المساحة (أبطأ).")
        }
        if (chosen.id != ceil.id) {
            notes.add("الجهاز ده سقفه " + ceil.label + "، واللي شغال دلوقتي " + chosen.label + ".")
        }
        if (!facts.ramKnown()) {
            notes.add("قراية الرام فشلت، فالمستوى محسوب من إجمالي الرام (تحفّظ).")
        }
        if (facts.thermalCritical()) {
            notes.add("الجهاز سخن جدًا دلوقتي: الموديل بيتقفل لحد ما يبرد، مش هيشتغل ببطء.")
        } else if (facts.thermalSevere()) {
            notes.add("الجهاز سخن، فنزلنا مستوى واحد عشان الرد ميولّعش الموبايل أكتر.")
        }
        if (pressure != Pressure.NORMAL) {
            notes.add(
                if (pressure == Pressure.CRITICAL) "النظام تحت ضغط ذاكرة شديد: الموديل بيتقفل."
                else "النظام تحت ضغط ذاكرة: المستوى نزل والكومة اتقصّت."
            )
        }
        val over = byId(override)
        if (over != null && over.id != chosen.id) {
            notes.add("اختيارك " + over.label + " مش ممكن على الموارد الحالية، فاشتغلنا " + chosen.label + ".")
        }

        /* The context is the rung's, capped by what the RAM reading allows: growing it on a phone
           that is short of memory does not just slow the reply, it can have the process killed. */
        val ceilingCtx = ContextBudget.ceiling(if (facts.ramKnown()) facts.availRamBytes else -1L)
        val openCtx = minOf(chosen.openCtx, chosen.maxCtx, maxOf(GgufEngine.N_CTX, ceilingCtx))
        val maxCtx = minOf(chosen.maxCtx, maxOf(openCtx, ceilingCtx))

        if (!installedNow) {
            notes.add(
                "الموديل " + chosen.pin.model + " (" + chosen.pin.diskLabel() + ") لسه مش منزّل" +
                    (if (fallbackLevel != null) "، فهيرد بـ" + fallbackLevel.pin.model + " لحد ما ينزل." else ".")
            )
        }
        val upgrade = if (installedNow || closed) null else chosen.pin
        if (upgrade != null) {
            val short = shortfallBytes(facts, upgrade)
            if (short > 0L) {
                notes.add("ناقص " + BrainPins.sizeLabel(short) + " مساحة عشان " + upgrade.model + " ينزل.")
            }
        }

        val sandbox = sandboxFor(chosen, facts, storage)
        if (sandbox != chosen.sandbox) {
            notes.add("بيئة التشغيل مقفولة دلوقتي: المساحة الفاضية مش كفاية.")
        }

        return TierPlan(
            level = chosen,
            ceilingLevel = ceil,
            pin = chosen.pin,
            installed = installedNow,
            fallback = fallbackLevel?.pin,
            openCtx = openCtx,
            maxCtx = maxCtx,
            threads = if (chosen.threads > 0) chosen.threads else GgufEngine.defaultThreads(),
            ramBudgetBytes = ram,
            storageUsableBytes = storage,
            sandbox = sandbox,
            agentSlots = chosen.agentSlots,
            upgrade = upgrade,
            closed = closed,
            moved = moved(previousPin, effectiveTier),
            fingerprint = facts.fingerprint(),
            notes = notes
        )
    }

    /**
     * The sandbox a rung gets, after the phone has had its say: WASM needs a couple of megabytes,
     * a shell with a rootfs needs gigabytes. Both are off when the floor would be eaten.
     */
    fun sandboxFor(level: TierLevel, facts: DeviceFacts, usableStorage: Long = usableStorage(facts)): Sandbox {
        val wasm = 64L * 1024L * 1024L
        val shell = 3L * 1024L * 1024L * 1024L
        return when (level.sandbox) {
            Sandbox.OFF -> Sandbox.OFF
            Sandbox.WASM -> if (usableStorage >= wasm) Sandbox.WASM else Sandbox.OFF
            Sandbox.WASM_AND_SHELL -> when {
                usableStorage >= shell -> Sandbox.WASM_AND_SHELL
                usableStorage >= wasm -> Sandbox.WASM
                else -> Sandbox.OFF
            }
        }
    }

    /**
     * Memory pressure from an ActivityManager trim level, so the caller does not have to remember
     * which numbers mean what: RUNNING_MODERATE (5) and RUNNING_LOW (10) are [Pressure.LOW],
     * RUNNING_CRITICAL (15) and COMPLETE (80) are [Pressure.CRITICAL].
     */
    fun pressureFromTrim(level: Int): Pressure = when {
        level >= 15 -> Pressure.CRITICAL
        level >= 5 -> Pressure.LOW
        else -> Pressure.NORMAL
    }

    /** Bytes still missing before [pin] can be downloaded here, after the reserve floor. */
    fun shortfallBytes(facts: DeviceFacts, pin: GgufPin): Long =
        (pin.needDiskBytes() - usableStorage(facts)).coerceAtLeast(0L)

    /** Which way the level moved since the last reading, for the line that has to explain it. */
    fun moved(previousPin: String?, nowTier: String): String {
        val prev = previousPin?.trim()?.lowercase().orEmpty()
        if (prev.isEmpty() || prev == nowTier) return "same"
        val a = BrainPins.byTier(prev) ?: return "same"
        val b = BrainPins.byTier(nowTier) ?: return "same"
        return if (b.bytes > a.bytes) "up" else "down"
    }

    /**
     * Whether the phone itself changed, as opposed to its free memory moving.
     *
     * A fresh install on a new phone, or a restore onto one, is what this answers: the settled part of
     * [DeviceFacts.fingerprint] differs from the one stored at the last launch.
     */
    fun deviceChanged(storedFingerprint: String?, facts: DeviceFacts): Boolean {
        val s = storedFingerprint?.trim().orEmpty()
        if (s.isEmpty()) return false
        return s != facts.fingerprint()
    }
}

/**
 * The answer [DeviceTier.plan] gives: what runs now, on which rung, with how much room, and why.
 *
 * [notes] are Arabic lines the screen can print as they are; every one of them is a phone state, so
 * the owner reads why the level moved instead of finding a different model with no explanation.
 */
data class TierPlan(
    val level: DeviceTier.TierLevel,
    val ceilingLevel: DeviceTier.TierLevel,
    /** The model this rung should run. [installed] says whether its file is actually here. */
    val pin: GgufPin,
    val installed: Boolean,
    /** The strongest model that is here and can run while [pin] is missing, or null. */
    val fallback: GgufPin?,
    val openCtx: Int,
    val maxCtx: Int,
    val threads: Int,
    /** RAM this plan assumes it may use, from the live reading. Zero means the system is out of it. */
    val ramBudgetBytes: Long,
    /** Free storage above the floor, at the moment of the reading. */
    val storageUsableBytes: Long,
    val sandbox: DeviceTier.Sandbox,
    val agentSlots: Int,
    /** A stronger brain this phone allows and does not have yet, or null. */
    val upgrade: GgufPin?,
    /** True when the system is out of memory: no model is loaded, and the engine should let go of it. */
    val closed: Boolean,
    /** "up", "down" or "same" against the tier that ran before. */
    val moved: String,
    val fingerprint: String,
    val notes: List<String>
) {
    /** The model that answers right now: the pinned one when its file is here, else the fallback. */
    fun runningTier(): String = if (installed) pin.tier else (fallback?.tier ?: pin.tier)

    /** The level id and the tier that answers, for a log line: "t1/1.7b". */
    fun tag(): String = level.id + "/" + runningTier()

    fun json(): String {
        val sb = StringBuilder("{")
        sb.append("\"level\":\"").append(DeviceFacts.esc(level.id)).append("\",")
        sb.append("\"levelLabel\":\"").append(DeviceFacts.esc(level.label)).append("\",")
        sb.append("\"ceiling\":\"").append(DeviceFacts.esc(ceilingLevel.id)).append("\",")
        sb.append("\"ceilingLabel\":\"").append(DeviceFacts.esc(ceilingLevel.label)).append("\",")
        sb.append("\"tier\":\"").append(DeviceFacts.esc(pin.tier)).append("\",")
        sb.append("\"installed\":").append(installed).append(',')
        sb.append("\"runningTier\":\"").append(DeviceFacts.esc(runningTier())).append("\",")
        sb.append("\"model\":\"").append(DeviceFacts.esc(pin.model)).append("\",")
        sb.append("\"openCtx\":").append(openCtx).append(',')
        sb.append("\"maxCtx\":").append(maxCtx).append(',')
        sb.append("\"threads\":").append(threads).append(',')
        sb.append("\"ramBudgetMb\":").append(ramBudgetBytes / DeviceFacts.MIB).append(',')
        sb.append("\"storageUsableMb\":").append(storageUsableBytes / DeviceFacts.MIB).append(',')
        sb.append("\"sandbox\":\"").append(sandbox.name).append("\",")
        sb.append("\"agentSlots\":").append(agentSlots).append(',')
        sb.append("\"closed\":").append(closed).append(',')
        sb.append("\"moved\":\"").append(DeviceFacts.esc(moved)).append("\",")
        sb.append("\"fingerprint\":\"").append(DeviceFacts.esc(fingerprint)).append("\",")
        sb.append("\"upgrade\":")
        if (upgrade == null) sb.append("null") else sb.append('"').append(DeviceFacts.esc(upgrade.tier)).append('"')
        sb.append(",\"notes\":[")
        notes.forEachIndexed { i, n ->
            if (i > 0) sb.append(',')
            sb.append('"').append(DeviceFacts.esc(n)).append('"')
        }
        sb.append("]}")
        return sb.toString()
    }
}
