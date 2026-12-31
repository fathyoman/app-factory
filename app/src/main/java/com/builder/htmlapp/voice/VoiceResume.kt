package com.builder.htmlapp.voice

/**
 * «السماع المفروض شغال، والخدمة مش موجودة» = نشغّلها والتطبيق قدام فتحي.
 *
 * العلامة المحفوظة ([VoiceService.isOn]) هي **اختياره**، مش حالة الخدمة: ريستارت أو قتل العملية
 * أو تحديث الـAPK بيسيبوا العلامة true ومفيش خدمة. وأندرويد ١٤ مابيسمحش لخدمة ميك تبدأ من
 * الخلفية، فأول فرصة قانونية هي لما الشاشة تبقى قدام. القرار هنا نقي عشان يتختبر على الـJVM.
 */
object VoiceResume {
    fun shouldStart(chosenOn: Boolean, running: Boolean, micGranted: Boolean): Boolean =
        chosenOn && !running && micGranted
}
