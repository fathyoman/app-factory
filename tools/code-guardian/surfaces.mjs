/* تعريف الأسطح المحمية في نوفا — بيانات، مش منطق.
 * كل سطح له مسارات (glob) وأسباب مكتوبة، والمسار الواحد ممكن يكون في أكتر من سطح
 * (ملف مشترك) وده مقصود: أي تغيير فيه يحتاج إذن لكل سطح بينتمي له.
 * المصدر: توجيه فتحي «حارس الكود» 12/12/2026، بند 2.
 */

export const SURFACES = [
  {
    id: 'voice-engine',
    title: 'محرك الصوت الموجود',
    risk: 'CRITICAL',
    why: 'الصوت هو الطريقة الأساسية اللي فتحي بيستخدم بيها نوفا. أي تغيير هنا ممكن يسكّت التطبيق كله من غير أي رسالة خطأ.',
    patterns: [
      'native-tts/NativeTts.java',
      'native-tts/MicQuiet.java',
      'app/src/main/jniLibs/**/*.so',
      'ai-agent/voice-layer.js',
      'ai-agent/mic-layer.js',
      'app/src/main/java/com/builder/htmlapp/share/AudioSession.kt',
      'app/src/main/java/com/builder/htmlapp/share/NawahAsr.kt',
      'app/src/main/java/com/builder/htmlapp/share/AsrModelInstall.kt',
      'app/src/main/java/com/builder/htmlapp/engine/asr/**/*.kt',
      'ai-agent/index.html'
    ],
    symbols: ['NativeTts', 'NawahAsr', 'AsrBridge']
  },
  {
    id: 'egyptian-voice',
    title: 'الصوت المصري',
    risk: 'CRITICAL',
    why: 'المصري مش لغة واجهة، هو شخصية نوفا نفسها. تغيير فيهم بيغيّر شكل الرد المسموع من غير ما حد ياخد باله.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/localbrain/EgyptianAnswer.kt',
      'app/src/main/java/com/builder/htmlapp/ArabicRouter.kt',
      'app/src/main/java/com/builder/htmlapp/engine/ArabicCommands.kt',
      'app/src/main/assets/skills/masry.md',
      'app/src/main/assets/skills/n_speech.md',
      'app/src/main/assets/persona.json',
      'app/src/main/java/com/builder/htmlapp/engine/Persona.kt'
    ],
    symbols: ['EgyptianAnswer', 'ArabicRouter', 'Persona']
  },
  {
    id: 'gemini',
    title: 'تكامل Gemini الموجود',
    risk: 'CRITICAL',
    why: 'ده المسار الوحيد اللي فيه كلام الشاشة بيطلع من التليفون. تغيير في توجيه الموديل أو حماية الخصوصية ممكن يسرّب بيانات أو يودّي المهمة للمكان الغلط.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/engine/ModelRouter.kt',
      'app/src/main/java/com/builder/htmlapp/engine/PrivacyGuard.kt',
      'app/src/main/java/com/builder/htmlapp/net/NovaNet.kt',
      'app/src/main/java/com/builder/htmlapp/MainActivity.java'
    ],
    symbols: ['ModelRouter', 'PrivacyGuard']
  },
  {
    id: 'riskgate',
    title: 'RiskGate وبوابات الموافقة',
    risk: 'CRITICAL',
    why: 'الفلوس بترفض هنا، والأمان بيسأل هنا. أي تخفيف صامت في البوابة معناها فعل مش مسموح بيعدّي.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt',
      'app/src/main/java/com/builder/htmlapp/engine/RiskMatcher.kt',
      'app/src/main/java/com/builder/htmlapp/engine/Safety.kt',
      'app/src/main/java/com/builder/htmlapp/engine/CommitmentGate.kt',
      'app/src/main/java/com/builder/htmlapp/engine/ProductionActionGate.kt',
      'app/src/main/java/com/builder/htmlapp/engine/TypedTextGate.kt',
      'app/src/main/java/com/builder/htmlapp/engine/TapGuard.kt'
    ],
    symbols: ['RiskGate', 'ApprovalGate', 'CommitmentGate']
  },
  {
    id: 'navigation',
    title: 'تنقّل التطبيق الموجود',
    risk: 'HIGH',
    why: 'الشاشات الحالية وآلية الوصول بينها. تغيير هنا بيكسر وصول فتحي لحاجة شغالة، وده ما بيظهرش في تستات الوحدة.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/NovaUiController.java',
      'app/src/main/java/com/builder/htmlapp/NovaControlActivity.java',
      'app/src/main/java/com/builder/htmlapp/MainActivity.java',
      'app/src/main/java/com/builder/htmlapp/share/ShareLaunch.kt',
      'app/src/main/java/com/builder/htmlapp/share/DiagActivity.kt',
      'app/src/main/java/com/builder/htmlapp/localbrain/BrainSetupActivity.kt',
      'ai-agent/index.html'
    ],
    symbols: ['NovaUiController']
  },
  {
    id: 'apk-updater',
    title: 'محدّث الـ APK والبنية اللي بتنزّل الإصدارات',
    risk: 'CRITICAL',
    why: 'ده اللي بينزّل النسخة الجديدة على تليفون فتحي. تغيير غلط هنا معناه نسخة مكسورة بتوصل من غير رجوع.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/ApkUpdateService.java',
      // 'ota/**' مش هنا عن قصد (٣٠ ديسمبر): ota/ota.json و ota/bundles/ مخرجات بناء بيكتبها
      // build-nova-web.yml وحده، والمانيفست والحزمة بيتحقق منهم `guardian.mjs ota-check` في الـCI.
      // لكن `ota/nova-shell.html` **كود**: الشِل اللي الصفحة بتتحمّل منه، وتعديله بيمسك التطبيق
      // كله. فبيرجع سطح محمي بمسار بالظبط، مش بنمط المجلد.
      'ota/nova-shell.html',
      '.github/workflows/publish-release.yml',
      '.github/workflows/build.yml',
      // ٣٠ ديسمبر: الوركفلو اللي بيشغّل البوابة هو نفسه سطح محمي — وإلا كان أي حد بيشيل الخطوة
      // بيفكّي الحماية من غير إذن.
      '.github/workflows/ci-test.yml'
    ],
    symbols: ['ApkUpdateService']
  },
  {
    id: 'auth-config',
    title: 'المصادقة والإعدادات',
    risk: 'CRITICAL',
    why: 'المفاتيح والاقتران والإعدادات اللي بتحدد مين يقدر يتكلم مع نوفا وإيه المسموح.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/access/AccessKey.kt',
      'app/src/main/java/com/builder/htmlapp/access/Access.kt',
      'app/src/main/java/com/builder/htmlapp/access/AccessApi.kt',
      'app/src/main/java/com/builder/htmlapp/access/Pairing.kt',
      'app/src/main/java/com/builder/htmlapp/access/PairingCodeWatcher.kt',
      'app/src/main/java/com/builder/htmlapp/access/TrustedCaller.kt',
      'app/src/main/java/com/builder/htmlapp/engine/ModelSettings.kt',
      'app/src/main/AndroidManifest.xml'
    ],
    symbols: ['AccessKey', 'Pairing', 'TrustedCaller']
  },
  {
    id: 'user-databases',
    title: 'قواعد بيانات المستخدم',
    risk: 'CRITICAL',
    why: 'ذاكرة فتحي: مهامه وتذكيرات ملاحظاته وسجل الإرسال. تغيير في المخطط أو الحذف بيمسح حاجة مش بتتعوّض.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/NovaMemory.java',
      'app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt',
      'app/src/main/java/com/builder/htmlapp/localbrain/LocalMemory.kt',
      'app/src/main/java/com/builder/htmlapp/engine/PersonalMemory.kt',
      'app/src/main/java/com/builder/htmlapp/engine/PersonalMemoryStore.kt',
      'app/src/main/java/com/builder/htmlapp/engine/PerAppMemory.kt',
      'app/src/main/java/com/builder/htmlapp/outbox/Outbox.kt',
      'app/src/main/java/com/builder/htmlapp/outbox/OutboxSql.kt',
      'app/src/main/java/com/builder/htmlapp/share/OutboxStore.kt'
    ],
    symbols: ['NovaMemory', 'SqliteMemoryStore', 'OutboxStore']
  },
  {
    id: 'android-tools',
    title: 'أدوات أندرويد الشغالة',
    risk: 'HIGH',
    why: 'الأدوات اللي بتفتح تطبيقات وتضغط وتقرأ الشاشة. تغيير فيها بيمنع نوفا من إنها تعمل أي حاجة على التليفون.',
    patterns: [
      'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt',
      'app/src/main/java/com/builder/htmlapp/engine/NovaActions.kt',
      'app/src/main/java/com/builder/htmlapp/engine/ToolLoop.kt',
      'app/src/main/java/com/builder/htmlapp/engine/ActionParser.kt',
      'app/src/main/java/com/builder/htmlapp/shizuku/**/*.kt',
      'app/src/main/java/com/builder/htmlapp/access/ShizukuBackend.kt',
      'app/src/main/aidl/**/*.aidl'
    ],
    symbols: ['NovaActions', 'ToolLoop']
  },
  {
    id: 'code-guardian',
    title: 'الحارس نفسه',
    risk: 'CRITICAL',
    why: 'لو الحارس نفسه اتغيّر من غير مراجعة، كل الفحوصات التانية بتبقى كلام. أي تعديل هنا لازم يكون بإذن صريح من فتحي.',
    patterns: [
      'tools/code-guardian/**/*.mjs'
    ],
    symbols: []
  }
];

/* مفيش قايمة ملفات مشتركة يدوية: الحارس بيحسبها من عضوية الأسطح الحقيقية
 * (أي ملف في أكتر من سطح) ويكتبها في registry.json#hub_membership.
 */
