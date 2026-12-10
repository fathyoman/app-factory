package com.builder.htmlapp

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.method.ScrollingMovementMethod
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.builder.htmlapp.localbrain.AiMode
import com.builder.htmlapp.localbrain.AiSettings
import com.builder.htmlapp.localbrain.AndroidProbes
import com.builder.htmlapp.localbrain.BrainState
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.LoadResult
import com.builder.htmlapp.localbrain.LocalBrain
import com.builder.htmlapp.localbrain.LocalChat
import com.builder.htmlapp.localbrain.LocalMemory
import com.builder.htmlapp.localbrain.ModelFileCheck
import com.builder.htmlapp.localbrain.SqliteMemoryStore
import java.io.File

/**
 * Developer-only test screen for the local brain. Debug builds only. Not linked from the main chat.
 * It never downloads anything: the model file is placed by hand (adb push, or the "Pick model file" button,
 * which copies a file the developer chose into app-private storage after a free-space check).
 */
class LocalBrainDevActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var reply: TextView
    private lateinit var metrics: TextView
    private lateinit var errors: TextView
    private lateinit var input: EditText
    private lateinit var chat: LocalChat
    private val convId = "dev-test"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val brain = LocalBrain.manager(this)
        chat = LocalChat(brain, LocalMemory(SqliteMemoryStore(this)), convId)
        val settings = AiSettings.from(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        fun tv(text: String = "") = TextView(this).apply { this.text = text; textSize = 13f }
        fun btn(label: String, onClick: () -> Unit) = Button(this).apply { text = label; setOnClickListener { onClick() } }

        root.addView(tv("Nova local brain (developer test, debug build only)").apply { textSize = 16f })
        status = tv(); root.addView(status)
        root.addView(tv("Model file: ${LocalBrain.modelFile(this)}"))
        root.addView(tv("Expected size about ${ModelFileCheck.KNOWN_MODEL_BYTES / 1_000_000} MB. Nothing is downloaded by the app."))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(btn("Load") { runBg { doLoad() } })
        row.addView(btn("Unload") { brain.unload(); refresh() })
        row.addView(btn("Pick model file") { pickModel() })
        root.addView(row)

        val mode = Spinner(this)
        val names = listOf("Gemini (current)", "Local Gemma (test)", "Auto (test, off by default)")
        mode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        mode.setSelection(settings.mode.ordinal)
        val autoBox = CheckBox(this).apply { text = "Allow Auto mode (test)"; isChecked = settings.autoEnabled }
        autoBox.setOnCheckedChangeListener { _, c -> settings.autoEnabled = c }
        mode.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                settings.mode = AiMode.values()[pos]
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        root.addView(tv("AI mode:")); root.addView(mode); root.addView(autoBox)
        root.addView(tv("This test box always talks to Gemma. The selector above sets the mode the router reads; Gemini stays the default."))

        input = EditText(this).apply { hint = "Type a test message"; minLines = 2 }
        root.addView(input)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(btn("Send to Gemma") { runBg { doSend() } })
        row2.addView(btn("Clear memory") { runBg { LocalMemory(SqliteMemoryStore(this)).clearAll(); uiAppend(errors, "memory cleared") } })
        root.addView(row2)
        reply = tv("Reply: ").apply { movementMethod = ScrollingMovementMethod() }
        metrics = tv("Metrics: none yet")
        errors = tv("Log:")
        root.addView(reply); root.addView(metrics); root.addView(errors)
        setContentView(ScrollView(this).apply { addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        refresh()
    }

    private fun runBg(f: () -> Unit) { Thread { try { f() } catch (t: Throwable) { uiAppend(errors, "ERROR ${t.javaClass.simpleName}: ${t.message}") } }.start() }
    private fun uiAppend(v: TextView, s: String) = runOnUiThread { v.append("\n$s") }

    private fun refresh() = runOnUiThread {
        val b = LocalBrain.manager(this)
        val label = when (b.state) {
            BrainState.NOT_LOADED -> "not loaded"; BrainState.LOADING -> "loading"
            BrainState.READY -> "ready"; BrainState.ERROR -> "error"
        }
        val ramMb = AndroidProbes.totalRamBytes(this) / 1_048_576
        status.text = "Model state: $label   (device RAM $ramMb MB, free storage ${AndroidProbes.freeBytes(filesDir) / 1_048_576} MB)"
        errors.text = "Log:\n" + b.log.all().takeLast(30).joinToString("\n")
        val lm = b.lastLoadMetrics; val rm = b.lastReplyMetrics
        metrics.text = buildString {
            append("Metrics (measured on this device):")
            lm?.let { append("\nload: ${it.loadMs} ms; PSS ${it.after?.pssKb} kB; Java heap ${it.after?.javaHeapUsedKb} kB; native heap ${it.after?.nativeHeapKb} kB") }
            rm?.let { append("\nfirst chunk: ${it.firstChunkMs} ms; total: ${it.totalMs} ms; chars: ${it.chars}; chars/sec: ${it.charsPerSec?.let { c -> "%.1f".format(c) }}; tokens/sec: not measurable (runtime gives no token count); PSS ${it.memory?.pssKb} kB") }
            append("\nfailures this session: ${b.failureCount}")
        }
    }

    private fun doLoad() {
        runOnUiThread { status.text = "Model state: loading" }
        val r = LocalBrain.manager(this).load()
        if (r is LoadResult.Failed) uiAppend(errors, "load failed: ${r.reason}")
        refresh()
    }

    private fun doSend() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        runOnUiThread { reply.text = "Reply: "; status.text = "Model state: working" }
        val r = chat.send(text) { piece -> runOnUiThread { reply.append(piece) } }
        if (r is GenResult.Failed) uiAppend(errors, "send failed: ${r.reason}")
        refresh()
    }

    private fun pickModel() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        startActivityForResult(i, 77)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (requestCode != 77 || resultCode != RESULT_OK) return
        runBg {
            val dest = LocalBrain.modelFile(this)
            dest.parentFile?.mkdirs()
            val size = contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            val free = AndroidProbes.freeBytes(dest.parentFile ?: filesDir)
            if (size > 0 && free in 0 until size + 300L * 1024 * 1024) {
                uiAppend(errors, "not enough free storage to copy: need ${size / 1_048_576 + 300} MB, have ${free / 1_048_576} MB"); return@runBg
            }
            val tmp = File(dest.absolutePath + ".part")
            contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
            val check = ModelFileCheck.check(File(tmp.absolutePath.removeSuffix(".part")).let { tmp.renameTo(it); it })
            uiAppend(errors, if (check.ok) "model copied: ${check.sizeBytes} bytes, header ok" else "copied file rejected: ${check.reason}")
            if (!check.ok) dest.delete()
            refresh()
        }
    }
}
