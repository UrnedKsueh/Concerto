package com.concerto.app

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class Decoded(val left: FloatArray, val right: FloatArray?)

object AudioDecoder {
    fun decode(ctx: Context, uri: Uri, targetRate: Int): Decoded {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var idx = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                idx = i
                fmt = f
                break
            }
        }
        if (idx < 0 || fmt == null) {
            ex.release()
            throw IllegalArgumentException("No audio track")
        }
        ex.selectTrack(idx)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = max(1, fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        var out = FloatArray(rate * 10)
        var outR: FloatArray? = null
        var n = 0
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        try {
            while (!outDone) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val sz = ex.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, sz, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10000)
                if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val sb = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val frames = sb.remaining() / ch
                    if (n + frames > out.size) {
                        val ns = max(out.size * 2, n + frames)
                        out = out.copyOf(ns)
                        outR = outR?.copyOf(ns)
                    }
                    if (ch >= 2 && outR == null) outR = FloatArray(out.size)
                    val rr = outR
                    for (f in 0 until frames) {
                        val l = sb.get() / 32768f
                        var r = l
                        if (ch >= 2) r = sb.get() / 32768f
                        for (c in 2 until ch) sb.get()
                        out[n] = l
                        if (rr != null) rr[n] = r
                        n++
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = codec.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = max(1, nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                }
            }
        } finally {
            try { codec.stop() } catch (e: Exception) { }
            codec.release()
            ex.release()
        }
        val left = resample(out.copyOf(n), rate, targetRate)
        val right = outR?.let { resample(it.copyOf(n), rate, targetRate) }
        return Decoded(left, right)
    }

    private fun resample(src: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || src.isEmpty()) return src
        val outN = (src.size.toLong() * to / from).toInt()
        val r = FloatArray(outN)
        val ratio = from.toDouble() / to
        for (i in 0 until outN) {
            val p = i * ratio
            val a = p.toInt()
            val fr = (p - a).toFloat()
            val s0 = src[min(a, src.size - 1)]
            val s1 = src[min(a + 1, src.size - 1)]
            r[i] = s0 + (s1 - s0) * fr
        }
        return r
    }
}

/** Playback buffer length in milliseconds, from Preferences, Audio settings. */
@Volatile var BUFFER_MS = 100

/** 0 none, 1 rectangle, 2 triangle, 3 shaped. Used when a 16-bit file is written. */
@Volatile var DITHER_MODE = 0

/** Adds a little noise before rounding to 16 bits so quiet tails do not turn into harsh distortion. */
class Dither(private val mode: Int) {
    private val rnd = java.util.Random(1)
    private val err = FloatArray(2)
    private val lsb = 1f / 32768f

    fun q(x: Float, ch: Int): Short {
        if (mode <= 0) return pcm16(x)
        val u0 = if (mode == 3) x - err[ch and 1] else x
        val n = if (mode == 1) (rnd.nextFloat() - 0.5f) * lsb else (rnd.nextFloat() - rnd.nextFloat()) * lsb
        val s = pcm16(u0 + n)
        if (mode == 3) err[ch and 1] = s / 32768f - u0
        return s
    }
}

/** Streams the mixed tracks to an AudioTrack on a background thread. */
class Engine(private val project: Project) {
    private val main = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null

    /** How many times the audio output ran out of data, for Help > Performance report. */
    fun underruns(): Int = try { track?.underrunCount ?: 0 } catch (e: Exception) { 0 }
    private var thread: Thread? = null
    private var startSample = 0L
    private var lastHead = 0.0

    @Volatile private var endless = false

    /** Loop region in seconds. It is read when playback starts. */
    @Volatile var loopOn = false
    @Volatile var loopStart = 0.0
    @Volatile var loopEnd = 0.0
    private var looping = false
    private var loopS = 0L
    private var loopE = 0L
    @Volatile private var endAt = -1L

    /** Peak of the last mixed block, for the level meter. */
    @Volatile var peakL = 0f
        private set
    @Volatile var peakR = 0f
        private set

    @Volatile var playing = false
        private set
    var onFinished: (() -> Unit)? = null

    fun headSeconds(): Double {
        val t = track
        if (!(playing && t != null)) return lastHead
        val played = t.playbackHeadPosition.toLong()
        if (looping) {
            val len = max(1L, loopE - loopS)
            return (loopS + ((startSample - loopS) + played) % len) / SR.toDouble()
        }
        val p = startSample + played
        return (if (endAt >= 0L) min(p, endAt) else p) / SR.toDouble()
    }

