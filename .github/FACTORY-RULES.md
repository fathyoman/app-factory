# قواعد المصنع — إلزامية

> **أي وكيل أو شخص يبدأ شغل في الريبو ده يقرا الملف ده الأول.**
> مش نصيحة ولا سياق خلفي: ده شرط قبل أي كتابة. اللي مش قاريه ميعملش commit.

**Read this file before your first commit. Writing to this factory and pushing to `main` is allowed
for exactly three people (below). Every release goes live the moment it is published.**

## ١) الكتابة على المصنع لثلاثة بس

الكتابة على المصنع (والدفع على `main`) مسموحة لثلاثة بس:

| مين | الهوية |
| --- | --- |
| فتحي محمد | صاحب المصنع |
| بيان | الوكيل `agent-01M815981PQR3BXPQB3FJ9SQBX` |
| سلمى | `+201061435100` |

أي وكيل أو شخص تاني ممنوع يكتب أو يدفع على `main`. شغله يروح على فرع، ويتفتح PR، ويتدمج بعد
CI أخضر وموافقة واحدة من التلاتة.

**الحدّ لازم يتقال بصراحة:** كل الوكلاء بيدفعوا بتوكن فتحي نفسه، فGitHub مش بيفرّق بينهم بالحساب.
القفل الفعلي اللي موجود هو: منع الدفع المباشر على `main` + PR إلزامي + CI أخضر إلزامي + الملف ده.
مفيش قفل تقني بيمنع وكيل بعينه من الكتابة، واللي يقول غير كده بيوعد بحاجة مش موجودة.

## ٢) أي نسخة تنزل تبقى هي الشغالة على طول

- مفيش «نسخة تجريبية» تقعد مستنية حد يرقّيها. النشر الافتراضي `prerelease=false` ومعاه `--latest`.
- السبب: الصفحة بترفض أي `prerelease` (`nvUpFind` في `ai-agent/index.html`)، فنسخة تتنشر
  `prerelease` معناها نسخة موجودة على الريليز ومحدش بيعرضها كتحديث. ده اللي حصل مع `nova-1372`:
  اتنشرت `prerelease`، والتطبيق فضل يقول لفتحي «إنت على أحدث نسخة (1370)» وهي منشورة.
- الـ`prerelease` لسه موجود كاختيار صريح (`prerelease=true`) لو حد احتاجه بإيده. بس مش الافتراضي.
- الحارس على القاعدة: `ReleaseWorkflowTest.everyReleaseGoesLiveWhenItIsPublished` و
  `ai-agent/updater-prerelease.test.mjs` (بيتأكد إن النسخة الكاملة بتتعرض كتحديث على طول).

## ٣) النسخة ما تنزلش غير لما تبقى هي فعلًا اللي على `main`

النشر بيرفض أي run مش ناجح، أو مش من `main`، أو من كوميت غير اللي على `main`، أو كوميت مش أخضر
(`publish-release.yml`: «The run must be a successful main build of this exact commit» و
«The commit itself must be green»). مفيش استثناءات بإيد.
