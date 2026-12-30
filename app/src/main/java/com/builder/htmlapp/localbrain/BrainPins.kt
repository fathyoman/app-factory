package com.builder.htmlapp.localbrain

/**
 * One downloadable on-device brain: a single GGUF file on Hugging Face, pinned by repo revision,
 * byte size and sha256, with the RAM it needs at inference and the disk it needs to download.
 *
 * Sizes and hashes were read from the Hugging Face API on 2026-12-10, not from memory:
 *   unsloth/Qwen3-0.6B-GGUF @ 50968a4468ef4233ed78cd7c3de230dd1d61a56b
 *     Qwen3-0.6B-Q4_K_M.gguf             396_705_472 B  ac2d9771…524a
 *   unsloth/Qwen3-1.7B-GGUF @ d7f544eead698dbd1f15126ef60b45a1e1933222
 *     Qwen3-1.7B-Q4_K_M.gguf           1_107_409_472 B  b139949c…1897
 *   unsloth/Qwen3-4B-Instruct-2507-GGUF @ a06e946bb6b655725eafa393f4a9745d460374c9
 *     Qwen3-4B-Instruct-2507-Q4_K_M.gguf 2_497_281_120 B  3605803b…e597
 *
 * The Qwen files and Jais 3 are Apache-2.0 and ungated, so no token is needed. The official Qwen/Qwen3-*-GGUF repos
 * carry only Q8_0, which is why the pins name unsloth's repos: "Qwen's" repo would 404 for these quants.
 *
 * Why the strong tier is the 2507 refresh rather than base Qwen3-4B: it is the same family and the same
 * ChatML template, and its model card reports the multilingual step up (MMLU-ProX 49.6 -> 61.6,
 * INCLUDE 53.8 -> 60.1 against Qwen3-4B non-thinking). Those are the card's own numbers, not a claim of
 * mine about Egyptian Arabic. It is also non-thinking only, which matches how Nova runs the smaller tiers.
 *
 * The revision is the commit, not "main", so the bytes behind a pin cannot change under it.
 */
data class GgufPin(
    val tier: String,
    val label: String,
    val model: String,
    val repo: String,
    val revision: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    /** Free RAM this tier needs at inference, as decided for the phone class it targets. */
    val needFreeRamBytes: Long,
    /**
     * Free storage demanded before the download starts, stated on the button before it begins.
     *
     * Never below the file plus 20 percent, which is the margin ModelDownloader states for its own
     * default: the download writes one .part, verifies it and renames it, and a re-download over a bad
     * copy holds the .part and the old file at once. A number under that margin makes the button say
     * there is room when the write will run out of it.
     */
    val needFreeDiskBytes: Long
) {
    fun url(): String = "https://${BrainPins.HOST}/$repo/resolve/$revision/$file"

    fun sizeMatches(bytesOnDisk: Long): Boolean = bytesOnDisk == bytes

    /** Free space the download needs: the pinned demand, which is above the file for the part file. */
    fun needDiskBytes(): Long = needFreeDiskBytes

    fun sizeLabel(): String = BrainPins.sizeLabel(bytes)

    fun diskLabel(): String = BrainPins.sizeLabel(needDiskBytes())

    fun ramLabel(): String = BrainPins.sizeLabel(needFreeRamBytes)

    fun shortHash(): String = sha256.take(8)
}

/**
 * The tier that was picked, why, and what the phone would have picked if every tier were installed.
 *
 * [wanted] is set only when it differs from [pin]: that is the sentence the screen needs, "it wanted
 * the strong tier and its file is not here, so it is running the light one".
 */
data class TierChoice(
    val pin: GgufPin,
    val reason: String,
    val wanted: GgufPin?,
    val installed: Boolean
)

object BrainPins {
    const val HOST = "huggingface.co"

