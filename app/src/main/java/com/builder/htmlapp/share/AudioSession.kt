package com.builder.htmlapp.share

import android.content.Context
import android.media.AudioFormat
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import com.builder.htmlapp.share.core.EndPointer
import com.builder.htmlapp.share.core.UtteranceFlush
import com.builder.htmlapp.share.core.VoiceActivity
import com.builder.htmlapp.share.core.VoiceClip
import java.io.File

/**
 * Microphone half of a live session: 100 ms frames in, the pure [VoiceActivity] decides
 * whether there is speech, and only a 5 s chunk that holds speech is encoded (Opus in Ogg)
 * and handed on. A silent minute costs nothing.
 */
class AudioSession(
    private val ctx: Context,
    private val outDir: File,
    private val onChunk: (File, Long, ShortArray) -> Unit,
    private val onNotice: (String) -> Unit,
    private val onEchoCancellation: (Boolean) -> Unit = {}
) {

    companion object {
        const val SAMPLE_RATE = 48_000
        const val FRAME_SAMPLES = 4_800 // 100 ms
        const val CHUNK_FRAMES = 50     // 5 s
        const val FRAME_MS = 100L       // one frame of audio at SAMPLE_RATE

        private class MuxState {
            var track = -1
            var started = false
        }

        /**
         * PCM 16-bit mono at [SAMPLE_RATE] to Ogg/Opus: the same encoder the microphone path uses,
         * callable without a microphone. The voice note bridge needs exactly this and nothing else
         * from the session, so it lives on the companion instead of behind an instance.
         */
        fun encodePcmToOgg(pcm: ShortArray, out: File): Boolean {
            val bytes = ByteArray(pcm.size * 2)
            for (i in pcm.indices) {
                val v = pcm[i].toInt()
                bytes[i * 2] = (v and 0xFF).toByte()
                bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            var codec: MediaCodec? = null
            var muxer: MediaMuxer? = null
            return try {
                val format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_OPUS, SAMPLE_RATE, VoiceClip.CHANNELS
                )
                format.setInteger(MediaFormat.KEY_BIT_RATE, VoiceClip.BITRATE)
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
                val state = MuxState()
                val frameBytes = 960 * 2 // 20 ms at 48 kHz mono
                var offset = 0
                while (offset < bytes.size) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)
                        if (buffer != null) {
                            buffer.clear()
                            val n = minOf(frameBytes, bytes.size - offset)
                            buffer.put(bytes, offset, n)
                            codec.queueInputBuffer(inIndex, 0, n, offset / 2L * 1_000_000L / SAMPLE_RATE, 0)
                            offset += n
                        }
                    }
                    drain(codec, muxer, state, false)
                }
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                var guard = 0
                while (guard++ < 200 && !drain(codec, muxer, state, true)) {
                    // keep draining until end of stream
                }
                state.started
            } catch (e: Exception) {
                false
            } finally {
                try {
                    codec?.stop()
                } catch (_: Exception) {
                }
                codec?.release()
                try {
                    muxer?.stop()
                } catch (_: Exception) {
                }
                muxer?.release()
            }
        }

        private fun drain(codec: MediaCodec, muxer: MediaMuxer, state: MuxState, eos: Boolean): Boolean {
            val info = MediaCodec.BufferInfo()
            while (true) {
                val index = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> return !eos
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!state.started) {
                            state.track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            state.started = true
                        }
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0 && state.started &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(state.track, buffer, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return true
                    }
                }
            }
        }

        /** True when this phone has an Opus encoder at all; checked before a session starts. */
        fun opusAvailable(): Boolean = try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            var found = false
            for (info in list.codecInfos) {
                if (!info.isEncoder) continue
                for (type in info.supportedTypes) {
                    if (type.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, true)) found = true
                }
            }
            found
        } catch (_: Throwable) {
            false
        }
    }

    private val vad = VoiceActivity()
    /* بيقول السؤال خلص إمتى، فالشورت بيتحوّل على طول بدل ما يستنى باقي الخمس ثواني. */
    private val endPointer = EndPointer()
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var muted = false
    private var seq = 0

    fun start(): Boolean {
        if (running) return true
        if (!opusAvailable()) {
            onNotice(ShareStrings.OPUS_MISSING)
            return false
        }
        running = true
        val t = Thread({ loop() }, "nova-voice")
        t.isDaemon = true
        thread = t
        t.start()
        return true
    }

    /** Paused while the screen shows a bank or a password: chunks are dropped, not queued. */
    fun setMuted(value: Boolean) {
        muted = value
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, FRAME_SAMPLES * 2 * 4)
            )
        } catch (e: Exception) {
            onNotice(ShareStrings.MIC_NEEDED)
            return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            onNotice(ShareStrings.MIC_NEEDED)
            record.release()
            return
        }
        var echoCanceler: AcousticEchoCanceler? = null
        var echoReady = false
        if (Build.VERSION.SDK_INT >= 33 && AcousticEchoCanceler.isAvailable()) {
            echoCanceler = try {
                AcousticEchoCanceler.create(record.audioSessionId)?.also { effect ->
                    effect.enabled = true
                    echoReady = effect.enabled
                }
            } catch (_: Throwable) { null }
        }
        onEchoCancellation(echoReady)
        onNotice(if (echoReady) "إلغاء الصدى الصوتي مفعّل من مؤثر النظام." else "إلغاء الصدى الصوتي غير متاح على الجهاز؛ المقاطعة أثناء كلام نوفا متوقفة للحماية من الصدى.")
        record.startRecording()
        val frame = ShortArray(FRAME_SAMPLES)
        val chunk = ShortArray(FRAME_SAMPLES * CHUNK_FRAMES)
        var filledInChunk = 0
        vad.startChunk()
        endPointer.reset(android.os.SystemClock.uptimeMillis())

        /** Sends whatever is held, when it is worth sending, and starts a fresh chunk. */
        fun flush() {
            val hasSpeech = vad.chunkHasSpeech()
            val pcm = chunk.copyOf(filledInChunk)
            filledInChunk = 0
            vad.startChunk()
            endPointer.reset(android.os.SystemClock.uptimeMillis())
            if (hasSpeech && !muted && pcm.isNotEmpty()) {
                val durationMs = pcm.size.toLong() * 1000L / SAMPLE_RATE
                val file = File(outDir, VoiceClip.fileName(System.currentTimeMillis(), ++seq))
                if (encodePcmToOgg(pcm, file)) onChunk(file, durationMs, pcm)
            }
        }

        try {
            while (running) {
                var read = 0
                while (read < FRAME_SAMPLES && running) {
                    val n = record.read(frame, read, FRAME_SAMPLES - read)
                    if (n <= 0) break
                    read += n
                }
                if (read <= 0) continue
                val report = vad.onFrame(frame)
                if (!muted) {
                    val take = minOf(read, chunk.size - filledInChunk)
                    System.arraycopy(frame, 0, chunk, filledInChunk, take)
                    filledInChunk += take
                    val decided = endPointer.onBlock(
                        android.os.SystemClock.uptimeMillis(), report.rms, FRAME_MS)
                    val heldMs = filledInChunk.toLong() * 1000L / SAMPLE_RATE
                    if (UtteranceFlush.now(decided, heldMs, vad.chunkHasSpeech())) flush()
                }
                if (filledInChunk >= chunk.size) flush()
            }
        } catch (_: Exception) {
        } finally {
            try {
                record.stop()
            } catch (_: Exception) {
            }
            try { echoCanceler?.enabled = false } catch (_: Throwable) { }
            try { echoCanceler?.release() } catch (_: Throwable) { }
            onEchoCancellation(false)
            record.release()
        }
    }

}
