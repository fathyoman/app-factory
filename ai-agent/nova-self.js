/* Generated at build time by ai-agent/nova-self.gen.mjs — do not edit by hand. */
window.NOVA_SELF={
 "generatedAt": "2026-12-30",
 "rule": "لو حاجة مش في الملف ده، ماتقولش إنها موجودة. قول إنها مش موجودة في النسخة دي.",
 "tools": [
  {
   "name": "day_digest",
   "what": "What already happened today: his messages and Nova replies since midnight, oldest first. Use when he asks what we did today, what he asked earlier today, or to "
  },
  {
   "name": "capabilities",
   "what": "List what Nova can actually do on this phone right now: every real tool by group, what each one is for, what is blocked by a permission or a setting, and the li"
  },
  {
   "name": "self_check",
   "what": "Review Nova own recent errors, slow replies and missing features and return a short report. Use when the user says افحص نفسك or asks what is broken or missing i"
  },
  {
   "name": "save_skill",
   "what": "Write a skill he asked for as a text file in her library (when to use, steps, examples). Only when he asks; never invent one. text, never code: a part that runs"
  },
  {
   "name": "notify",
   "what": "Show an Android notification to the user right now"
  },
  {
   "name": "send_telegram",
   "what": "Send a text message to the user own Telegram chat through the bot he set up. Use when he asks to send something to Telegram."
  },
  {
   "name": "speak",
   "what": "Speak a text aloud on the phone now, using Nova own voice when it is available and the device Arabic voice as the fallback. This plays sound only; it does not c"
  },
  {
   "name": "toast",
   "what": "Show a short on-screen toast message"
  },
  {
   "name": "schedule_reminder",
   "what": "Schedule an Android notification after a number of seconds from now"
  },
  {
   "name": "open_link",
   "what": "Open a web link in the device browser"
  },
  {
   "name": "share_text",
   "what": "Open the share sheet to share text with other apps"
  },
  {
   "name": "copy_text",
   "what": "Copy text to the clipboard"
  },
  {
   "name": "apply_update",
   "what": "Apply the update bundle that is already downloaded and waiting for his decision. Use when he asks about the new version or asks to update Nova. It never applies"
  },
  {
   "name": "download_model",
   "what": "Download one of the on-device brain models (خفيف / متوسط / قوي, or a model id). Use whenever he asks to download or install a model size, and never answer about"
  },
  {
   "name": "download_library",
   "what": "Download the big book library that the knowledge search reads from. Use when he asks to download the library. It is gigabytes, so it asks first and starts only "
  },
  {
   "name": "list_apps",
   "what": "List the apps actually installed on this phone, read live from the app bridge. Use whenever he asks which apps he has or whether an app is on the device — never"
  },
  {
   "name": "see_toggle",
   "what": "Read the «شوف معايا» screen-watch state, or set it with on=true/false. Use when he asks whether it is on, or asks to turn it on or off."
  },
  {
   "name": "self_repair",
   "what": "Nova self-repair: check her own recent errors and fix what she can. Use when he says something is broken or asks her to fix herself. It asks first and runs only"
  },
  {
   "name": "check_engine",
   "what": "Report the on-device engine in numbers: the selected tier, whether its model file is installed, the RAM it needs and the verdict for this phone. Use before sayi"
  },
  {
   "name": "calc",
   "what": "Evaluate an arithmetic expression exactly (numbers, + - * / % ^ and parentheses). Use for any calculation instead of mental math"
  },
  {
   "name": "now",
   "what": "Get the current date, weekday and time in Cairo"
  },
  {
   "name": "device_info",
   "what": "Get phone model and Android version"
  },
  {
   "name": "search_web",
   "what": "Search the internet and return the top result titles, links and snippets. Use it whenever the user asks about current, recent or real-world information, or when"
  },
  {
   "name": "backup_data",
   "what": "Save one file in Downloads with the chats, the notes, the tasks, the routines, the saved skills and the preferences (provider keys and the GitHub token are NOT "
  },
  {
   "name": "restore_data",
   "what": "Restore a backup file he picks. It asks him first, saves a safety backup of what is on the phone now, and only then replaces the chats; if he says no, nothing c"
  },
  {
   "name": "adhan",
   "what": "Prayer times and the adhan alarm, from the app own schedule (aladhan, Egyptian General Authority, method 5 — fixed in the app, not a choice). action: \"times\" fo"
  },
  {
   "name": "read_file",
   "what": "Read a text file. With no path it opens the file picker; with a path it resolves it first (bare name to Downloads then the app folder, /sdcard is real storage, "
  },
  {
   "name": "voice_note",
   "what": "Send a voice note: turn a short text into audio in Nova own voice and put it in the conversation as a playable audio message he can tap. Use it when he asks for"
  },
  {
   "name": "research",
   "what": "Go and fetch an answer from the web for one question and hand it back with its sources: it searches, opens the best pages, and returns the question, the top sni"
  },
  {
   "name": "open_url",
   "what": "Open a link he sent and read it, then summarise. The result carries fetch evidence (status, size, title); on error say «مقدرتش أفتح الصفحة» with the reason — ne"
  },
  {
   "name": "create_file",
   "what": "Create a text document (txt, md, csv, json, html) with the given content and save it to the phone Downloads folder. Use it when the user asks to write or save a"
  },
  {
   "name": "send_whatsapp",
   "what": "Open a WhatsApp chat with a phone number and prefill a message. The user reviews and taps send himself. Always confirm the number with the user first if it is n"
  },
  {
   "name": "send_sms",
   "what": "Open the SMS composer to a number with a prefilled message. The user reviews and taps send himself."
  },
  {
   "name": "send_email",
   "what": "Open the email composer with recipient, subject and body prefilled. The user reviews and taps send himself."
  },
  {
   "name": "open_app",
   "what": "Open another app on the phone. Give the name the way he says it («واتساب», «يوتيوب», «Telegram») and the app resolves it against the installed apps by its label"
  },
  {
   "name": "save_note",
   "what": "Save a quick note for the user (idea, task, anything to remember). Notes are kept on the phone."
  },
  {
   "name": "fact_add",
   "what": "Save a fact the user stated himself - a preference, a rule, or a decision with its reason. Only when he says it; never for something you inferred. A new value f"
  },
  {
   "name": "recall",
   "what": "Search his own history on the phone: past chat messages and saved notes. Use it when the question is about something said or saved before. Returns the best matc"
  },
  {
   "name": "inspect_screen",
   "what": "Read your own screen: the visible elements of the app you are running in, with their id, text and state. Use it to diagnose what the user is seeing and to sugge"
  },
  {
   "name": "fill_form",
   "what": "Fill fields in the app in front of you: a JSON array of {label, value, source}, source is \"user\" (said now) or \"memory\" (said before, saved). Never passwords, O"
  },
  {
   "name": "list_notes",
   "what": "List the saved quick notes"
  },
  {
   "name": "selfmap",
   "what": "Look up what Nova has: screens, buttons, bridges, permissions, models and what she does not have"
  },
  {
   "name": "play_music",
   "what": "Search the phone local music library by song or artist name and play the best match aloud on the device itself. Needs the audio-read permission; if it returns N"
  },
  {
   "name": "stop_music",
   "what": "Stop the currently playing music"
  },
  {
   "name": "morning_summary",
   "what": "Get today date, weather (from the phone location, or Tanta if unavailable) and the saved notes, to give the user a short morning summary"
  },
  {
   "name": "phone_task",
   "what": "Control the phone: open apps, tap, type, scroll, and go back until a goal is done. Use for requests to act inside another app. Safe actions start right after th"
  },
  {
   "name": "connect_phone",
   "what": "Connect Nova to this phone over wireless debugging, the same one-tap pairing the settings screen has, but from the chat. Use when he says «وصّل نوفا بالموبايل» "
  },
  {
   "name": "phone_control",
   "what": "Run one action from the mobile-control screen without going into settings: open the developer options, open notification access, run a Labs tool by id, undo it,"
  },
  {
   "name": "call_contact",
   "what": "اتصال بحد من جهات الاتصال: بتكتب الاسم زي ما فتحي بيقوله («ماما»، «محمد»، «أستاذ أحمد») والجسر بيدوّر في جهات الاتصال بإذن القراءة، أو بتكتب الرقم لو قاله. الأد"
  },
  {
   "name": "take_photo",
   "what": "صورة من كاميرا الموبايل: بتفتح تطبيق الكاميرا (ACTION_IMAGE_CAPTURE)، أو كاميرا نوفا اللي جوه التطبيق لو الجهاز مفيهوش تطبيق كاميرا. هو اللي يدوس زرار التصوير. "
  },
  {
   "name": "whatsapp_summary",
   "what": "Read the WhatsApp notifications currently showing on the phone (sender and message preview, WhatsApp only) so you can summarize them. Use only when he asks abou"
  },
  {
   "name": "flashlight",
   "what": "Turn the phone flashlight on or off"
  },
  {
   "name": "set_volume",
   "what": "Set the phone media volume to a percent 0-100"
  },
  {
   "name": "set_setting",
   "what": "تغيّر إعداداتها من الشات: الصوت، الرد بالصوت، الصوت الناعم، الاحتياطي، فلتر الهدير، بدون نت، التفريغ السحابي، والمزوّد. list=الحالة."
  },
  {
   "name": "add_task",
   "what": "Add a task to the user day planner with priority 1 (high) to 3 (low) and an optional due text"
  },
  {
   "name": "list_tasks",
   "what": "List open tasks ordered by priority"
  },
  {
   "name": "complete_task",
   "what": "Mark a task done by its number in list_tasks"
  },
  {
   "name": "list_reminders",
   "what": "List upcoming reminders the user scheduled"
  },
  {
   "name": "cancel_reminder",
   "what": "Cancel an upcoming reminder by its number from list_reminders (id)"
  },
  {
   "name": "add_routine",
   "what": "Create a daily routine: every day at HH:MM (24h) Nova runs the given instruction (e.g. morning summary then read tasks). The routine runs when the app is opened"
  },
  {
   "name": "list_routines",
   "what": "List the daily routines"
  },
  {
   "name": "remove_routine",
   "what": "Remove a daily routine by its number in list_routines"
  },
  {
   "name": "add_place_alert",
   "what": "Alert the user by voice when he arrives near a named place (works only while Nova is open on screen). Provide the place name and the message to say."
  },
  {
   "name": "study_doc",
   "what": "Read a study document he saved inside the app, by name; with no name, list the saved documents. Only the documents saved in the app are reachable here, not arbi"
  },
  {
   "name": "build_app",
   "what": "Build a brand-new Android app from a complete single-file HTML page and package it as an APK via the app factory (takes about 1-2 minutes). Only use when the us"
  },
  {
   "name": "card_add",
   "what": "Add a review flashcard (front question, back answer) to a deck."
  },
  {
   "name": "card_next",
   "what": "Get the next flashcard that is due for review. Pass the grade (0 forgot, 1 hard, 2 good, 3 easy) for the previous card id to schedule it."
  },
  {
   "name": "tasbeeh",
   "what": "Counter for dhikr/tasbeeh. action: add (increase by n), get, reset. name is the dhikr phrase."
  },
  {
   "name": "wird_log",
   "what": "Log that the user completed a daily wird item (for example morning adhkar, Quran pages). With no item, show today status and the streak."
  },
  {
   "name": "hifz_log",
   "what": "Log Quran memorization progress: what was memorized or reviewed (text the user states, no quoting from memory), or show the log."
  },
  {
   "name": "muhasaba",
   "what": "Daily self-accounting log: score 1-10, what went well, what to improve. With no score, show the last 7 days summary."
  },
  {
   "name": "project_new",
   "what": "Create a project with a name and optional goal."
  },
  {
   "name": "project_task",
   "what": "Add a task to a project (name, task), or mark one done (done_index = task number from project_status)."
  },
  {
   "name": "project_status",
   "what": "Show a project progress percent, open tasks and recent log. With no name list all projects."
  },
  {
   "name": "project_log",
   "what": "Add a changelog entry to a project, or with final=true produce its final report text."
  },
  {
   "name": "time_log",
   "what": "Log minutes spent on an activity today."
  },
  {
   "name": "time_report",
   "what": "Report time spent per activity over the last N days (default 7)."
  },
  {
   "name": "compare_text",
   "what": "Compare two texts or file versions line by line and list what was added, removed."
  },
  {
   "name": "kb_add",
   "what": "Save a fact or snippet in the personal knowledge base with a title and tags."
  },
  {
   "name": "kb_search",
   "what": "Search the personal knowledge base (facts and snippets he saved with kb_add) by words. This is his own notes, not the books library and not files on the phone."
  },
  {
   "name": "salma_search",
   "what": "Search the on-device books library (sufism, spiritual sciences, dreams, yoga, medicine, architecture). Use it when he asks what a book says, or asks a religious"
  },
  {
   "name": "decision_add",
   "what": "Record a decision with its reason, so it can be recalled later."
  },
  {
   "name": "decision_search",
   "what": "Search past recorded decisions (empty query lists the latest)."
  },
  {
   "name": "weekly_report",
   "what": "Build a weekly report: tasks done and open, time spent, wird streak."
  },
  {
   "name": "decision_matrix",
   "what": "Weighted decision matrix. options: comma separated names. criteria: \"name:weight\" pairs comma separated. scores: JSON object {option:{criterion:score 0-10}}. Re"
  },
  {
   "name": "stats_summary",
   "what": "Statistics for a list of numbers (comma or space separated): mean, median, std dev, min, max, outliers, and linear trend slope in order."
  },
  {
   "name": "monte_carlo",
   "what": "Monte Carlo estimate from a three-point estimate (min, likely, max). Returns p10, p50, p90 and mean after many runs."
  },
  {
   "name": "redact_text",
   "what": "Mask emails, phone numbers, card numbers, ID numbers, IBANs and key-like secrets in a text before sharing it."
  },
  {
   "name": "secret_scan",
   "what": "Scan text or code for leaked secrets (API keys, tokens, private keys, passwords) and report types and positions with masked values."
  },
  {
   "name": "link_check",
   "what": "Heuristic phishing check of a URL (does not open it): suspicious host, shorteners, lookalike brands, odd characters."
  },
  {
   "name": "health_log",
   "what": "Log a personal health entry: kind is habit, symptom, medicine or visit. Never diagnose. With no entry, show the last entries (optional kind)."
  },
  {
   "name": "asset_add",
   "what": "Add an owned asset with optional warranty end date (YYYY-MM-DD), next maintenance date and notes."
  },
  {
   "name": "asset_list",
   "what": "List assets and flag expired or soon-expiring warranties and due maintenance."
  },
  {
   "name": "lab_log",
   "what": "Lab notebook: log an experiment entry with optional measured value and unit. With only experiment name, show its entries and basic uncertainty."
  },
  {
   "name": "net_check",
   "what": "Check the current network quality: connection type, estimated speed, and measured latency."
  },
  {
   "name": "make_tool",
   "what": "Make a small working tool inside the app for the user, from a fixed template: counter, checklist, timer, calc, notes, tracker or reminder. You never write code:"
  },
  {
   "name": "my_tools",
   "what": "List the tools Nova made for the user, or delete one of them. action=list shows them with their state; action=delete removes the one whose name matches query. B"
  },
  {
   "name": "nova_storage_scan",
   "what": "فحص المساحة: النماذج وقواعد البيانات والسجلات والكاش. parts:true يجيب الأجزاء بأحجامها. لا يحذف."
  },
  {
   "name": "nova_storage_delete_candidate",
   "what": "بعد التقرير: امسح ملفًا (path) أو جزءًا (part) بعد تأكيد المستخدم. مش للنماذج الشغالة ولا المكتبة."
  }
 ],
 "engines": [
  {
   "id": "tiny-voca-arz",
   "name": "مصري (tiny-voca)",
   "note": "tiny-voca على الجهاز · الصوت الافتراضي arzcs_female"
  },
  {
   "id": "tiny-voca-lv",
   "name": "لبناني (tiny-voca)",
   "note": "tiny-voca على الجهاز · الصوت الافتراضي lv_female"
  },
  {
   "id": "tiny-voca-sa",
   "name": "سعودي (tiny-voca)",
   "note": "tiny-voca على الجهاز · الصوت الافتراضي sacs_female"
  }
 ],
 "settings": [
  "nvTheme",
  "aiGModels2",
  "aiTtsModel",
  "aiModelModeUser",
  "aiModelMode",
  "aiModelPin",
  "aiVoicePick",
  "aiDeviceVoice",
  "geminiKey",
  "aiSkills",
  "aiProvider",
  "aiToolBlocked",
  "aiSqliteMig",
  "nvOrbMini",
  "aiBrainTier",
  "aiBrainProved",
  "aiLibSkills",
  "aiPacks",
  "aiSkSeed50",
  "aiSkSeed51",
  "aiSkSeed52",
  "aiMemPause",
  "aiDry",
  "aiPro",
  "aiNvLog",
  "aiChangeReq",
  "aiGhTok",
  "nvNotifiedVc",
  "aiBuildSeen",
  "nvOtaArt",
  "nvOtaVer",
  "nvOtaBase",
  "nvOtaPrev",
  "nvOtaSeq",
  "nvOtaTry",
  "nvOtaWhy",
  "nvOtaBadN",
  "nvOtaSha",
  "nvOtaAuto",
  "nvOtaMin",
  "nvRejectTries_",
  "nvOtaAt",
  "nvAutoAt",
  "nvAutoSaid",
  "aiCustomSkills",
  "aiMode",
  "aiOutside",
  "nvDayEvents",
  "nvSpeakUp",
  "aiPray",
  "aiTasbeeh",
  "aiDlPending",
  "aiNotes",
  "aiDiagLog",
  "nvLock",
  "geminiModel",
  "aiSrvLast",
  "aiGbad",
  "aiVoice",
  "aiNatural",
  "aiGeminiVoice",
  "aiGeminiStyle",
  "aiVoiceSeedSulafat",
  "aiWake",
  "aiAsrCloud",
  "aiMicQuiet",
  "aiAsrOffer",
  "nvRepairLast",
  "aiAdhkar",
  "aiAdhkarM",
  "aiAdhkarE",
  "aiDraftAttach",
  "aiMorning",
  "aiMorningT",
  "aiMorningDone",
  "aiQT",
  "nvTgHint",
  "aiBat",
  "aiInit",
  "aiLessons",
  "aiProjects",
  "aiReminders",
  "aiPromises",
  "aiTasks",
  "aiDlWifi",
  "nvOtaPending",
  "aiHistory",
  "aiBargeIn",
  "aiNabra",
  "aiRumble",
  "nvVoiceTiming",
  "aiNabraSpeed",
  "aiNatFB",
  "aiKtSlow",
  "aiKtSlowMs",
  "aiKt",
  "aiVoiceDiag",
  "aiPickSeed56",
  "aiGLive",
  "nvAvOn",
  "nvAvModel",
  "nvAvLight",
  "aiPiperOff69",
  "aiPiperEnable",
  "aiVoiceSrc",
  "aiElKey",
  "aiElVoice",
  "aiUserName",
  "geminiStyle"
 ],
 "audio": [
  {
   "id": "kt",
   "path": "KemetoneTts.speak -> KemetonePost.process",
   "filter": {
    "highPassHz": 70,
    "shelfHz": 6000,
    "shelfDb": 0,
    "targetPeak": 0.9,
    "speed": 1
   },
   "note": "صوت كيمتون: فلتر هدير 70 هرتز + تخفيف حدّة 0 dB من 6000 هرتز + المستوى 0.9."
  },
  {
   "id": "ar",
   "path": "NativeArz.speak -> tiny-voca ONNX",
   "filter": null,
   "note": "صوت tiny-voca: مفيش فلتر هدير ولا تخفيف حدّة على المسار ده."
  }
 ],
 "files": [
  "www/gate-dialog.js",
  "www/mic-layer.js",
  "www/models.json",
  "www/nova-barge.js",
  "www/nova-catalog-data.js",
  "www/nova-catalog-source.json",
  "www/nova-catalog.js",
  "www/nova-compose.js",
  "www/nova-core/context-engine.js",
  "www/nova-core/core.js",
  "www/nova-core/grounding-engine.js",
  "www/nova-core/intent-engine.js",
  "www/nova-core/log.js",
  "www/nova-core/memory-consent.js",
  "www/nova-day.js",
  "www/nova-develop.js",
  "www/nova-forge.js",
  "www/nova-identity.js",
  "www/nova-knowledge.js",
  "www/nova-lifecycle.js",
  "www/nova-models.js",
  "www/nova-modes.js",
  "www/nova-notes.js",
  "www/nova-pin.js",
  "www/nova-quick.js",
  "www/nova-repair.js",
  "www/nova-self.js",
  "www/nova-skill-capabilities.js",
  "www/nova-skills.js",
  "www/nova-speakup.js",
  "www/nova-state.js",
  "www/nova-tasks.js",
  "www/nova-tiers.js",
  "www/nova-toolbook.js",
  "www/nova-trace.js",
  "www/ort/ort.wasm.min.js",
  "www/personality-engine.js",
  "www/selfmap.json",
  "www/skill-consent.js",
  "www/speech-stream.js",
  "www/tool-result.js",
  "www/vendor/avatar3d.js",
  "www/vendor/pdf.min.js",
  "www/vendor/pdf.worker.min.js",
  "www/voice-layer.js",
  "knowledge/parts.json",
  "persona.json",
  "skills/index.tsv",
  "skills/skill-commands.tsv",
  "sufi/manifest.txt"
 ],
 "bridges": [
  "NovaVoice",
  "NovaAvatar",
  "NovaTg",
  "NovaTheme",
  "NovaBrain",
  "NovaDesktop",
  "NovaRecall",
  "NovaMemory",
  "NovaApk",
  "NovaVision",
  "NovaKnowledge",
  "NovaSelfLog",
  "NovaBand",
  "NovaContract",
  "NovaBridge",
  "NovaLifecycleNative",
  "NativeTts",
  "Android"
 ]
};
