package com.concerto.app.pianoroll

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

/**
 * Plays notes while you press them: a note starts when you press and keeps sounding (following the sustain of
 * Env 1) until you let go, then it releases. It runs the same synth voices as the pattern renderer, a small block
 * at a time, and the effects (chorus, delay, reverb) run over the live sound too, so what you hear while playing
 * matches what gets rendered.
 *
 * noteOn and noteOff are cheap and can be called from the UI thread. The audio thread starts when the first note
 * is played and stops by itself a few seconds after the last sound has died away.
 */
class LiveSynth {
    /** Stands for one pressed key. Hand it back to noteOff when the key is let go. */
    class Handle(val pitch: Int)

    private class Cmd(val h: Handle, val patch: Patch?, val vel: Int, val bpm: Int)
    private class Item(val h: Handle, val voice: Synth.Voice)

    private val cmds = ConcurrentLinkedQueue<Cmd>()
    private val lock = Any()
    private var gen = 0
    private var running = false
    private var seedCounter = 1L

    fun noteOn(patch: Patch, pitch: Int, vel: Int, bpm: Int): Handle {
        val h = Handle(pitch)
        cmds.add(Cmd(h, patch.copy(), vel, bpm))
        ensureRunning()
        return h
    }

    fun noteOff(h: Handle) {
        cmds.add(Cmd(h, null, 0, 0))
    }

    /** Stops the audio thread and frees the audio track. Playing a note again starts it again. */
    fun shutdown() {
        synchronized(lock) {
            gen++
            running = false
        }
        cmds.clear()
    }

    private fun ensureRunning() {
        var g = 0
        synchronized(lock) {
            if (running) return
            running = true
            gen++
            g = gen
        }
        val mine = g
        val t = Thread { loop(mine) }
        t.priority = Thread.MAX_PRIORITY
        t.isDaemon = true
        t.start()
    }

    private fun makeTrack(): AudioTrack? {
        return try {
            val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            if (minBuf <= 0) return null
            val b = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuf, BLOCK * 8 * 6))
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= 26) b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            b.build()
        } catch (e: Exception) {
            null
        }
    }

    private fun fxSignature(p: Patch, bpm: Int): String =
        "" + p.chorus + "," + p.delayMix + "," + p.delayDiv + "," + p.delayFb + "," + p.reverbMix + "," + p.reverbSize + "," + bpm

    /** Keeps loud chords from clipping hard: bends the peaks over 0.9 instead. */
    private fun soft(x: Float): Float {
        val a = abs(x)
        if (a < 0.9f) return x
        val y = 0.9f + 0.1f * tanh(((a - 0.9f) / 0.1f).toDouble()).toFloat()
        return if (x < 0f) -y else y
    }

    /** True when this audio thread was replaced or shut down, or has been idle long enough to give the audio track back. */
    private fun shouldStop(g: Int, noVoices: Boolean, idleLong: Boolean): Boolean {
        return synchronized(lock) {
            if (g != gen) {
                true
            } else if (noVoices && idleLong && cmds.isEmpty()) {
                running = false
                true
            } else {
                false
            }
        }
    }

    private fun markStopped(g: Int) {
        synchronized(lock) {
            if (g == gen) {
                running = false
            }
        }
    }

    private fun loop(g: Int) {
        val at = makeTrack()
        if (at == null) {
            markStopped(g)
            cmds.clear()
            return
        }
        val items = ArrayList<Item>()
        val bl = FloatArray(BLOCK)
        val br = FloatArray(BLOCK)
        val out = FloatArray(BLOCK * 2)
        var master: Synth.Master? = null
        var fxSig = ""
        var tailFrames = 0L
        var idle = 0L
        try {
            at.play()
            while (true) {
                if (shouldStop(g, items.isEmpty(), idle > tailFrames + IDLE_FRAMES)) break

                // Key presses and releases that came in since the last block.
                while (true) {
                    val c = cmds.poll() ?: break
                    val p = c.patch
                    if (p != null) {
                        try {
                            val spb = 60.0 / max(1, c.bpm)
                            val sig = fxSignature(p, c.bpm)
                            if (master == null || (items.isEmpty() && sig != fxSig)) {
                                master = Synth.Master(p, spb)
                                fxSig = sig
                            }
                            tailFrames = (Synth.fxTail(p, spb) * SR).toLong()
                            seedCounter++
                            val seed = c.h.pitch * 7919L + seedCounter * 104729L
                            items.add(Item(c.h, Synth.Voice(p, c.h.pitch, c.vel, seed, -1)))
                            idle = 0L
                        } catch (e: Exception) {
                        }
                    } else {
                        for (item in items) if (item.h === c.h) item.voice.release()
                    }
                }

                val quiet = items.isEmpty() && idle > tailFrames
                if (quiet) {
                    java.util.Arrays.fill(out, 0f)
                    idle += BLOCK
                } else {
                    java.util.Arrays.fill(bl, 0f)
                    java.util.Arrays.fill(br, 0f)
                    var k = 0
                    while (k < items.size) {
                        if (items[k].voice.render(bl, br, 0, BLOCK)) k++ else items.removeAt(k)
                    }
                    if (items.isEmpty()) idle += BLOCK else idle = 0L
                    master?.process(bl, br, 0, BLOCK)
                    for (j in 0 until BLOCK) {
                        out[j * 2] = soft(bl[j])
                        out[j * 2 + 1] = soft(br[j])
                    }
                }

                var w = 0
                var failed = false
                while (w < out.size) {
                    val n = at.write(out, w, out.size - w, AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) { failed = true; break }
                    w += n
                }
                if (failed) {
                    markStopped(g)
                    break
                }
            }
        } catch (e: Exception) {
            markStopped(g)
        } finally {
            try { at.pause(); at.flush() } catch (e: Exception) { }
            try { at.stop() } catch (e: Exception) { }
            at.release()
        }
    }

    private companion object {
        const val BLOCK = 256
        /** How long the audio thread stays alive, after the sound and its effect tail are gone, ready for the next key. */
        const val IDLE_FRAMES = 6L * SR
    }
}
