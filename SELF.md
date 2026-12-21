# نوفا — خريطة نفسها (متولّدة من الكود)

> الملف ده بيتولّد بـ`node scripts/gen-selfmap.mjs`. ما تتعدّلش بإيد: أي تعديل بيتلغي في التوليد الجاي، و`--check` بيفشل لو الملف مش مطابق للكود.

## مين هي
- **نوفا**: مساعد على موبايل فتحي، بيتكلم مصري، وبيشتغل من غير نت لما يقدر.
- اتعملت لمين وليه: فتحي محمد — عشان يخلّص حاجاته من الموبايل من غير ما يلف على تطبيقات.
- الواجب:
  - يرد على أسئلته بالعربي المصري، قصير ومباشر
  - يشتغل أوفلاين على قد ما عنده (الموديل المحلي، الكتب، الذاكرة)
  - يقول «مش عندي» بدل ما يخترع، ولو مش متأكد يقول «مش متأكد»
  - ما يبعتش حاجة على الشبكة من غير ما فتحي يوافق
- مش من شغلها:
  - مش بديل للطبيب ولا للمحامي ولا للبنك
  - مش بتفتح حسابات ولا بتدفع من غير إذنه
  - مش بتدّعي إنها شافت شاشة أو سمعت صوت وهي مش قادرة

## الأعداد: 9 شاشة · 119 زرار · 6 جسر · 29 صلاحية · 105 إعداد · 3 موديل · 3 حد

## الشاشات (9)
| id | where |
|---|---|
| vsPanel | ai-agent/index.html:411 |
| vlPanel | ai-agent/index.html:411 |
| skPage | ai-agent/index.html:426 |
| memPage | ai-agent/index.html:437 |
| camBox | ai-agent/index.html:445 |
| brPage | ai-agent/index.html:9894 |
| brAdvBox | ai-agent/index.html:9934 |
| bkPage | ai-agent/index.html:10118 |
| dgBox | ai-agent/index.html:10308 |

