package com.concerto.tone

import android.content.Intent
import android.net.Uri
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File

class MainActivity : FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "concerto").setMethodCallHandler { call, result ->
            when (call.method) {
                "rate" -> result.success(intent.getIntExtra("com.concerto.extra.SAMPLE_RATE", 44100))
                "send" -> {
                    File(cacheDir, "tone.wav").writeBytes(call.arguments as ByteArray)
                    setResult(
                        RESULT_OK,
                        Intent()
                            .setData(Uri.parse("content://$packageName.tone/tone.wav"))
                            .putExtra("com.concerto.extra.NAME", "Tone")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                    result.success(null)
                    finish()
                }
                else -> result.notImplemented()
            }
        }
    }
}
