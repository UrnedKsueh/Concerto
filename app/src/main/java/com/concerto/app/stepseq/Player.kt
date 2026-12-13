package com.concerto.app.stepseq

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.max

class Player {
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var loopFrames = 0
    @Volatile private var pending: FloatArray? = null
    private var startFrame = 0
    private var totalFrames = 0
    private val main = Handler(Looper.getMainLooper())

    val playing: Boolean get() = running

    /** Swaps in a newly rendered buffer of the same timing, the audio carries on from the same spot. */
    fun swap(b: FloatArray) {
        if (running) pending = b
    }

        fun positionFrames(): Int {
        val t = track ?: return 0
        val head = try { t.playbackHeadPosition } catch (e: Exception) { 0 }
        val p = startFrame + head
        return if (loopFrames > 0 && p >= loopFrames) (p - loopFrames) % loopFrames else p
    }

        fun play(buf: FloatArray, loopFrames: Int, startFrame: Int, onEnd: () -> Unit): Boolean {
        stop()
        val frames = buf.size / 2
        if (frames == 0) return false
        val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minBuf <= 0) return false
        val at = try {
            AudioTrack.Builder()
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
                .setBufferSizeInBytes(max(minBuf, SR / 5 * 8))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            return false
        }
        this.loopFrames = loopFrames
        this.startFrame = startFrame.coerceIn(0, frames - 1)
        totalFrames = frames
        track = at
        running = true
        at.play()
        pending = null
        thread = Thread {
            val chunk = 4096
            var data = buf
            var nFrames = frames
            var pos = this.startFrame
            var end = if (loopFrames > 0) loopFrames else nFrames
            while (running) {
                val nb = pending
                if (nb != null) {
                    pending = null
                    data = nb
                    nFrames = nb.size / 2
                    end = if (loopFrames > 0) minOf(loopFrames, nFrames) else nFrames
                    if (pos >= end) pos = if (loopFrames > 0) 0 else end
                }
                if (pos >= end) {
                    if (loopFrames > 0) pos = 0 else break
                }
                val n = minOf(chunk, end - pos)
                var w = 0
                while (w < n * 2 && running) {
                    val k = at.write(data, pos * 2 + w, n * 2 - w, AudioTrack.WRITE_BLOCKING)
                    if (k <= 0) { running = false; break }
                    w += k
                }
                pos += n
            }
            if (running && loopFrames == 0) {
                var guard = 0
                while (running && at.playbackHeadPosition < nFrames - this.startFrame && guard < 400) {
                    try { Thread.sleep(10) } catch (e: InterruptedException) { break }
                    guard++
                }
            }
            val wasRunning = running
            running = false
            try { at.stop() } catch (e: Exception) { }
            at.release()
            if (track === at) track = null
            if (wasRunning) main.post(onEnd)
        }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        return true
    }

    fun stop() {
        running = false
        thread?.let { try { it.join(300) } catch (e: InterruptedException) { } }
        thread = null
    }

    companion object {
                fun oneShot(r: Synth.Rendered) {
            val buf = r.interleaved()
            if (buf.isEmpty()) return
            Thread {
                var at: AudioTrack? = null
                try {
                    at = AudioTrack.Builder()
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
                        .setBufferSizeInBytes(buf.size * 4)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()
                    at.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
                    at.play()
                    Thread.sleep((buf.size / 2L * 1000L / SR) + 80L)
                } catch (e: Exception) {
                } finally {
                    try { at?.stop() } catch (e: Exception) { }
                    at?.release()
                }
            }.start()
        }
    }
}