    /** Plays from a point. Looping repeats the loop region, and until stops playback at a time. */
    fun play(from: Double, keepGoing: Boolean = false, until: Double = -1.0): Boolean {
        stop()
        endless = keepGoing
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
                .setBufferSizeInBytes(max(minBuf, (SR.toLong() * BUFFER_MS.coerceIn(20, 1000) / 1000L).toInt() * 8))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            return false
        }
        var f = from
        looping = loopOn && !keepGoing && loopEnd - loopStart >= 0.1
        if (looping) {
            loopS = (loopStart * SR).toLong()
            loopE = (loopEnd * SR).toLong()
            if (f < loopStart || f >= loopEnd) f = loopStart
        }
        endAt = if (until > 0.0 && !looping) (until * SR).toLong() else -1L
        startSample = (f * SR).toLong()
        lastHead = f
        peakL = 0f
        peakR = 0f
        AudioDevices.out?.let { at.setPreferredDevice(it) }
        track = at
        playing = true
        at.play()
        thread = Thread { mixLoop(at) }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        return true
    }

    fun stop() {
        val t = track ?: return
        lastHead = headSeconds()
        playing = false
        try { thread?.join(500) } catch (e: InterruptedException) { }
        thread = null
        try { t.pause(); t.flush(); t.stop() } catch (e: Exception) { }
        t.release()
        track = null
    }

    private fun mixLoop(at: AudioTrack) {
        val n = 1024
        val buf = FloatArray(n * 2)
        // Scratch buffers made once, so the loop never allocates while audio plays and the garbage collector
        // has nothing to pause it for.
        val pa = FloatArray(n * 2)
        val pb = FloatArray(n * 2)
        val fxScratch = FloatArray(n * 2)
        var pos = startSample
        try {
            while (playing) {
                val endS = if (endAt >= 0L) endAt else (project.end() * SR).toLong()
                if (!endless && !looping && pos >= endS) break
                val perfT0 = if (Perf.measuring) System.nanoTime() else 0L
                java.util.Arrays.fill(buf, 0f)
                var next = pos + n
                if (looping && pos + n > loopE) {
                    val first = (loopE - pos).toInt().coerceIn(1, n)
                    val second = n - first
                    java.util.Arrays.fill(pa, 0, first * 2, 0f)
                    mixInto(project, pa, pos, first, fxScratch)
                    if (project.click) addClicks(pa, pos, project.bpm, first)
                    System.arraycopy(pa, 0, buf, 0, first * 2)
                    if (second > 0) {
                        java.util.Arrays.fill(pb, 0, second * 2, 0f)
                        mixInto(project, pb, loopS, second, fxScratch)
                        if (project.click) addClicks(pb, loopS, project.bpm, second)
                        System.arraycopy(pb, 0, buf, first * 2, second * 2)
                    }
                    next = loopS + second
                } else {
                    mixInto(project, buf, pos, n, fxScratch)
                    if (project.click) addClicks(buf, pos, project.bpm, n)
                }
                if (perfT0 != 0L) Perf.mix(System.nanoTime() - perfT0)
                var pl = 0f
                var pr = 0f
                for (i in 0 until n) {
                    val l = Math.abs(buf[i * 2])
                    val r = Math.abs(buf[i * 2 + 1])
                    if (l > pl) pl = l
                    if (r > pr) pr = r
                }
                peakL = pl
                peakR = pr
                var w = 0
                while (w < n * 2 && playing) {
                    val r = at.write(buf, w, n * 2 - w, AudioTrack.WRITE_BLOCKING)
                    if (r < 0) { playing = false; break }
                    w += r
                }
                pos = next
            }
            if (playing) {
                val target = pos - startSample
                var guard = 0
                while (playing && at.playbackHeadPosition < target && guard < 300) {
                    Thread.sleep(10)
                    guard++
                }
            }
        } catch (e: Exception) {
        }
        main.post {
            if (track === at) {
                stop()
                onFinished?.invoke()
            }
        }
    }
}

/** Records the microphone as raw PCM, so there is no encoded format to decode afterwards. */
/** Slots per second in the live recording level history. */
private const val ENV_PER_SEC = 100

class Recorder {
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var data = ShortArray(SR * 30)
    @Volatile private var count = 0

    /** Peak of the last chunk read from the microphone, from 0 to 1, after the input level. */
    @Volatile var peak = 0f
        private set

