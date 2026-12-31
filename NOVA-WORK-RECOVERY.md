# Nova phone execution integration — recovery point

Updated: 2026-12-29

## Repository and branches
- Repository: `fathyoman/app-factory`
- Working branch: `fix/nova-phone-intent-routing-20261229`
- Pull request: https://github.com/fathyoman/app-factory/pull/63
- Main synchronized through: `1deb814bf4da4f65b1a7b4c109f89a38d0a037d0`
- Current working head before this recovery-note update: `badbcc2f6d607d129631a033022f4f99a59a7fe9`
- Previous working checkpoint: `62ca2fcb20f209e187e1d4509ba0838e595dc204`
- Safety branch: `backup/pre-nova-agent-integration-20261229`
- Original baseline: `caab214c0f2e82ac5f0146e565912a42ce0f55fb`

## Work retained and completed in this branch
1. Direct Arabic screen actions and compound phone requests route to `phone_task`; ordinary code and memo writing are excluded.
2. Safe, explicitly requested phone actions do not show a redundant generic confirmation. Native risk and commitment gates remain authoritative.
3. The model router selects a vision-capable Gemini client for compound screen tasks when privacy and network conditions allow, with local text fallback on provider failure.
4. Screen-image capture fails closed when the foreground package cannot be read or is sensitive. The Android screenshot service repeats the sensitive-package check before and after capture.
5. Image request success is recorded from the provider's actual image-request result, not merely from a non-error text response.
6. Capability status exposes wireless debugging, Shizuku, root, and Accessibility separately. Prompt text no longer assumes a fixed primary transport.
7. Wake-word startup checks RECORD_AUDIO and recogniser availability before opening the microphone. The normal-chat foreground hook respects the user's manual-off setting.
8. Added source-level tests for compound routing, remote-vision fallback, unreadable foreground protection, and microphone permission gating.

## Explicit limitations
- Wake listening remains foreground-only. Background always-on listening needs a dedicated microphone foreground service, persistent notification, Android policy review, and physical-device testing.
- Screen vision is a per-step screenshot sent to the eligible model, not continuous video streaming.
- Accessibility must be enabled by the user and the target app must be in Nova Control's allowlist.
- Sensitive actions (money, security, deletion, sending, password entry, and commitment controls) remain gated; this work does not bypass Android permissions or confirmations.
- مسار `ToolLoop` (موديل غير GGUF): أدواته `time` و`web_fetch` بس — مفيش أدوات بتغيّر حاجة عليه، فمفيش خطر إرسال مكرر. `ToolLoop.kt` سطح محمي (`android-tools`) ومفيهوش منع تكرار عام؛ **لو اتضافت أداة بتغيّر حاجة للمسار ده بعدين، منع التكرار لازم يتضاف في `ToolLoop.kt` نفسه بإذن AUTH قبل ما الأداة تشتغل.** المسار المحلي `QwenToolLoop` محمي بمنع التكرار جواه.
- إشعار موافقة الأداة بيستخدم `NOTIFICATION_ID` واحد (7105): سؤالين متزامنين بيمسحوا إشعار بعض. واحد في المرة كفاية للاستخدام العادي، لكن مش مضمون لو أكتر من محادثة سألت في نفس اللحظة.
- `SqliteVecStore.all(limit)` بترجّع **آخر** ٢٠ ألف صف. `reindex` بيمشي عليها، فالصفوف الأقدم من كده مش هتاخد فيكتور أبدًا، و`status` بيحسب `rows`/`vecs` على آخر ٢٠ ألف بس. الإصلاح محتاج مسح بالصفحات (cursor) مش بـ`all`.
- `rows`/`vecs` مش ظاهرين في الواجهة، و«فحص ذاتي» مابيثبتش إن `reindex` صلّح صفوف قديمة. إثبات الإصلاح محتاج حقل في `status` تعرضه الصفحة (محمي).

## Verification still required on the synchronized head
- Run Node tests: `ai-agent/control-route.test.mjs`, `ai-agent/phone-task.test.mjs`, `ai-agent/capability-answer.test.mjs`, and relevant tool-result tests.
- Run Kotlin/JVM tests and the Android release build.
- Run the generated self-map check.
- Verify the APK and native libraries are built from this exact commit.
- Test on a physical Android device: Accessibility allowlist, foreground app changes, sensitive-screen redaction, wake listening in normal chat, and actual phone-task completion.
- Do not mark this work production-verified or merge PR 63 until those checks pass.
