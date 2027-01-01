package app.aks.journal

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.AtomicFile
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

const val SAMPLE_RATE = 16_000

/** Encrypted audio files, one per entry. Clear audio only ever exists in app-private cache. */
class AudioStore(context: Context) {
    private val dir = File(context.filesDir, "audio").apply { mkdirs() }
    private fun file(id: String) = File(dir, "${id.filter { it.isLetterOrDigit() || it == '-' }}.enc")

    fun save(id: String, clear: ByteArray): Long {
        val enc = KeyBox.encrypt(clear)
        KeyBox.writeAtomic(AtomicFile(file(id)), enc)
        return clear.size.toLong()
    }
    fun read(id: String): ByteArray? = file(id).takeIf { it.isFile }?.let { KeyBox.decrypt(it.readBytes()) }
    fun delete(id: String) { file(id).delete() }
    fun rename(from: String, to: String) { file(to).delete(); check(file(from).renameTo(file(to))) { "Could not restore a recording." } }
    fun deleteAll() { dir.listFiles()?.forEach { it.delete() } }
}

/** Plays decrypted audio straight from memory; nothing clear is written to disk. */
class Player {
    private var player: MediaPlayer? = null
    var onDone: () -> Unit = {}

    fun play(bytes: ByteArray, from: Int = 0) {
        stop()
        player = MediaPlayer().apply {
            setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= bytes.size) return -1
                    val n = minOf(size, bytes.size - position.toInt())
                    System.arraycopy(bytes, position.toInt(), buffer, offset, n)
                    return n
                }
                override fun getSize() = bytes.size.toLong()
                override fun close() = Unit
            })
            setOnCompletionListener { this@Player.stop(); onDone() }
            prepare(); seekTo(from); start()
        }
    }
    val position get() = player?.currentPosition ?: 0
    val playing get() = player?.isPlaying == true
    fun stop() { player?.runCatching { stop(); release() }; player = null }
}

/**
 * Records 16 kHz mono PCM. Every buffer is appended to a cache file at once, so a crash
 * or a dead battery never loses what was already said. [onChunk] receives ~8 s windows,
 * cut at a quiet moment when possible, for live transcription.
 */
class Recorder(private val cacheDir: File) {
    @Volatile var level = 0f; private set
    @Volatile var running = false; private set
    @Volatile var paused = false; private set
    /** Every buffer as it arrives (for a live recogniser). Can be set or cleared while recording. */
    @Volatile var onPcm: ((ShortArray, Int) -> Unit)? = null
    /** ~6-12 s windows cut at a pause (for the speech pack). Can be set or cleared while recording. */
    @Volatile var onChunk: ((ShortArray) -> Unit)? = null
    /** How long the input has been exact digital silence: Android does this when another app takes the mic. */
    @Volatile var silencedMs = 0; private set
    var pcmFile: File? = null; private set
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // Callers check RECORD_AUDIO first.
    fun start(onChunk: ((ShortArray) -> Unit)? = null) {
        if (onChunk != null) this.onChunk = onChunk
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, max(minBuf, SAMPLE_RATE))
        check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone is busy. Close any app that is recording and try again." }
        val out = File(cacheDir, "rec-${System.currentTimeMillis()}.pcm").also { pcmFile = it }
        running = true
        record.startRecording()
        thread = Thread {
            val buf = ShortArray(SAMPLE_RATE / 10)
            val bytes = ByteBuffer.allocate(buf.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            val window = ShortArray(SAMPLE_RATE * 13); var filled = 0
            var quietMs = 0; var errors = 0
            out.outputStream().buffered().use { stream ->
                while (running) {
                    val n = record.read(buf, 0, buf.size)
                    if (n <= 0) { if (n < 0 && ++errors > 50) break; Thread.sleep(20); continue }
                    errors = 0
                    if (paused) { level = 0f; silencedMs = 0; continue }
                    bytes.clear(); for (i in 0 until n) bytes.putShort(buf[i])
                    stream.write(bytes.array(), 0, n * 2); stream.flush()
                    var peak = 0; for (i in 0 until n) peak = max(peak, abs(buf[i].toInt()))
                    level = (peak / 12_000f).coerceIn(0f, 1f)
                    silencedMs = if (peak == 0) silencedMs + n * 1000 / SAMPLE_RATE else 0
                    onPcm?.invoke(buf, n)
                    val onChunk = onChunk
                    if (onChunk == null) filled = 0 else {
                        System.arraycopy(buf, 0, window, filled, n); filled += n
                        quietMs = if (peak < 900) quietMs + 100 else 0
                        val secs = filled / SAMPLE_RATE
                        if ((secs >= 6 && quietMs >= 400) || secs >= 12) { onChunk(window.copyOf(filled)); filled = 0 }
                    }
                }
                onChunk?.let { if (filled > SAMPLE_RATE / 2) it(window.copyOf(filled)) }
            }
            record.runCatching { stop(); release() }
        }.apply { name = "aks-recorder"; start() }
    }

    fun pause() { paused = true; level = 0f }
    fun resume() { paused = false }

    /** Stops and returns the PCM file (already complete on disk). */
    fun stop(): File? { running = false; paused = false; thread?.join(2_000); thread = null; level = 0f; return pcmFile }
}

