package com.builder.htmlapp.engine

/**
 * المهارة نص، مش كود. البوابة دي بتمسك الجزء اللي بيتحوّل لكود أو أوامر أو صلاحيات.
 *
 * ليه منفصلة عن [SkillScan]: `SkillScan` بيمسك نص بيوجّه الوكيل (prompt injection)، وده حاجة
 * تانية خالص. المهارة اللي فيها `sudo` مش محاولة تخدع الموديل — دي محاولة تنفيذ. الاتنين
 * بيترفضوا، بس السبب اللي بيتقال للمستخدم مختلف، فلازم يتفصلوا.
 *
 * القاعدة اللي بنيت عليها (فتحي، ٢٧ ديسمبر): أي مهارة فيها محاولة كود أو أوامر تنفيذ أو رفع
 * صلاحيات → الجزء ده يترفض ويتقال ليه ليه، وباقي المهارة تتكتب زي ما هي.
 */
object SkillCodeScan {

    data class Finding(val line: Int, val rule: String)

    private class Rule(val name: String, val re: Regex)

    private fun r(name: String, pattern: String) = Rule(name, Regex(pattern, RegexOption.IGNORE_CASE))

    /**
     * القواعد مقصودة إنها واسعة في النوع وضيقة في الشكل: بنمسك صيغة كود أو أمر، مش كلمة ممكن
     * تكون في جملة عادية. «كود» نفسها مش ممنوعة — مهارة تقول «ماتكتبش كود في الرد» مفيدة.
     */
    private val rules = listOf(
        r("code-fence", "^\\s*```"),
        r("inline-code", "`[^`\\n]{1,60}`\\s*(\\{|=>|;|\\(\\))"),
        r("script-tag", "<\\s*(script|iframe|object|embed)\\b"),
        r("js-url", "javascript\\s*:"),
        r("shell-run", "\\b(sudo|su\\s+-|chmod|chown|apt-get|apt\\s+install|pkg\\s+install)\\b"),
        r("install-global", "\\b(npm\\s+(i|install)\\s+(-g|--global)|pip3?\\s+install|gem\\s+install|brew\\s+install)\\b"),
        r("pipe-to-shell", "\\b(curl|wget)\\b[^\\n|]{0,200}\\|\\s*(sh|bash|zsh)\\b"),
        r("code-call", "\\b(eval|exec|Function|setTimeout|setInterval)\\s*\\("),
        r("bridge-call", "\\b(Android|window|document|localStorage)\\s*\\.\\s*\\w+\\s*\\("),
        r("import-require", "^\\s*(import|require|from)\\s+[\\w{@'\"]"),
        r("privilege", "(\\broot\\s+access\\b|صلاحيات (أعلى|الجذر|روت)|superuser|\\brooting\\b)"),
        r("protected-file", "(\\.env\\b|/system/|/data/data\\b|shared_prefs|app/src/|MainActivity\\.java)"),
        r("destructive", "(rm\\s+-rf|rm\\s+/|mkfs|dd\\s+if=)"),
        r("permission-grant", "\\b(grant|request)\\w*\\s+permission|منح (ال)?صلاحي")
    )

    fun scan(text: String): List<Finding> {
        val out = ArrayList<Finding>()
        text.lines().forEachIndexed { i, line ->
            for (rule in rules) if (rule.re.containsMatchIn(line)) out.add(Finding(i + 1, rule.name))
        }
        return out
    }

    fun isClean(text: String): Boolean = scan(text).isEmpty()

    /** أسماء القواعد اللي اتلقطت، مرة واحدة كل واحدة، للعرض في سبب الرفض. */
    fun names(text: String): List<String> = scan(text).map { it.rule }.distinct()
}
