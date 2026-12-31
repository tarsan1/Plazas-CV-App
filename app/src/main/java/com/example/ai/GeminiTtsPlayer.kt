package com.example.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TTS_TAG = "GeminiTtsPlayer"
private const val TTS_TIMEOUT_MS = 30_000L

sealed interface TtsPlaybackResult {
    data object Completed : TtsPlaybackResult
    data class Error(val message: String) : TtsPlaybackResult
}

/**
 * Reads assistant answers aloud in natural Spanish using Firebase AI Logic (`gemini-3.8-flash-lite-tts`).
 * Never passes unsupported sampling params (temperature/topP/topK) to the TTS model.
 */
class GeminiTtsPlayer(private val context: Context) {

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    @Volatile
    private var isStopped = false

    private val ttsModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash-lite-tts",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
            }
        )
    }

    suspend fun speakSpanish(text: String): TtsPlaybackResult {
        stop()
        isStopped = false
        val cleanText = sanitizeForSpeech(text).take(1500)
        if (cleanText.isEmpty()) return TtsPlaybackResult.Error("No hay texto para leer.")

        return try {
            // Pass ONLY the text to be spoken: Gemini TTS reads the prompt verbatim.
            val response = withTimeout(TTS_TIMEOUT_MS) {
                ttsModel.generateContent(cleanText)
            }

            if (isStopped) return TtsPlaybackResult.Completed

            var audioBytes: ByteArray? = null
            var mimeType = "audio/L16;rate=24000"

            outer@ for (candidate in response.candidates) {
                for (part in candidate.content.parts) {
                    val inlineDataPart = part.inlineDataOrNull()
                    if (inlineDataPart != null && inlineDataPart.inlineData.isNotEmpty()) {
                        audioBytes = inlineDataPart.inlineData
                        mimeType = inlineDataPart.mimeType.ifBlank { mimeType }
                        break@outer
                    }
                }
            }

            val bytes = audioBytes
            if (bytes == null || bytes.isEmpty()) {
                return TtsPlaybackResult.Error("El modelo de voz no devolvió audio.")
            }

            withContext(Dispatchers.IO) {
                playAudioBytes(bytes, mimeType)
            }
            TtsPlaybackResult.Completed
        } catch (e: CancellationException) {
            stop()
            throw e
        } catch (e: Exception) {
            Log.e(TTS_TAG, "Gemini TTS failed", e)
            TtsPlaybackResult.Error(e.localizedMessage ?: "No se pudo reproducir la voz de IA.")
        }
    }

    fun stop() {
        isStopped = true
        try {
            activeMediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        } finally {
            activeMediaPlayer = null
        }

        try {
            activeAudioTrack?.apply {
                if (playState == AudioTrack.PLAYSTATE_PLAYING) stop()
                release()
            }
        } catch (_: Exception) {
        } finally {
            activeAudioTrack = null
        }
    }

    private fun playAudioBytes(bytes: ByteArray, mimeType: String) {
        val lowerMime = mimeType.lowercase()
        val isRawPcm = lowerMime.contains("l16") || lowerMime.contains("pcm")
        val isRiffWav = bytes.size >= 4 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()

        if (isRawPcm && !isRiffWav) {
            val sampleRate = Regex("""rate=(\d+)""").find(lowerMime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000
            playPcm16Mono(bytes, sampleRate)
        } else {
            val ext = when {
                isRiffWav || lowerMime.contains("wav") -> ".wav"
                lowerMime.contains("ogg") -> ".ogg"
                else -> ".mp3"
            }
            val tmpFile = File(context.cacheDir, "gemini_tts_latest$ext")
            tmpFile.writeBytes(bytes)
            playEncodedFile(tmpFile)
        }
    }

    private fun playPcm16Mono(pcmData: ByteArray, sampleRate: Int) {
        if (isStopped) return
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeAudioTrack = track
        try {
            track.play()
            var offset = 0
            val chunk = 4096
            while (offset < pcmData.size && !isStopped) {
                val len = minOf(chunk, pcmData.size - offset)
                val written = track.write(pcmData, offset, len)
                if (written <= 0) break
                offset += written
            }
            if (!isStopped) {
                val durationMs = ((pcmData.size / 2L) * 1000L) / sampleRate
                Thread.sleep(minOf(durationMs, 150L))
            }
        } finally {
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
            if (activeAudioTrack === track) activeAudioTrack = null
        }
    }

    private fun playEncodedFile(file: File) {
        if (isStopped) return
        val latch = java.util.concurrent.CountDownLatch(1)
        val player = MediaPlayer()
        activeMediaPlayer = player
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { latch.countDown() }
            player.setOnErrorListener { _, _, _ ->
                latch.countDown()
                true
            }
            player.prepare()
            if (!isStopped) {
                player.start()
                latch.await()
            }
        } finally {
            try {
                player.release()
            } catch (_: Exception) {
            }
            if (activeMediaPlayer === player) activeMediaPlayer = null
        }
    }

    private fun com.google.firebase.ai.type.Part.inlineDataOrNull(): com.google.firebase.ai.type.InlineDataPart? =
        this as? com.google.firebase.ai.type.InlineDataPart

    companion object {
        internal fun sanitizeForSpeech(raw: String): String {
            var cleaned = raw.trim()
            cleaned = cleaned.replace(
                Regex("""^(?:lee\s+el\s+siguiente\s+texto[^\n:]*:\s*|respuesta\s+hablada\s*:\s*|explicaci[oó]n\s+hablada\s*:\s*|spokenanswer\s*:\s*)""", RegexOption.IGNORE_CASE),
                ""
            )
            cleaned = cleaned
                .replace(Regex("""```[\s\S]*?```"""), " ")
                .replace(Regex("""[*_`#~]+"""), "")
                .replace(Regex("""\[(.*?)]\([^)]*\)"""), "$1")
                .replace(Regex("""(?m)^\s*[-•]\s+"""), "")
                .replace(Regex("""\s*\n+\s*"""), ". ")
                .replace(Regex("""\.\s*\."""), ".")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
            return cleaned
        }

        @Suppress("unused")
        fun pcmToWav(pcm: ByteArray, sampleRate: Int = 24000, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val totalDataLen = pcm.size + 36
            val buf = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            buf.put("RIFF".toByteArray())
            buf.putInt(totalDataLen)
            buf.put("WAVE".toByteArray())
            buf.put("fmt ".toByteArray())
            buf.putInt(16)
            buf.putShort(1.toShort())
            buf.putShort(channels.toShort())
            buf.putInt(sampleRate)
            buf.putInt(byteRate)
            buf.putShort((channels * bitsPerSample / 8).toShort())
            buf.putShort(bitsPerSample.toShort())
            buf.put("data".toByteArray())
            buf.putInt(pcm.size)
            buf.put(pcm)
            return buf.array()
        }
    }
}