    const val REASON_PINNED = "pinned"
    const val REASON_INSTALLED = "installed"
    const val REASON_INSTALLED_FALLBACK = "installed-fallback"
    const val REASON_INSTALLED_SLOW = "installed-slow"
    const val REASON_NOTHING_INSTALLED = "nothing-installed"
    const val TIER_SMALL = "0.6b"
    const val TIER_MEDIUM = "1.7b"
    const val TIER_POWER = "4b"
    const val TIER_JAIS = "jais3-0.9b"


    /** خفيف: a mid phone. */
    val SMALL = GgufPin(
        tier = TIER_SMALL,
        label = "خفيف",
        model = "Qwen3-0.6B",
        repo = "unsloth/Qwen3-0.6B-GGUF",
        revision = "50968a4468ef4233ed78cd7c3de230dd1d61a56b",
        file = "Qwen3-0.6B-Q4_K_M.gguf",
        bytes = 396_705_472L,
        sha256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
        needFreeRamBytes = 900_000_000L,
        needFreeDiskBytes = 700_000_000L
    )

    /** متوسط: the model the build already carried. */
    val MEDIUM = GgufPin(
        tier = TIER_MEDIUM,
        label = "متوسط",
        model = "Qwen3-1.7B",
        repo = "unsloth/Qwen3-1.7B-GGUF",
        revision = "d7f544eead698dbd1f15126ef60b45a1e1933222",
        file = "Qwen3-1.7B-Q4_K_M.gguf",
        bytes = 1_107_409_472L,
        sha256 = "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897",
        needFreeRamBytes = 2_200_000_000L,
        needFreeDiskBytes = 1_800_000_000L
    )

    /**
     * قوي: for a phone with 8 GB or more and 5 GB free.
     *
     * The pin asked for was IFM/Jais-3-3.7B-GGUF (Arabic-first, 3,156,606,176 B). Jais-3 needs a
     * llama.cpp that carries its architecture, and this box has no NDK, so the shim could not be built
     * and the file could not be loaded or asked a single Arabic question here. The rule was: confirm it
     * loads and answers before it goes in the tree, otherwise use the documented fallback. So this is
     * the fallback: Qwen3-4B-Instruct-2507, same family and template as the two smaller tiers, 2507's
     * multilingual step up on its own card (MMLU-ProX 49.6 -> 61.6). Its Arabic is unmeasured by us.
     * Swapping in Jais-3 is one pin here plus the llama.cpp commit, once a build can test it.
     */
    val POWER = GgufPin(
        tier = TIER_POWER,
        label = "قوي",
        model = "Qwen3-4B-Instruct-2507",
        repo = "unsloth/Qwen3-4B-Instruct-2507-GGUF",
        revision = "a06e946bb6b655725eafa393f4a9745d460374c9",
        file = "Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
        bytes = 2_497_281_120L,
        sha256 = "3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597",
        needFreeRamBytes = 6_000_000_000L,
        needFreeDiskBytes = 5_000_000_000L
    )

    /**
     * عربي قوي: Jais 3 0.9B Q6_K. The file and checksum are pinned to the commit that added
     * this exact quant to IFM's official GGUF repository. Its K2 Horizon template is handled
     * by the Android llama-common Jinja bridge.
     *
     * The 1.25 GB runtime budget is a conservative floor for the 887 MB mmap weights,
     * 2K context, compute buffers and Android headroom; it is not the file size.
     */
    val JAIS = GgufPin(
        tier = TIER_JAIS,
        label = "عربي قوي",
        model = "Jais-3-0.9B",
        repo = "IFM/Jais-3-0.9B-GGUF",
        revision = "00efa11f5eafe697d5b148cc9365b40745f4a68d",
        file = "Jais-3-0.9B-Q6_K.gguf",
        bytes = 887_496_192L,
        sha256 = "429457c691b8a3c7b1dcdfb611e5c589bfe8786a81c2a1e9af1e1d85c3afee25",
        needFreeRamBytes = 1_250_000_000L,
        needFreeDiskBytes = 1_100_000_000L
    )

