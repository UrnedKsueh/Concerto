package com.concerto.app.stepseq

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Decodes audio files (wav, mp3, ogg, flac, m4a...) to stereo floats at SR and keeps a small cache. */
object SampleLib {
    private const val MAX_SEC = 20
    private const val CACHE_FRAMES = 100 * SR
    private var appCtx: Context? = null
    private val cache = LinkedHashMap<String, Synth.Rendered>(16, 0.75f, true)
    private var cached = 0

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun get(uri: String): Synth.Rendered? {
        synchronized(cache) { cache[uri]?.let { return it } }
        val ctx = appCtx ?: return null
        val r = try { decode(ctx, Uri.parse(uri)) } catch (e: Throwable) { null } ?: return null
        synchronized(cache) {
            if (cache[uri] == null) {
                cache[uri] = r
                cached += r.l.size
            }
            val iter = cache.entries.iterator()
            while (cached > CACHE_FRAMES && iter.hasNext()) {
                val e = iter.next()
                if (e.key == uri) continue
                cached -= e.value.l.size
                iter.remove()
            }
        }
        return r
    }

    private fun decode(ctx: Context, uri: Uri): Synth.Rendered? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var idx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { idx = i; fmt = f; break }
            }
            if (idx < 0 || fmt == null) return null
            ex.selectTrack(idx)
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var chans = max(1, fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            val info = MediaCodec.BufferInfo()
            var pcm = ShortArray(1 shl 18)
            var n = 0
            var inDone = false
            var outDone = false
            var idle = 0
            while (!outDone && idle < 500) {
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val b = c.getInputBuffer(ii)
                        val sz = if (b != null) ex.readSampleData(b, 0) else -1
                        if (sz < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    idle = 0
                    val ob = c.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val cnt = sb.remaining()
                        if (n + cnt > pcm.size) pcm = pcm.copyOf(max(pcm.size * 2, n + cnt))
                        sb.get(pcm, n, cnt)
                        n += cnt
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    if (n >= MAX_SEC * rate * chans) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    chans = max(1, of.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                } else if (oi == MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                    idle++
                }
            }
            val frames = n / chans
            if (frames < 16 || rate <= 0) return null
            val l0 = FloatArray(frames)
            val r0 = FloatArray(frames)
            for (i in 0 until frames) {
                val a = pcm[i * chans] / 32768f
                l0[i] = a
                r0[i] = if (chans > 1) pcm[i * chans + 1] / 32768f else a
            }
            val out = if (rate == SR) Synth.Rendered(l0, r0) else resample(l0, r0, rate)
            val k = min(128, out.l.size)
            for (i in 0 until k) {
                val g = i.toFloat() / k
                out.l[out.l.size - 1 - i] *= g
                out.r[out.r.size - 1 - i] *= g
            }
            return out
        } finally {
            try { codec?.stop() } catch (e: Throwable) { }
            try { codec?.release() } catch (e: Throwable) { }
            try { ex.release() } catch (e: Throwable) { }
        }
    }

    private fun resample(l: FloatArray, r: FloatArray, rate: Int): Synth.Rendered {
        val n = max(1, (l.size.toDouble() * SR / rate).toInt())
        val ol = FloatArray(n)
        val orr = FloatArray(n)
        val ratio = rate.toDouble() / SR
        for (i in 0 until n) {
            val p = i * ratio
            val k = p.toInt()
            val f = (p - k).toFloat()
            val k2 = min(l.size - 1, k + 1)
            val k1 = min(l.size - 1, k)
            ol[i] = l[k1] + (l[k2] - l[k1]) * f
            orr[i] = r[k1] + (r[k2] - r[k1]) * f
        }
        return Synth.Rendered(ol, orr)
    }
}

/** Folders the user added from the file picker. Access is kept with a persistable permission. */
object Folders {
    class Folder(val uri: String, val name: String)
    class Entry(val name: String, val docId: String, val isDir: Boolean, val uri: String)

    private val AUDIO_EXT = setOf("wav", "mp3", "ogg", "flac", "m4a", "aac", "opus", "wave")

    fun list(ctx: Context): List<Folder> {
        val s = ctx.getSharedPreferences("ss", Context.MODE_PRIVATE).getString("folders", null) ?: return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { val o = a.getJSONObject(it); Folder(o.getString("uri"), o.getString("name")) }
        } catch (e: Exception) { emptyList() }
    }

    private fun write(ctx: Context, fs: List<Folder>) {
        val a = JSONArray()
        for (f in fs) a.put(JSONObject().put("uri", f.uri).put("name", f.name))
        ctx.getSharedPreferences("ss", Context.MODE_PRIVATE).edit().putString("folders", a.toString()).apply()
    }

    fun add(ctx: Context, tree: Uri) {
        try {
            ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) { }
        val cur = list(ctx)
        if (cur.any { it.uri == tree.toString() }) return
        val docId = DocumentsContract.getTreeDocumentId(tree)
        val name = docId.substringAfterLast(':').substringAfterLast('/').ifEmpty { "Folder" }
        write(ctx, cur + Folder(tree.toString(), name))
    }

    fun remove(ctx: Context, f: Folder) {
        try {
            ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) { }
        write(ctx, list(ctx).filter { it.uri != f.uri })
    }

    fun rootDocId(tree: String): String = DocumentsContract.getTreeDocumentId(Uri.parse(tree))

    /** Subfolders first, then audio files, both sorted by name. */
    fun children(ctx: Context, tree: String, docId: String): List<Entry> {
        val treeUri = Uri.parse(tree)
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val out = ArrayList<Entry>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        try {
            ctx.contentResolver.query(kids, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    val dir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (dir || mime.startsWith("audio/") || ext in AUDIO_EXT) {
                        out.add(Entry(name, id, dir, DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString()))
                    }
                }
            }
        } catch (e: Exception) { }
        out.sortWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        return out
    }

    fun cleanName(file: String): String = file.substringBeforeLast('.', file)
}