    /** Input level from 0 to 1, applied to what is recorded and metered. Can change while recording. */
    @Volatile var gain = 1f

    /** Plays the microphone through the speakers while recording. Can change while recording. */
    @Volatile var monitor = false

    val active: Boolean get() = running
    val seconds: Double get() = count.toDouble() / SR

    // Live level history for the timeline: one peak (0 to 1) for every ENV_PER_SEC-th of a second.
    private val envN = max(1, SR / ENV_PER_SEC)
    @Volatile private var env = FloatArray(ENV_PER_SEC * 60)
    @Volatile var envCount = 0
        private set
    private var envAcc = 0
    private var envFill = 0

    /** Peak of history slot i, or 0 when it does not exist yet. */
    fun envAt(i: Int): Float {
        val e = env
        return if (i >= 0 && i < envCount && i < e.size) e[i] else 0f
    }

    val envPerSec: Double get() = SR.toDouble() / envN

    /** Record two channels when the device allows it. Set before start(). It falls back to mono when the device says no. */
    @Volatile var stereo = false

    /** True when the recording in progress (or the last one) has two channels. */
    @Volatile var recordedStereo = false
        private set

    private var dataR = ShortArray(0)

    /** The right channel of the last recording, or null for a mono recording. Filled in by [stop]. */
    @Volatile var lastRight: FloatArray? = null
        private set

    @SuppressLint("MissingPermission")
    private fun openRec(st: Boolean): AudioRecord? {
        val mask = if (st) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val minBuf = AudioRecord.getMinBufferSize(SR, mask, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val r = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SR, mask, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
        } catch (e: Exception) {
            return null
        }
        AudioDevices.inp?.let { r.setPreferredDevice(it) }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return null
        }
        return r
    }

    fun start(): Boolean {
        var st = stereo
        var opened = if (st) openRec(true) else null
        if (opened == null) {
            st = false
            opened = openRec(false)
        }
        val r = opened ?: return false
        val ch = if (st) 2 else 1
        recordedStereo = st
        lastRight = null
        data = ShortArray(SR * 30)
        dataR = if (st) ShortArray(data.size) else ShortArray(0)
        count = 0
        peak = 0f
        envCount = 0
        envAcc = 0
        envFill = 0
        running = true
        rec = r
        try {
            r.startRecording()
        } catch (e: Exception) {
            running = false
            rec = null
            r.release()
            return false
        }
        thread = Thread {
            val chunk = ShortArray(2048)
            val monoChunk = ShortArray(1024)
            var mon: AudioTrack? = null
            while (running) {
                val n = r.read(chunk, 0, chunk.size)
                if (n > 0) {
                    val frames = n / ch
                    val g = gain
                    var pk = 0
                    for (i in 0 until n) {
                        if (g != 1f) chunk[i] = (chunk[i] * g).coerceIn(-32768f, 32767f).toInt().toShort()
                        val v = Math.abs(chunk[i].toInt())
                        if (v > pk) pk = v
                        if (v > envAcc) envAcc = v
                        if (++envFill >= envN * ch) {
                            if (envCount >= env.size) env = env.copyOf(env.size * 2)
                            env[envCount] = envAcc / 32768f
                            envCount++
                            envAcc = 0
                            envFill = 0
                        }
                    }
                    peak = pk / 32768f
                    if (count + frames > data.size) {
                        data = data.copyOf(max(data.size * 2, count + frames))
                        if (ch == 2) dataR = dataR.copyOf(data.size)
                    }
                    if (ch == 2) {
                        for (f in 0 until frames) {
                            data[count + f] = chunk[2 * f]
                            dataR[count + f] = chunk[2 * f + 1]
                        }
                    } else {
                        System.arraycopy(chunk, 0, data, count, n)
                    }
                    count += frames
                    if (monitor) {
                        if (mon == null) mon = monitorTrack()
                        if (ch == 2) {
                            for (f in 0 until frames) monoChunk[f] = ((chunk[2 * f] + chunk[2 * f + 1]) / 2).toShort()
                            mon?.write(monoChunk, 0, frames)
                        } else {
                            mon?.write(chunk, 0, n)
                        }
                    } else if (mon != null) {
                        releaseTrack(mon)
                        mon = null
                    }
                } else if (n < 0) break
            }
            releaseTrack(mon)
        }.also { it.start() }
        return true
    }

    fun stop(): FloatArray {
        running = false
        try { thread?.join(1000) } catch (e: InterruptedException) { }
        thread = null
        rec?.let {
            try { it.stop() } catch (e: Exception) { }
            it.release()
        }
        rec = null
        val n = count
        lastRight = if (recordedStereo) FloatArray(n) { dataR[it] / 32768f } else null
        return FloatArray(n) { data[it] / 32768f }
    }
}

