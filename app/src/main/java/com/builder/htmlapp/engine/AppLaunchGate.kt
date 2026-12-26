package com.builder.htmlapp.engine

import android.content.Context
import android.content.Intent

/**
 * البوابة الواحدة لفتح أي تطبيق.
 *
 * كل مسار بيفتح تطبيق — الوكيل (NovaUiController)، الأوامر المباشرة (NovaCommands)،
 * وجسر الصفحة (MainActivity.openAppNow) — لازم يعدي من هنا. قبل كده كان كل مسار بيقرر لوحده:
 * واحد بيتأكد إن التطبيق مش مالي بس، وواحد بيبدأ من غير أي سياسة أصلاً.
 *
 * القواعد: القايمة المحفوظة عند المستخدم هي المسموح (AppPolicy)، وقايمة فاضية = مفيش تطبيق،
 * والتطبيقات المالية ممنوعة دايمًا. مفيش وضع متساهل ومفيش فلاج بيفتح البوابة.
 */
object AppLaunchGate {
    const val PREFS = "nova_policy"
    const val KEY = "allowed"

    /** القايمة اللي المستخدم حطها بنفسه في شاشة التحكم. */
    fun allowed(ctx: Context): Set<String> =
        AppPolicy.parse(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun may(ctx: Context, pkg: String): Boolean =
        pkg.isNotEmpty() && AppPolicy.isAllowed(allowed(ctx), pkg)

    /** تطبيق مرشح: باكدج + الاسم اللي بيشوفه المستخدم. */
    data class Cand(val pkg: String, val label: String)

    /**
     * الاختيار نفسه، نقي من غير سياق: الاسم بالظبط الأول، بعدين الاحتواء، وبس من اللي مسموح.
     * القايمة الفاضية بترجع null دايمًا.
     */
    fun pick(candidates: List<Cand>, query: String, allowed: Set<String>): String? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val usable = candidates.filter { AppPolicy.isAllowed(allowed, it.pkg) }
        val exact = usable.firstOrNull { it.label.lowercase() == q || it.pkg.equals(q, true) }
        if (exact != null) return exact.pkg
        return usable.firstOrNull {
            it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q)
        }?.pkg
    }

    /** يفتح تطبيق بالباكدج، بس لو مسموح. بيرجع false لما يكون ممنوع أو مش متثبت. */
    fun launch(ctx: Context, pkg: String): Boolean {
        if (!may(ctx, pkg)) return false
        return try {
            val li = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(li)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** يفتح بالاسم اللي المستخدم قاله. بيرجع الباكدج اللي اتفتح، أو null. */
    /**
     * التطبيق موجود على الموبايل؟ (من غير ما نسأل هل مسموح).
     * ٢٦ ديسمبر: «كلرنوت» — الرسالة كانت بتقول «مش مسموح» على تطبيق تاني، ولازم نفرّق بين
     * «مش موجود» و«موجود بس مقفول» قبل ما نتكلم.
     */
    fun installedPackage(ctx: Context, name: String): String? {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN, null)
        main.addCategory(Intent.CATEGORY_LAUNCHER)
        val cands = try {
            pm.queryIntentActivities(main, 0).map {
                Cand(it.activityInfo.packageName, it.loadLabel(pm)?.toString() ?: "")
            }
        } catch (t: Throwable) {
            return null
        }
        return pick(cands, name, cands.map { it.pkg }.toSet())
    }

    fun launchByName(ctx: Context, name: String): String? {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN, null)
        main.addCategory(Intent.CATEGORY_LAUNCHER)
        val cands = try {
            pm.queryIntentActivities(main, 0).map {
                Cand(it.activityInfo.packageName, it.loadLabel(pm)?.toString() ?: "")
            }
        } catch (t: Throwable) {
            return null
        }
        val pkg = pick(cands, name, allowed(ctx)) ?: return null
        return if (launch(ctx, pkg)) pkg else null
    }
}
