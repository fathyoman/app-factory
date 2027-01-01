package com.builder.htmlapp.nativeui

import android.app.Activity
import android.util.Log
import com.builder.htmlapp.localbrain.Approval
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.QwenToolLoop
import com.builder.htmlapp.localbrain.ToolSkillAdapter
import java.util.concurrent.Executors

/**
 * المرحلة ٧: الموديل بيختار أداة بنفسه.
 *
 * الشات العادي بيمشي حتمي ([NativeIntent]) وبعدها رد متدفّق. ده مسار تالت، **مقفول افتراضيًا**
 * بمفتاح مستقل (`nova_tool_loop`)، بيتفتح بس لما الموديل يطلب أداة من القايمة المسموحة:
 * نفس أدوات القراءة، عن طريق [QwenToolLoop] اللي في المشروع أصلًا ومتست.
 *
 * حاجتين صريحتين:
 *  - الرد هنا **مش متدفّق**: الحلقة بتسأل الموديل خطوة خطوة، والنص بيظهر لما يخلص.
 *  - الحلقة بتقرا من محرك GGUF ([GgufBrain.generateRaw]) لأنها بتبني البرومبت كامل بنفسها.
 *    لو المحرك المختار LiteRT، بنرفض بهدوء وبنرجع للمسار العادي بدل ما نحمّل محرك تاني في الرام.
 */
object NativeAgent {

    const val TAG = "NOVA_TOOLS"

    /** سقف خطوات صغير بقصد: كل خطوة نداء موديل كامل على موبايل. */
    const val MAX_STEPS = 3

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-native-agent").apply { isDaemon = true }
    }

    /** الحلقة متاحة للمحرك ده؟ */
    fun available(act: Activity): Boolean = try {
        EngineChoice.get(act.applicationContext) == EngineKind.GGUF
    } catch (_: Throwable) {
        false
    }

    fun reply(act: Activity, system: String, said: String, done: (NativeBrain.Answer) -> Unit) {
        val app = act.applicationContext
        worker.execute {
            val answer = try {
                val skills = NativeSkills.read { tool, query ->
                    val a = NativeToolRunner.runBlocking(act, tool, if (query.isBlank()) said else query)
                    a.ok to a.text
                }
                val loop = QwenToolLoop(
                    generate = { prompt ->
                        when (val r = GgufBrain.generateRaw(app, prompt)) {
                            is GenResult.Ok -> r.text
                            is GenResult.Failed -> throw IllegalStateException(r.reason)
                        }
                    },
                    skills = skills.map { ToolSkillAdapter(it) },
                    /* كل الأدوات قراءة، فالموافقة مش بتتسأل. لو أداة محتاجة موافقة دخلت يوم،
                       الجواب الافتراضي «مرفوض» — مش «موافق» بالغلط. */
                    approve = { Approval.DENIED },
                    log = { line -> Log.i(TAG, line) },
                    maxSteps = MAX_STEPS,
                    system = system
                )
                NativeBrain.Answer.Ok(loop.run(said).trim())
            } catch (t: Throwable) {
                NativeBrain.Answer.Failed(t.message ?: t.javaClass.simpleName, "ENGINE")
            }
            done(answer)
        }
    }
}