/** A small mono output for input monitoring, or null when the device will not give one. */
private fun monitorTrack(): AudioTrack? {
    val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
    if (minBuf <= 0) return null
    return try {
        val b = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(max(minBuf, 4096 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val t = b.build()
        t.play()
        t
    } catch (e: Exception) {
        null
    }
}

private fun releaseTrack(t: AudioTrack?) {
    if (t == null) return
    try { t.pause(); t.flush(); t.stop() } catch (e: Exception) { }
    t.release()
}

/**
 * Reads the microphone just to show its level, for the microphone level popup when nothing is
 * recording. It keeps nothing. Stop it before recording starts.
 */
class MicMeter {
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    /** Peak of the last chunk, from 0 to 1, after the input level. */
    @Volatile var peak = 0f
        private set

    /** Input level from 0 to 1, the same one the recorder uses. */
    @Volatile var gain = 1f

    val active: Boolean get() = running

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return false
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, SR,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2
            )
        } catch (e: Exception) {
            return false
        }
        AudioDevices.inp?.let { r.setPreferredDevice(it) }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return false
        }
        peak = 0f
        running = true
        rec = r
        try {
            r.startRecording()
        } catch (e: Exception) {
            running = false
            rec = null
            r.release()
            return false
        }
        thread = Thread {
            val chunk = ShortArray(1024)
            while (running) {
                val n = r.read(chunk, 0, chunk.size)
                if (n > 0) {
                    var pk = 0
                    for (i in 0 until n) {
                        val v = Math.abs(chunk[i].toInt())
                        if (v > pk) pk = v
                    }
                    peak = pk / 32768f * gain
                } else if (n < 0) break
            }
        }.also { it.start() }
        return true
    }

    fun stop() {
        running = false
        try { thread?.join(500) } catch (e: InterruptedException) { }
        thread = null
        rec?.let {
            try { it.stop() } catch (e: Exception) { }
            it.release()
        }
        rec = null
        peak = 0f
    }
}

/**
 * Adds every track into buf. [frames] is how many frames of buf to fill, so a longer buffer can be reused for a
 * shorter block. [fxScratch], when given, is reused for tracks with live effects instead of allocating per call.
 */
fun mixInto(project: Project, buf: FloatArray, pos: Long, frames: Int = buf.size / 2, fxScratch: FloatArray? = null) {
    val anySolo = project.tracks.any { it.solo }
    val master = if (project.masterMute) 0f else project.master
    for (t in project.tracks) {
        if (t.mute || (anySolo && !t.solo)) continue
        val g = t.vol * master
        val p = t.pan
        val gl = g * (if (p > 0f) 1f - p else 1f)
        val gr = g * (if (p < 0f) 1f + p else 1f)
        if (t.fxOn && t.fx.any { it.enabled }) {
            // Live effects see the track before its volume and pan, like a channel strip insert.
            val tb = if (fxScratch != null && fxScratch.size >= frames * 2) {
                java.util.Arrays.fill(fxScratch, 0, frames * 2, 0f)
                fxScratch
            } else FloatArray(frames * 2)
            mixTrack(t, tb, pos, frames, 1f, 1f)
            RtFx.run(t.fx, tb, frames, pos)
            for (i in 0 until frames) {
                buf[i * 2] += tb[i * 2] * gl
                buf[i * 2 + 1] += tb[i * 2 + 1] * gr
            }
        } else {
            mixTrack(t, buf, pos, frames, gl, gr)
        }
    }
    if (project.masterFxOn && project.masterFx.any { it.enabled }) {
        RtFx.run(project.masterFx, buf, frames, pos)
    }
    for (i in 0 until frames * 2) {
        val v = buf[i]
        buf[i] = if (v > 1f) 1f else if (v < -1f) -1f else v
    }
}

/**
 * Adds one track alone into buf, for stem export. The track keeps its live effects, volume and pan.
 * The master effects and master volume are left out, and mute and solo are ignored.
 */