object AudioCodec {
    /** PCM 16 kHz mono -> AAC in MP4 (~16 MB per hour at 32 kbps). */
    fun encodeM4a(pcm: File, out: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null; var muxing = false
        try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start()
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
        var track = -1; var inputDone = false; var samplesIn = 0L
        val info = MediaCodec.BufferInfo()
        RandomAccessFile(pcm, "r").use { raf ->
            val chunk = ByteArray(8192)
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = raf.read(chunk, 0, minOf(chunk.size, codec.getInputBuffer(i)!!.capacity()))
                        val pts = samplesIn * 1_000_000L / SAMPLE_RATE
                        if (n <= 0) { codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.getInputBuffer(i)!!.put(chunk, 0, n); codec.queueInputBuffer(i, 0, n, pts, 0); samplesIn += n / 2 }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = mux.addTrack(codec.outputFormat); mux.start(); muxing = true }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && track >= 0) mux.writeSampleData(track, buf, info)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        }
        check(muxing) { "The audio encoder produced no output." }
        } finally {
            runCatching { codec.stop() }; codec.release()
            muxer?.let { m -> if (muxing) runCatching { m.stop() }; m.release() }
        }
    }

    /**
     * Streams any stored recording (M4A, WAV, or WebM/Opus) as 16 kHz mono float chunks so
     * multi-hour recordings use constant (~640 KB) RAM instead of loading the entire clip.
     * Returns the total duration estimate in milliseconds (0 if unknown).
     */
    fun decodeToPcmStream(file: File, chunkSamples: Int = SAMPLE_RATE * 10, onChunk: (FloatArray, Int, Long) -> Unit): Long {
        val ex = MediaExtractor().apply { setDataSource(file.path) }
        val t = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        ex.selectTrack(t)
        val fmt = ex.getTrackFormat(t)
        val durationMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
        val codec = try { MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!) } catch (e: Exception) { ex.release(); throw e }
        try {
            codec.configure(fmt, null, null, 0); codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val buf = FloatArray(chunkSamples); var filled = 0; var totalSamples = 0L
            val info = MediaCodec.BufferInfo(); var inDone = false
            var phase = 0.0; var acc = 0f; var count = 0
            fun emit(v: Float) {
                buf[filled++] = v
                totalSamples++
                if (filled == chunkSamples) { onChunk(buf, filled, totalSamples); filled = 0 }
            }
            while (true) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    val s = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val step = SAMPLE_RATE.toDouble() / rate
                    while (s.remaining() >= channels) {
                        var sum = 0f; repeat(channels) { sum += s.get() }
                        acc += sum / channels / 32768f; count++; phase += step
                        if (phase >= 1.0) {
                            val sample = acc / count
                            emit(sample); acc = 0f; count = 0; phase -= 1.0
                            while (phase >= 1.0) { emit(sample); phase -= 1.0 }
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (filled > 0) onChunk(buf, filled, totalSamples)
            return if (durationMs > 0L) durationMs else totalSamples * 1000L / SAMPLE_RATE
        } finally { runCatching { codec.stop() }; codec.release(); ex.release() }
    }

    /**
     * Decodes only the audio window [startSec, endSec] (capped at 30 s) as 16 kHz mono float
     * samples by seeking directly in the container. Used for per-span TinyLID verification on
     * multi-hour recordings without loading the full file into RAM.
     */
    fun decodeWindow(file: File, startSec: Float, endSec: Float): FloatArray {
        val loSec = startSec.coerceAtLeast(0f)
        val hiSec = minOf(endSec, loSec + 30f)
        if (hiSec <= loSec) return FloatArray(0)
        val startUs = (loSec * 1_000_000f).toLong()
        val endUs = (hiSec * 1_000_000f).toLong()
        val seekUs = (maxOf(0f, loSec - 0.15f) * 1_000_000f).toLong()

        val ex = MediaExtractor().apply { setDataSource(file.path) }
        val t = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        ex.selectTrack(t)
        ex.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val fmt = ex.getTrackFormat(t)
        val codec = try { MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!) } catch (e: Exception) { ex.release(); throw e }
        try {
            codec.configure(fmt, null, null, 0); codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val maxSamples = SAMPLE_RATE * 30
            val out = FloatBuf(); val info = MediaCodec.BufferInfo(); var inDone = false
            var phase = 0.0; var acc = 0f; var count = 0
            while (out.length < maxSamples) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        val pts = ex.sampleTime
                        if (n < 0 || pts > endUs + 200_000L) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, pts, 0); ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    val pts = info.presentationTimeUs
                    if (pts + 100_000L >= startUs && pts <= endUs) {
                        val s = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val step = SAMPLE_RATE.toDouble() / rate
                        while (s.remaining() >= channels && out.length < maxSamples) {
                            var sum = 0f; repeat(channels) { sum += s.get() }
                            acc += sum / channels / 32768f; count++; phase += step
                            if (phase >= 1.0) {
                                val sample = acc / count
                                out.add(sample); acc = 0f; count = 0; phase -= 1.0
                                while (phase >= 1.0 && out.length < maxSamples) { out.add(sample); phase -= 1.0 }
                            }
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || pts > endUs) break
                }
            }
            return out.toArray()
        } finally { runCatching { codec.stop() }; codec.release(); ex.release() }
    }

    /** Any stored recording (M4A, or WebM/Opus from the old app) -> 16 kHz mono floats. */
    fun decodeToPcm(file: File): FloatArray {
        val out = FloatBuf()
        decodeToPcmStream(file) { chunk, n, _ -> for (i in 0 until n) out.add(chunk[i]) }
        return out.toArray()
    }

    /** Raw PCM wrapped in a WAV header: a last-resort format every phone can play. */
    fun wav(pcm: File): ByteArray {
        val data = pcm.readBytes()
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(data.size)
        return h.array() + data
    }

    fun pcmToFloats(pcm: ShortArray) = FloatArray(pcm.size) { pcm[it] / 32768f }

    private class FloatBuf {
        private var data = FloatArray(SAMPLE_RATE * 60); private var size = 0
        val length get() = size
        fun add(v: Float) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
        fun toArray() = data.copyOf(size)
    }
}