    /**
     * Strongest first, so the first fit is the best the phone can carry.
     *
     * Jais 3 comes after the small tier on purpose (31 December): its K2 Horizon prompt goes through
     * the Jinja bridge, and that bridge has been compiled but never answered a question on a phone.
     * A tier that has not answered yet must not be the one picked on its own on a phone that has a
     * smaller tier already working. It is still in the list, so choosing it by hand works.
     */
    val ALL: List<GgufPin> = listOf(POWER, MEDIUM, SMALL, JAIS)

    /**
     * The download target is the owner's choice, even while a smaller installed tier answers.
     *
     * [pick] answers "what runs", and with the chosen file missing that is the installed fallback.
     * Using it as the download target meant choosing the 4B and downloading the 0.6B again, so the
     * choice could never be installed. Nothing chosen means the automatic pick stands.
     */
    fun downloadTarget(override: String?, automatic: GgufPin, pins: List<GgufPin> = ALL): GgufPin =
        byTier(override, pins) ?: automatic

    /** Fits the free RAM it needs right now. */
    const val RAM_FITS = "fits"

    /** Above the free RAM right now: not this session unless memory is freed first. */
    const val RAM_SHORT = "short"

    /** Above the phone's whole RAM: it cannot run on this phone at all, whatever is freed. */
    const val RAM_NEVER = "never"

    /** الرام مش مقاسة (موديل من غير رقم مقاس، أو قراءة فاشلة): تحذير وسماح، مش منع. */
    const val RAM_UNKNOWN = "unknown"

    /**
     * What to tell the owner about a tier on this phone, in three cases that are not one case.
     *
     * The old line said a tier above free RAM "runs from the file and answers slower", which is true
     * for a small gap and false for a 4B against a 2 GB phone: mmapping does not conjure 6 GB. So the
     * tiers are separated by the number itself, and the screen can say "not on this phone" instead of
     * promising a slower answer that never comes.
     */
    fun ramVerdict(
        pin: GgufPin,
        freeRamBytes: Long,
        totalRamBytes: Long,
        file: java.io.File? = null
    ): String {
        val need = needBytes(pin, file)
        return when {
            freeRamBytes >= need -> RAM_FITS
            totalRamBytes > 0L && need >= totalRamBytes -> RAM_NEVER
            else -> RAM_SHORT
        }
    }

    /**
     * The pin with this tier id.
     *
     * [pins] carries the four fixed tiers plus a model the owner picked from the catalog, which is a
     * pin like any other: the engine, the download and the check all take a [GgufPin] and never ask
     * where it came from. Without the list here, a catalog choice could be saved and then not found,
     * and the screen would say the tap did nothing.
     */
    fun byTier(tier: String?, pins: List<GgufPin> = ALL): GgufPin? {
        val t = tier?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return null
        return pins.firstOrNull { it.tier == t }
    }

    /**
     * The pin this phone gets on auto: the strongest tier whose free-RAM need is met right now.
     * When nothing fits, the light tier is still offered, because the RAM reading is a snapshot and
     * the owner can close apps; the screen says what is missing either way.
     */
    fun choose(override: String?, freeRamBytes: Long): GgufPin {
        byTier(override)?.let { return it }
        return ALL.firstOrNull { freeRamBytes >= it.needFreeRamBytes } ?: SMALL
    }

    /**
     * Strongest tier this phone can hold.
     *
     * Storage is the hard gate: the weights are mmapped from the file, so a model larger than free
     * RAM still runs - it pages in from storage and answers slower. So the picker prefers the
     * strongest tier that fits both, then the strongest that fits storage alone, and the screen says
     * which of the two it is.
     */
    fun chooseForDevice(override: String?, freeRamBytes: Long, freeDiskBytes: Long): GgufPin =
        pick(override, freeRamBytes, freeDiskBytes).pin

