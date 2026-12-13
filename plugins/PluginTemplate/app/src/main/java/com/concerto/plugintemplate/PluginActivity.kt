package com.concerto.plugintemplate

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A starting point for a Concerto effect plugin. Concerto starts this activity with the selected clip as a WAV
 * (intent.data, 16-bit PCM). This one halves the volume and sends the result back. To make your own plugin,
 * replace process() and the small window in onCreate. See PLUGINS.md in the Concerto project for the full rules.
 */
class PluginActivity : Activity() {
    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply { setColor(0xFF14171F.toInt()); cornerRadius = dp(16).toFloat() }
        }
        card.addView(TextView(this).apply {
            text = "Quieter (template)"
            textSize = 18f
            setTextColor(0xFFE8ECF4.toInt())
        })
        status = TextView(this).apply {
            text = if (intent?.data == null) "Open this from Concerto: select a clip, then Effect and Quieter." else "Ready. This makes the selected clip half as loud."
            textSize = 14f
            setTextColor(0xFF8A93A6.toInt())
            setPadding(0, dp(10), 0, dp(16))
        }
        card.addView(status)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        row.addView(button("Cancel", 0xFF2B3240.toInt()) { setResult(RESULT_CANCELED); finish() })
        row.addView(button("Apply", 0xFF5B8CFF.toInt()) { apply() })
        card.addView(row)
        setContentView(card)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setDimAmount(0.55f)
    }

    private fun button(label: String, color: Int, click: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(0xFFE8ECF4.toInt())
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(6).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) }
        setOnClickListener { click() }
    }

    /** The part to replace. wav is the whole input file; return the whole output file. */
    private fun process(wav: ByteArray): ByteArray {
        val out = wav.copyOf()
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        var i = 44 // Concerto sends a plain 44 byte header followed by 16-bit samples
        while (i + 1 < out.size) {
            b.putShort(i, (b.getShort(i) * 0.5f).toInt().toShort())
            i += 2
        }
        return out
    }

    private fun apply() {
        val input = intent?.data
        if (input == null) { Toast.makeText(this, "Start this from Concerto.", Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT < 29) { Toast.makeText(this, "Needs Android 10 or newer.", Toast.LENGTH_LONG).show(); return }
        status.text = "Working..."
        Thread {
            var result: Uri? = null
            try {
                val wav = contentResolver.openInputStream(input)?.use { it.readBytes() }
                if (wav != null && wav.size > 44) {
                    val v = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "Quieter-" + System.currentTimeMillis() + ".wav")
                        put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/Concerto Plugin Template")
                    }
                    val u = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v)
                    if (u != null) {
                        contentResolver.openOutputStream(u)?.use { it.write(process(wav)) }
                        result = u
                    }
                }
            } catch (e: Exception) {
            }
            runOnUiThread {
                if (result == null) { status.text = "Could not process the audio."; return@runOnUiThread }
                setResult(RESULT_OK, Intent().apply {
                    data = result
                    putExtra("com.concerto.extra.NAME", "Quieter")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                finish()
            }
        }.start()
    }
}