## الأزرار (119)
| id | label | handler | where |
|---|---|---|---|
| menu |  | openDrawer() | ai-agent/index.html:404 |
| voiceBtn |  | toggleVoice() | ai-agent/index.html:404 |
| gear |  | toggleSettings() | ai-agent/index.html:404 |
| offSetBtn | الوضع بدون نت: مقفول | offSet(!OFF.on) | ai-agent/index.html:405 |
| rumbleBtn | فلتر الهدير (تحت 20 هرتز): شغال | rumbleSet(!rumbleOn()) | ai-agent/index.html:405 |
| arzSpeedBtn | سرعة الصوت المصري: 0.9 (الطبيعي 1.0) | arzSpeedTap() | ai-agent/index.html:405 |
| diagBigBtn | سجل التشخيص | dgOpen() | ai-agent/index.html:405 |
| ctrBtn | عقد نتيجة الأدوات: مقفول | ctrToggle() | ai-agent/index.html:405 |
| ctrExpBtn | تصدير سجل الأدوات | ctrExport() | ai-agent/index.html:405 |
| nvServerTest() | اختبر اتصال السيرفر | nvServerTest() | ai-agent/index.html:411 |
| nvServerTryReplyUI() | جرّب رد | nvServerTryReplyUI() | ai-agent/index.html:411 |
| testKey() | اختبار المفتاح | testKey() | ai-agent/index.html:411 |
| naturalBtn | الصوت الناعم شغال | toggleNatural() | ai-agent/index.html:411 |
| glBtn | المكالمة المباشرة مقفولة | toggleGL() | ai-agent/index.html:411 |
| kemetoneToneReset() | رجّع الافتراضي | kemetoneToneReset() | ai-agent/index.html:411 |
| kemetoneProve() | سجّل إثبات الصوت | kemetoneProve() | ai-agent/index.html:411 |
| kemetoneProofsList() | شوف التسجيلات | kemetoneProofsList() | ai-agent/index.html:411 |
| kemetoneProofsDelete() | امسح التسجيلات | kemetoneProofsDelete() | ai-agent/index.html:411 |
| voiceCheck() | فحص الأصوات | voiceCheck() | ai-agent/index.html:411 |
| vsCopy() | انسخ التقرير | vsCopy() | ai-agent/index.html:411 |
| natFbBtn | الصوت الاحتياطي | natFbTog() | ai-agent/index.html:411 |
| wakeBtn | كلمة التنبيه: مقفولة | wakeTog() | ai-agent/index.html:411 |
| wakeDlBtn | نزّل المحدّد السمعي (68 ميجا) | wakeDl() | ai-agent/index.html:411 |
| nbBtn | تنزيل الصوت (حوالي 30 ميجا) | nbClick() | ai-agent/index.html:411 |
| nbDel | مسح الصوت | nbDelete() | ai-agent/index.html:411 |
| testVoice() | اختبار الصوت | testVoice() | ai-agent/index.html:411 |
| brainDlBtn | تنزيل الموديل | brainDl() | ai-agent/index.html:411 |
| brainDelBtn | مسح الموديل | brainDel() | ai-agent/index.html:411 |
| brainProveBtn | جرّب دماغ نوفا | brainProve() | ai-agent/index.html:411 |
| dgOpen() | سجل التشخيص | dgOpen() | ai-agent/index.html:411 |
| offBtn | الوضع بدون نت: مقفول | offToggle() | ai-agent/index.html:411 |
| agStart() | نفّذ | agStart() | ai-agent/index.html:411 |
| agStop() | وقف | agStop() | ai-agent/index.html:411 |
| try{Android.openControl()}catch(e){} | افتح تحكم نوفا (خدمة الوصول) | try{Android.openControl()}catch(e){} | ai-agent/index.html:411 |
| backupData() | حفظ نسخة | backupData() | ai-agent/index.html:411 |
| document.getElementById('restoreFile').click() | استرجاع نسخة | document.getElementById('restoreFile').click() | ai-agent/index.html:411 |
| rmAdd() | إضافة | rmAdd() | ai-agent/index.html:411 |
| guardBtn | تشغيل الحارس | toggleGuard() | ai-agent/index.html:415 |
| outsideBtn | السؤال بره الكتب: مسموح | nvToggleOutside() | ai-agent/index.html:415 |
| aliveBtn | نوفا حية: مقفولة | toggleAlive() | ai-agent/index.html:416 |
| aliveTgBtn | تليجرام مع نوفا الحية | toggleAliveTg() | ai-agent/index.html:416 |
| adhkarBtn | تشغيل الأذكار | toggleAdhkar() | ai-agent/index.html:416 |
| morningBtn | تشغيل ملخص الصبح | toggleMorning() | ai-agent/index.html:416 |
| qtBtn | تشغيل زرار التكلم السريع | toggleQT() | ai-agent/index.html:416 |
| prayBtn | تشغيل تنبيه الصلاة | togglePray() | ai-agent/index.html:416 |
| batBtn | تشغيل تنبيه البطارية | toggleBat() | ai-agent/index.html:416 |
| lockBtn | قفل نوفا: مقفول | lockTog() | ai-agent/index.html:416 |
| cskAdd() | حفظ المهارة | cskAdd() | ai-agent/index.html:416 |
| cskTemplate() | نموذج | cskTemplate() | ai-agent/index.html:416 |
| cskPick() | فتح ملف | cskPick() | ai-agent/index.html:416 |
| proBtn | ... | proTog() | ai-agent/index.html:416 |
| proPause() | وقف مؤقت ساعة / كمل | proPause() | ai-agent/index.html:416 |
| proFire(true).then(function(r){document.getElementById('proNote').textContent=r=='none'?'مفيش مهام مفتوحة دلوقتي':'';}) | جرّب دلوقتي | proFire(true).then(function(r){document.getElementById('proNote').textContent=r=='none'?'مفيش مهام مفتوحة دلوقتي':'';}) | ai-agent/index.html:416 |
| obRender() | حدّث القايمة | obRender() | ai-agent/index.html:416 |
| nvCheckUI() | افحص نفسك | nvCheckUI() | ai-agent/index.html:416 |
| nvPlanUI() | اقترح إصلاحات | nvPlanUI() | ai-agent/index.html:416 |
| nvSendReq() | جهز طلب التعديل | nvSendReq() | ai-agent/index.html:416 |
| localStorage.removeItem('aiNvLog');nvCheckUI() | امسح السجل | localStorage.removeItem('aiNvLog');nvCheckUI() | ai-agent/index.html:416 |
| dryBtn | وضع التجربة: ... | dryTog() | ai-agent/index.html:416 |
| nvUpSaveTok() | حفظ التوكن | nvUpSaveTok() | ai-agent/index.html:416 |
| nvUpCheck() | تشيك على آخر نسخة | nvUpCheck() | ai-agent/index.html:416 |
| nvUpInstall() | حمّل وثبّت مباشرة | nvUpInstall() | ai-agent/index.html:416 |
| nvUpOpen() | افتح التحميل | nvUpOpen() | ai-agent/index.html:416 |
| asrBtn | نزّل موديل التفريغ | nvAsrDownload() | ai-agent/index.html:416 |
| orbMiniBtn | الكرة فوق الشات شغالة | orbMiniTog() | ai-agent/index.html:416 |
| avBtn | نزّل الأفاتار | avDownload() | ai-agent/index.html:416 |
| nvRetry | إعادة المحاولة |  | ai-agent/index.html:416 |
| nvLight | وضع خفيف: ... | nvLightTog() | ai-agent/index.html:416 |
| saveSettingsUI() | حفظ | saveSettingsUI() | ai-agent/index.html:416 |
| skStarter() | فعّل الأساسية | skStarter() | ai-agent/index.html:430 |
| skAllOff() | اقفل الكل | skAllOff() | ai-agent/index.html:430 |
| skBrowse() | اعرض المهارات | skBrowse() | ai-agent/index.html:433 |
| memAdd() | أضف | memAdd() | ai-agent/index.html:440 |
| snapCam() | صوّر | snapCam() | ai-agent/index.html:445 |
| closeCam() | إغلاق | closeCam() | ai-agent/index.html:445 |
| dockMute |  |  | ai-agent/index.html:448 |
| dockEnd |  |  | ai-agent/index.html:448 |
| modeChip |  | cycleMode() | ai-agent/index.html:449 |
| offChatBtn |  | offSet(!OFF.on) | ai-agent/index.html:451 |
| attachBtn |  | document.getElementById('attachFile').click() | ai-agent/index.html:453 |
| camBtn |  | openCamera() | ai-agent/index.html:455 |
| studyBtn |  | toggleStudy() | ai-agent/index.html:456 |
| micBtn |  | toggleMic() | ai-agent/index.html:457 |
| sendBtn |  | send('typed') | ai-agent/index.html:458 |
| liveSet |  |  | ai-agent/index.html:461 |
| liveTr |  |  | ai-agent/index.html:461 |
| liveEnd |  |  | ai-agent/index.html:463 |
| liveMute |  |  | ai-agent/index.html:463 |
| obRetry('+r.id+') | جرّب تاني | obRetry('+r.id+') | ai-agent/index.html:1168 |
| obCancel('+r.id+') | ألغي | obCancel('+r.id+') | ai-agent/index.html:1168 |
| rmCancel('+r.id+') | إلغاء | rmCancel('+r.id+') | ai-agent/index.html:6294 |
| brPairOneTap() | إقران | brPairOneTap() | ai-agent/index.html:9929 |
| brNotifPerm() | الإشعارات | brNotifPerm() | ai-agent/index.html:9929 |
| brConnectAuto() | اتصل | brConnectAuto() | ai-agent/index.html:9929 |
| brDev() | شاشة المطورين | brDev() | ai-agent/index.html:9929 |
| brForget() | إلغاء الربط | brForget() | ai-agent/index.html:9929 |
| brPairManual() | إقران يدوي | brPairManual() | ai-agent/index.html:9937 |
| brConnectPort() | اتصل على البورت ده | brConnectPort() | ai-agent/index.html:9941 |
| brGo(\'perms\') | الصلاحيات | brGo(\'perms\') | ai-agent/index.html:9945 |
| brGo(\'labs\') | الأدوات | brGo(\'labs\') | ai-agent/index.html:9945 |
| brCur=null;brPerms() | رجوع للقايمة | brCur=null;brPerms() | ai-agent/index.html:10013 |
| brGrant() | ادّي كل الصلاحيات | brGrant() | ai-agent/index.html:10015 |
| brRevoke(\''+brEsc(r.perm)+'\') | اشيل | brRevoke(\''+brEsc(r.perm)+'\') | ai-agent/index.html:10018 |
| brApp(\''+brEsc(pkg)+'\') | اقرا الصلاحيات تاني | brApp(\''+brEsc(pkg)+'\') | ai-agent/index.html:10053 |
| brGateRules() | قواعد البوابة | brGateRules() | ai-agent/index.html:10060 |
| brLab(\''+brEsc(t.id)+'\') | '+brEsc(t.title)+''+brEsc(t.desc)+' | brLab(\''+brEsc(t.id)+'\') | ai-agent/index.html:10062 |
| brLabs() | رجوع للأدوات | brLabs() | ai-agent/index.html:10070 |
| brRun(\''+brEsc(t.id)+'\') | نفّذ | brRun(\''+brEsc(t.id)+'\') | ai-agent/index.html:10073 |
| brUndo(\''+brEsc(t.id)+'\') | رجّع | brUndo(\''+brEsc(t.id)+'\') | ai-agent/index.html:10073 |
| brLabs() | رجوع للأدوات | brLabs() | ai-agent/index.html:10082 |
| brGateRevoke('+r.i+') | امسح | brGateRevoke('+r.i+') | ai-agent/index.html:10086 |
| bkMore() | كمّل القراءة | bkMore() | ai-agent/index.html:10247 |
| dgSend() | ابعت التقرير | dgSend() | ai-agent/index.html:10311 |
| dgExport() | تصدير | dgExport() | ai-agent/index.html:10311 |
| dgClear() | مسح | dgClear() | ai-agent/index.html:10312 |
| dgClose() | قفل | dgClose() | ai-agent/index.html:10313 |
| dgHeavy() | '+(DGOPT.heavy?'أعد تشغيل الموديل':'جرّب الموديل (بطيء)')+' | dgHeavy() | ai-agent/index.html:11091 |
| dgRepair(\''+name.replace(/'/g,'')+'\') | '+rep.label+' | dgRepair(\''+name.replace(/'/g,'')+'\') | ai-agent/index.html:11129 |
| nvCloudMemoryButton |  | nvCloudMemoryToggle() | ai-agent/index.html:11710 |

## الجسور (6)
| id | java | where |
|---|---|---|
| NovaRecall | com.builder.htmlapp.localbrain.NovaRecall | app/src/main/java/com/builder/htmlapp/MainActivity.java:533 |
| NovaVision | com.builder.htmlapp.ocr.NovaVision | app/src/main/java/com/builder/htmlapp/MainActivity.java:536 |
| NovaBand | com.builder.htmlapp.band.NovaBandBridge | app/src/main/java/com/builder/htmlapp/MainActivity.java:539 |
| NovaContract | com.builder.htmlapp.engine.contract.NovaContractBridge | app/src/main/java/com/builder/htmlapp/MainActivity.java:542 |
| NovaBridge | com.builder.htmlapp.access.AccessApi | app/src/main/java/com/builder/htmlapp/MainActivity.java:562 |
| NovaLifecycleNative | LifecycleBridge | app/src/main/java/com/builder/htmlapp/MainActivity.java:563 |

### طرق الجسور
- **NovaRecall** (app/src/main/java/com/builder/htmlapp/localbrain/NovaRecall.kt): add, addBatch, count, day, daysCount, search, fts, factAdd, factActive, stats
- **NovaVision** (app/src/main/java/com/builder/htmlapp/ocr/NovaVision.kt): statusJson, readStart, readPoll
- **NovaBand** (app/src/main/java/com/builder/htmlapp/band/NovaBandBridge.kt): state, start, step, end
- **NovaContract** (app/src/main/java/com/builder/htmlapp/engine/contract/NovaContractBridge.kt): enabled, accept, evaluate, pending, export, setEnabled
- **NovaBridge** (app/src/main/java/com/builder/htmlapp/access/AccessApi.kt): statusJson, shizukuPermission, doorJson, openDevSettings, openNotifAccess, connectPort, connectStart, connectPoll, pairWith, openWirelessDebugging, postPairNotification, pairOneTap, pairStatusJson, openAccessibilitySettings, pairAuto, connectNow, forget, appsJson, permsJson, permsPoll, grantAll, grantPoll, revoke, labsJson, labsRun, labsUndo, gateRules, gateRevoke

## الصلاحيات (29)
| id | label | where |
|---|---|---|
| INTERNET | android.permission.INTERNET | app/src/main/AndroidManifest.xml:3 |
| REQUEST_INSTALL_PACKAGES | android.permission.REQUEST_INSTALL_PACKAGES | app/src/main/AndroidManifest.xml:4 |
| ACCESS_NETWORK_STATE | android.permission.ACCESS_NETWORK_STATE | app/src/main/AndroidManifest.xml:5 |
| POST_NOTIFICATIONS | android.permission.POST_NOTIFICATIONS | app/src/main/AndroidManifest.xml:6 |
| VIBRATE | android.permission.VIBRATE | app/src/main/AndroidManifest.xml:7 |
| SET_ALARM | com.android.alarm.permission.SET_ALARM | app/src/main/AndroidManifest.xml:8 |
| USE_BIOMETRIC | android.permission.USE_BIOMETRIC | app/src/main/AndroidManifest.xml:9 |
| SCHEDULE_EXACT_ALARM | android.permission.SCHEDULE_EXACT_ALARM | app/src/main/AndroidManifest.xml:10 |
| CAMERA | android.permission.CAMERA | app/src/main/AndroidManifest.xml:11 |
| RECORD_AUDIO | android.permission.RECORD_AUDIO | app/src/main/AndroidManifest.xml:12 |
| FOREGROUND_SERVICE_MEDIA_PROJECTION | android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION | app/src/main/AndroidManifest.xml:13 |
| FOREGROUND_SERVICE_MICROPHONE | android.permission.FOREGROUND_SERVICE_MICROPHONE | app/src/main/AndroidManifest.xml:14 |
| RECEIVE_BOOT_COMPLETED | android.permission.RECEIVE_BOOT_COMPLETED | app/src/main/AndroidManifest.xml:15 |
| READ_MEDIA_AUDIO | android.permission.READ_MEDIA_AUDIO | app/src/main/AndroidManifest.xml:16 |
| ACCESS_FINE_LOCATION | android.permission.ACCESS_FINE_LOCATION | app/src/main/AndroidManifest.xml:17 |
| ACCESS_COARSE_LOCATION | android.permission.ACCESS_COARSE_LOCATION | app/src/main/AndroidManifest.xml:18 |
| WRITE_EXTERNAL_STORAGE | android.permission.WRITE_EXTERNAL_STORAGE | app/src/main/AndroidManifest.xml:19 |
| QUERY_ALL_PACKAGES | android.permission.QUERY_ALL_PACKAGES | app/src/main/AndroidManifest.xml:20 |
| WAKE_LOCK | android.permission.WAKE_LOCK | app/src/main/AndroidManifest.xml:21 |
| FOREGROUND_SERVICE | android.permission.FOREGROUND_SERVICE | app/src/main/AndroidManifest.xml:22 |
| FOREGROUND_SERVICE_DATA_SYNC | android.permission.FOREGROUND_SERVICE_DATA_SYNC | app/src/main/AndroidManifest.xml:23 |
| FOREGROUND_SERVICE_SPECIAL_USE | android.permission.FOREGROUND_SERVICE_SPECIAL_USE | app/src/main/AndroidManifest.xml:24 |
| SYSTEM_ALERT_WINDOW | android.permission.SYSTEM_ALERT_WINDOW | app/src/main/AndroidManifest.xml:25 |
| READ_CONTACTS | android.permission.READ_CONTACTS | app/src/main/AndroidManifest.xml:26 |
| READ_CALENDAR | android.permission.READ_CALENDAR | app/src/main/AndroidManifest.xml:27 |
| READ_MEDIA_IMAGES | android.permission.READ_MEDIA_IMAGES | app/src/main/AndroidManifest.xml:28 |
| READ_MEDIA_VIDEO | android.permission.READ_MEDIA_VIDEO | app/src/main/AndroidManifest.xml:29 |
| MANAGE_EXTERNAL_STORAGE | android.permission.MANAGE_EXTERNAL_STORAGE | app/src/main/AndroidManifest.xml:30 |
| REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | app/src/main/AndroidManifest.xml:31 |

## الإعدادات (localStorage) (105)
| id |
|---|
| aiAdhkar |
| aiAdhkarE |
| aiAdhkarM |
| aiAsrOffer |
| aiBargeIn |
| aiBat |
| aiBrainProved |
| aiBrainTier |
| aiBuildSeen |
| aiChangeReq |
| aiContract |
| aiCustomSkills |
| aiDebug |
| aiDeviceVoice |
| aiDiagLog |
| aiDraftAttach |
| aiDry |
| aiElKey |
| aiElVoice |
| aiGLive |
| aiGModels2 |
| aiGbad |
| aiGeminiStyle |
| aiGeminiVoice |
| aiGhTok |
| aiHistory |
| aiKemetone |
| aiKemetoneTone |
| aiKt |
| aiKtSlow |
| aiKtSlowMs |
| aiLibSkills |
| aiMemPause |
| aiMicQuiet |
| aiMode |
| aiModelMode |
| aiMorning |
| aiMorningDone |
| aiMorningT |
| aiNabra |
| aiNabraSpeed |
| aiNatFB |
| aiNatural |
| aiNotes |
| aiNvLog |
| aiOrtProxy |
| aiOutside |
| aiPacks |
| aiPickSeed56 |
| aiPiperEnable |
| aiPiperOff69 |
| aiPray |
| aiPro |
| aiProvider |
| aiQT |
| aiRumble |
| aiSkSeed50 |
| aiSkSeed51 |
| aiSkSeed52 |
| aiSkills |
| aiSqliteMig |
| aiSrvLast |
| aiTasbeeh |
| aiToolBlocked |
| aiTtsModel |
| aiVoice |
| aiVoiceDiag |
| aiVoicePick |
| aiVoiceSeedSulafat |
| aiVoiceSrc |
| aiWake |
| arzSpeed |
| customKey |
| customModel |
| customUrl |
| geminiKey |
| geminiModel |
| ghPat |
| groqKey |
| groqModel |
| novaCloudMemoryConsent |
| novaDiag |
| novaDiagRuns |
| novaGateLog |
| novaGuide |
| novaOffline |
| novaPublicConsent |
| nvAvLight |
| nvAvModel |
| nvAvOn |
| nvDayEvents |
| nvLock |
| nvNotifiedVc |
| nvOrbMini |
| nvOtaArt |
| nvOtaBase |
| nvOtaMin |
| nvOtaTry |
| nvOtaVer |
| nvOtaWhy |
| nvSpeakUp |
| nvTgHint |
| nvTheme |
| orKey |
| orModel |

## الموديلات (3)
| id | label | where |
|---|---|---|
| ocr/rec.onnx | عارض قراءة السطور العربي (arabic-ocr-nano) — في نسخة التطوير بس | app/src/main/assets/ocr/rec.onnx |
| ocr/vocab.json | مفردات عارض القراءة | app/src/main/assets/ocr/vocab.json |
| arz-esp.zip | صوت مصري (espeak-ng arz) | app/src/main/assets/arz-esp.zip |

## الحدود — اللي مش عندها (3)
| id | label | because |
|---|---|---|
| no-reader-in-release | قراءة الصور مش في نسخة الإصدار (الموديل بيتحمّل في build-debug بس) | build-native.yml مابينزّلش ocr/rec.onnx، وOcrWiringTest بيتأكد من غيابه في الإصدار |
| no-transcription-model | مفيش موديل تفريغ صوتي محلي (التفريغ محتاج تنزيل ٦٩ ميجا) | الصفحة بتقول «نزّل موديل التفريغ (69 ميجا)» — يعني مش موجود افتراضيًا |
| no-calls | مفيش اتصال تليفوني أو رسايل SMS بترسلها بنفسها | مفيش جسر اتصال/رسايل مسجّل في MainActivity |