fun mixTrackInto(t: Track, buf: FloatArray, pos: Long, frames: Int = buf.size / 2) {
    val p = t.pan
    val gl = t.vol * (if (p > 0f) 1f - p else 1f)
    val gr = t.vol * (if (p < 0f) 1f + p else 1f)
    if (t.fxOn && t.fx.any { it.enabled }) {
        val tb = FloatArray(frames * 2)
        mixTrack(t, tb, pos, frames, 1f, 1f)
        RtFx.run(t.fx, tb, frames, pos)
        for (i in 0 until frames) {
            buf[i * 2] += tb[i * 2] * gl
            buf[i * 2 + 1] += tb[i * 2 + 1] * gr
        }
    } else {
        mixTrack(t, buf, pos, frames, gl, gr)
    }
    for (i in 0 until frames * 2) {
        val v = buf[i]
        buf[i] = if (v > 1f) 1f else if (v < -1f) -1f else v
    }
}

/**
 * What the compressor and limiter graphs show while nothing plays through them: the audio around the playhead,
 * run through the chain up to and including the effect. It works on copies, so the real effects keep their state.
 * Track effects are left out when the effect sits on the master.
 */
fun previewDyn(project: Project, target: DynEffect, headSec: Double): DynEffect? {
    val owner = project.tracks.firstOrNull { target in it.fx }
    val chain: List<RtEffect> = owner?.fx ?: project.masterFx
    val idx = chain.indexOf(target)
    if (idx < 0) return null
    val endS = (project.end() * SR).toLong()
    if (endS <= 0L) return null
    val clone = target.copy() as DynEffect
    clone.enabled = true
    val pre = chain.subList(0, idx).filter { it.enabled }.map { it.copy() }
    val n = 1024
    val total = n.toLong() * clone.histN
    var pos = (headSec * SR).toLong()
    if (pos + total > endS) pos = endS - total
    if (pos < 0L) pos = 0L
    val stop = pos + total
    val anySolo = project.tracks.any { it.solo }
    while (pos < stop) {
        val buf = FloatArray(n * 2)
        if (owner != null) {
            mixTrack(owner, buf, pos, n, 1f, 1f)
        } else {
            for (t in project.tracks) {
                if (t.mute || (anySolo && !t.solo)) continue
                val g = t.vol * project.master
                val gl = g * (if (t.pan > 0f) 1f - t.pan else 1f)
                val gr = g * (if (t.pan < 0f) 1f + t.pan else 1f)
                mixTrack(t, buf, pos, n, gl, gr)
            }
        }
        for (e in pre) e.run(buf, n, pos)
        clone.run(buf, n, pos)
        pos += n
    }
    return clone
}

private fun mixTrack(t: Track, buf: FloatArray, pos: Long, frames: Int, gl: Float, gr: Float) {
    for (c in t.clips) {
        val cs = (c.start * SR).toLong()
        val co = (c.off * SR).toLong()
        val len = (c.dur * SR).toLong()
        val from = max(pos, cs)
        val to = min(pos + frames, cs + len)
        if (from >= to) continue
        val pcm = c.pcm
        val rt = c.right
        val cg = c.gain
        for (s in from until to) {
            val idx = (co + (s - cs)).toInt()
            if (idx >= 0 && idx < pcm.size) {
                val o = (s - pos).toInt() * 2
                val v = pcm[idx] * cg
                buf[o] += v * gl
                buf[o + 1] += (if (rt != null) rt[idx] * cg else v) * gr
            }
        }
    }
}

fun pcm16(x: Float): Short {
    val v = Math.round(x * 32768f)
    return (if (v > 32767) 32767 else if (v < -32768) -32768 else v).toShort()
}

private const val CLICK_LEN = 1800

fun addClicks(buf: FloatArray, pos: Long, bpm: Double, frames: Int = buf.size / 2) {
    val spb = 60.0 * SR / bpm
    val end = pos + frames
    var k = max(0L, floor((pos - CLICK_LEN) / spb).toLong())
    while (true) {
        val start = (k * spb).toLong()
        if (start >= end) break
        val freq = if (k % 4L == 0L) 1500.0 else 1000.0
        val from = max(start, pos)
        val to = min(start + CLICK_LEN, end)
        for (s in from until to) {
            val t = (s - start).toInt()
            val env = 1.0 - t.toDouble() / CLICK_LEN
            val v = (sin(2 * PI * freq * t / SR) * env * env * 0.5).toFloat()
            val o = (s - pos).toInt() * 2
            buf[o] += v
            buf[o + 1] += v
        }
        k++
    }
    for (i in 0 until frames * 2) {
        val v = buf[i]
        buf[i] = if (v > 1f) 1f else if (v < -1f) -1f else v
    }
}