    /**
     * The tier to run, and why.
     *
     * What went wrong without this: the pick was made from a free-RAM reading and nothing else, so the
     * same phone chose the light tier in the morning and the strong one in the evening, and with the
     * strong tier's file not on disk the brain went ABSENT with 0 bytes and nothing fell back. The
     * file has to exist before a tier can be picked on auto.
     *
     * [isInstalled] is the cheap on-disk check (exists, pinned size, GGUF header), not the sha256: it
     * runs on every status read. When nothing is installed the wanted tier is still offered, because
     * that is the download screen's job, not a running brain.
     */
    fun pick(
        override: String?,
        freeRamBytes: Long,
        freeDiskBytes: Long,
        /* آخر البراميترين عشان أي نداء قديم بـlambda فضل يشتغل زي ما هو. */
        isInstalled: (GgufPin) -> Boolean = { true },
        pins: List<GgufPin> = ALL,
        /* ما يحتاجه التير من رام. التطبيق بيقراه من رأس الملف؛ الافتراضي رقم الجدول. */
        needFor: (GgufPin) -> Long = { it.needFreeRamBytes }
    ): TierChoice {
        /* The owner's own choice is his, but a choice cannot outrank the phone it runs on: a tier
           whose file is not here, or one this phone cannot hold in memory, must not be pinned and then
           fail at the first question. It runs the best tier that is here and fits, and the choice it
           did not run is carried in [TierChoice.wanted] so the screen can say so in words. */
        byTier(override, pins)?.let { chosen ->
            if (isInstalled(chosen) && freeRamBytes >= needFor(chosen)) {
                return TierChoice(chosen, REASON_PINNED, null, true)
            }
            val here = pins.filter(isInstalled)
            val usable = here.firstOrNull { freeRamBytes >= needFor(it) && diskFits(it, freeDiskBytes) }
                ?: here.firstOrNull { diskFits(it, freeDiskBytes) }
                ?: here.firstOrNull()
            if (usable != null) {
                return TierChoice(
                    usable,
                    if (isInstalled(chosen)) REASON_INSTALLED_SLOW else REASON_INSTALLED_FALLBACK,
                    chosen,
                    true
                )
            }
            /* Nothing installed at all: the wanted tier is offered, not pinned as if it were here. */
            return TierChoice(chosen, REASON_NOTHING_INSTALLED, chosen, false)
        }
        val wanted = pins.firstOrNull { freeRamBytes >= needFor(it) && diskFits(it, freeDiskBytes) }
            ?: ALL.firstOrNull { diskFits(it, freeDiskBytes) }
            ?: pins.lastOrNull() ?: SMALL
        val here = pins.filter(isInstalled)
        if (here.isEmpty()) return TierChoice(wanted, REASON_NOTHING_INSTALLED, null, false)
        val runnable = here.firstOrNull { freeRamBytes >= needFor(it) && diskFits(it, freeDiskBytes) }
            ?: here.firstOrNull { diskFits(it, freeDiskBytes) }
            ?: here.first()
        val reason = when {
            freeRamBytes < needFor(runnable) -> REASON_INSTALLED_SLOW
            runnable.tier != wanted.tier -> REASON_INSTALLED_FALLBACK
            else -> REASON_INSTALLED
        }
        return TierChoice(runnable, reason, if (runnable.tier == wanted.tier) null else wanted, true)
    }

    /** Fits on storage but not in free RAM: it will run, paging from the file, and it will be slow. */
    fun slowOnThisPhone(pin: GgufPin, freeRamBytes: Long, freeDiskBytes: Long): Boolean =
        diskFits(pin, freeDiskBytes) && !ramFits(pin, freeRamBytes)

    /**
     * The context the engine actually opens for this tier: the light tier runs a longer context
     * ([GgufEngine.LIGHT_CTX]) than the two bigger ones, and the KV cache it costs is part of the RAM
     * the tier needs. Reading the table number alone missed that, so the light tier was quoted low.
     */
    fun engineContext(pin: GgufPin): Int =
        if (pin.tier == TIER_SMALL) GgufEngine.LIGHT_CTX else GgufEngine.N_CTX

