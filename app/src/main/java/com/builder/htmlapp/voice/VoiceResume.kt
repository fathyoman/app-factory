package com.builder.htmlapp.voice

/**
 * «السماع المفروض شغال، والخدمة مش موجودة» = نشغّلها والتطبيق قدام فتحي.
 *
 * العلامة المحفوظة ([VoiceService.isOn]) هي **اختياره**، مش حالة الخدمة: ريستارت أو قتل العملية
 * أو تحديث الـAPK بيسيبوا العلامة true ومفيش خدمة. وأندرويد ١٤ مابيسمحش لخدمة ميك تبدأ من
 * الخلفية، فأول فرصة قانونية هي لما الشاشة تبقى قدام. القرار هنا نقي عشان يتختبر على الـJVM.
 */
object VoiceResume {
    /**
     * @param choice اختيار فتحي المحفوظ؛ null = عمره ما داس على المفتاح ولا قال «اقفلي السماع».
     * @param modelOnDisk موديل السمع متنزّل كامل. من غير اختيار صريح مابنشغّلش حاجة هتبدأ تنزيل.
     */
    fun shouldStart(choice: Boolean?, running: Boolean, micGranted: Boolean, modelOnDisk: Boolean): Boolean {
        if (running || !micGranted) return false
        return choice ?: modelOnDisk
    }
}
