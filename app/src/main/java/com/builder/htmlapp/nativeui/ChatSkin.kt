package com.builder.htmlapp.nativeui

/**
 * ألوان ومسافات شاشة الشات، مأخوذة من الصفحة نفسها — مش من زوق حد.
 *
 * فتحي طلب الشات القديم بعينه: «مش عايز تصميم جديد، عايز اللي أنا عارفه». فالأرقام دي كلها
 * متقروءة من `ai-agent/index.html`، وكل سطر مكتوب جنبه مكانه. [ChatSkinTest] بيقرا الصفحة
 * ويتأكد إن القيم لسه مطابقة — لو الصفحة اتغيّرت، التست بيقع بدل ما الشكل يبعد بهدوء.
 *
 * الوحدة: الصفحة بتكتب CSS بالبكسل، وأندرويد بيشتغل بالـdp. على الموبايل الاتنين واحد تقريبًا
 * (كثافة ١)، فبنستخدم نفس الرقم كـdp — وده اللي بيخلي المقاس هو اللي هو.
 */
object ChatSkin {

    /* ---------- الأساس (index.html:118) ---------- */
    const val BG = 0xFF131314.toInt()
    const val INK = 0xFFE3E3E3.toInt()

    /* ---------- العنوان (index.html:120، 160) ---------- */
    const val TITLE_SIZE = 19f
    const val TITLE_FROM = 0xFF4F8CFF.toInt()
    const val TITLE_MID = 0xFFA56BFF.toInt()
    const val TITLE_TO = 0xFFFF7A93.toInt()
    const val ICON_INK = 0xFFC4C7C5.toInt()

    /* ---------- الشات (index.html:126) ---------- */
    const val CHAT_PAD_TOP = 64
    const val CHAT_PAD_SIDE = 16
    const val CHAT_PAD_BOTTOM = 8

    /** الهيدر هنا في التخطيط مش عايم فوق الشات، فالفجوة اللي بتتشاف بدل الـ٦٤. */
    const val CHAT_PAD_TOP_FLOW = 12

    /* ---------- الفقاعات (index.html:127-130) ---------- */
    const val BUBBLE_FONT = 16f
    const val BUBBLE_LINE = 1.75f
    const val BUBBLE_RADIUS = 20f
    const val MINE_BG = 0xFF282A2C.toInt()
    const val MINE_MAX = 0.82f
    const val MINE_PAD_H = 16
    const val MINE_PAD_V = 10
    const val NOVA_PAD_H = 2
    const val NOVA_PAD_V = 6
    const val BUBBLE_GAP = 8

    /* ---------- شريط الكتابة (index.html:132، 138، 144) ---------- */
    const val BAR_BG = 0xFF1E1F20.toInt()
    const val BAR_RADIUS = 28f
    const val BAR_MARGIN_TOP = 6
    const val BAR_MARGIN_SIDE = 10
    const val BAR_MARGIN_BOTTOM = 10
    const val BAR_PAD_H = 8
    const val BAR_PAD_V = 6
    const val BAR_MIN_H = 56
    const val INPUT_FONT = 16f
    const val INPUT_PAD_H = 10
    const val INPUT_PAD_V = 12
    const val INPUT_MIN_H = 44
    const val HINT = "اسأل نوفا"

    /* ---------- الزراير (index.html:140-143، 160-163) ---------- */
    const val ICON_SIZE = 23
    const val SEND_SIZE = 48
    const val SEND_FROM = 0xFF4F8CFF.toInt()
    const val SEND_TO = 0xFFA56BFF.toInt()

    /* ---------- الحالات (index.html:100، 161، 162) ---------- */
    const val ON_BG = 0xFF2A3A6B.toInt()
    const val ON_INK = 0xFF8AB4F8.toInt()
    const val MIC_ON_BG = 0xFF5C2B2B.toInt()
    const val MIC_ON_INK = 0xFFF28B82.toInt()
    const val OFF_ON_BG = 0xFFB91C1C.toInt()
    const val OFF_ON_INK = 0xFFFFFFFF.toInt()
    const val OFF_OFF_BG = 0xFF334155.toInt()
    const val OFF_OFF_INK = 0xFFCBD5E1.toInt()

    /** ترتيب زراير الصف زي الصفحة بالحرف (index.html:1024-1032). */
    val ROW: List<String> = listOf("model", "offline", "see", "input", "attach", "camera", "study", "mic", "send")
}