    /** A header read is a few kilobytes, but the status line asks for it several times a second. */
    private data class CachedMeta(val length: Long, val modified: Long, val meta: GgufRam.Meta?)
    private val metaCache = java.util.concurrent.ConcurrentHashMap<String, CachedMeta>()

    private fun metaOf(file: java.io.File?): GgufRam.Meta? {
        if (file == null || !file.isFile) return null
        return try {
            val length = file.length()
            val modified = file.lastModified()
            val hit = metaCache[file.absolutePath]
            if (hit != null && hit.length == length && hit.modified == modified) return hit.meta
            val meta = GgufMeta.read(file)
            metaCache[file.absolutePath] = CachedMeta(length, modified, meta)
            meta
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Free RAM this tier needs, read from the file's own header; the table number only when the file
     * is not on the phone. The header carries the layer count, the KV head count and the embedding
     * width, so the number describes the file that will actually load instead of a number typed once
     * by hand — the three table numbers were all wrong, and the 4B one (6 GB) kept the strongest tier
     * off an 8 GB phone it runs on.
     */
    fun needBytes(pin: GgufPin, file: java.io.File? = null): Long {
        val want = engineContext(pin)
        /* Exact pinned architectures with a known runtime working set take precedence over
           generic header estimates. This keeps Qwen3.5's hybrid layers and Jais K2's 2K budget
           consistent across tier selection, RAM verdicts, catalog display and the load gate. */
        GgufRam.pinnedMmapRequirement(pin, want)?.let { return it }
        val meta = metaOf(file) ?: return pin.needFreeRamBytes
        val est = GgufRam.estimate(meta) ?: return pin.needFreeRamBytes
        val ctx = if (meta.contextTrain > 0 && meta.contextTrain < want) meta.contextTrain else want
        val kv = GgufRam.kvBytes(meta, ctx)
        /* No KV to count (a header without the fields): the estimate's own total is the answer. */
        /* llama.cpp opens GGUF weights with LLAMA_LOAD_MODE_MMAP. Their file-backed pages may be
           paged from storage/reclaimed by Android; they are not a hard requirement to fit in free RAM.
           The previous full-weights gate contradicted TierFallback's mmap policy and refused Qwen3.5
           4B on an 8GB phone despite a usable runtime working set. Keep the complete resident estimate
           only when the header cannot provide a trustworthy KV calculation. */
        return GgufRam.mmapRequirement(meta, ctx) ?: est.totalBytes
    }

    /**
     * هل رقم الرام للتير ده متحسوب من راس ملفه فعلًا (مش رقم الجدول المكتوب بإيد)؟
     * [metaOf] فيها كاش، فالسؤال ده رخيص حتى لو الشاشة بتسأله كذا مرة في الثانية.
     */
    fun ramFromFile(pin: GgufPin, file: java.io.File? = null): Boolean = metaOf(file) != null

    /** Fits the free RAM it needs right now, measured from the file when there is one. */
    fun ramFits(pin: GgufPin, freeRamBytes: Long, file: java.io.File? = null): Boolean =
        freeRamBytes >= needBytes(pin, file)

    fun diskFits(pin: GgufPin, freeDiskBytes: Long): Boolean = freeDiskBytes >= pin.needDiskBytes()

    /** 2.50 جيجا / 397 ميجا, decimal units; two decimals only at 1 GB and above. */
    fun sizeLabel(bytes: Long): String {
        if (bytes <= 0L) return "؟"
        return if (bytes >= 1_000_000_000L) {
            "%.2f جيجا".format(java.util.Locale.US, bytes / 1_000_000_000.0)
        } else {
            "${(bytes + 500_000L) / 1_000_000L} ميجا"
        }
    }
}
