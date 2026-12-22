package mirror.launcher

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Speaker and microphone. The volume setting drives the media, ring, call, and
 * notification streams together, so the intercom rings and talks at the level
 * set on the glass. The microphone mute is the system-wide flag every app records through.
 * Recording needs RECORD_AUDIO, granted once from the shell:
 *   pm grant mirror.launcher android.permission.RECORD_AUDIO
 */
object Sound {
    private val STREAMS = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_NOTIFICATION)
    private const val TONE_HZ = 880.0
    private const val RATE = 48_000
    private const val RECORD_RATE = 16_000

    fun micPermitted(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** [tenths] runs 0 to 10; each stream is set to that share of its own maximum. */
    fun applyVolume(context: Context, tenths: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        for (stream in STREAMS) {
            val max = am.getStreamMaxVolume(stream)
            val level = (max * tenths + 5) / 10
            try {
                am.setStreamVolume(stream, level, 0)
            } catch (e: SecurityException) {
                // Silencing the ring stream counts as a Do Not Disturb change, which the app may not make.
                Log.w("Mirror", "volume: stream $stream refused: ${e.message}")
            }
        }
        Log.i("Mirror", "volume: ${tenths * 10}%")
    }

    fun applyMic(context: Context, muted: Boolean) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.isMicrophoneMute != muted) {
            am.isMicrophoneMute = muted
            Log.i("Mirror", "mic: ${if (muted) "off" else "on"}")
        }
    }

    /** Mutes again as soon as another app lifts the mute, until the caller unregisters the receiver. */
    fun keepMuted(context: Context): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = applyMic(context, true)
        }
        context.registerReceiver(receiver, IntentFilter(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED))
        return receiver
    }

    /** The plain microphone source and the one call apps record through. */
    private val SOURCES = listOf(
        "MIC" to MediaRecorder.AudioSource.MIC,
        "CALL" to MediaRecorder.AudioSource.VOICE_COMMUNICATION,
    )

    /** Plays a one-second tone, then listens through each source in turn and reports the peaks. */
    suspend fun test(context: Context, onStatus: (String) -> Unit) {
        onStatus("PLAYING · 再生中")
        withContext(Dispatchers.IO) { tone() }
        if (!micPermitted(context)) {
            onStatus("NO MIC GRANT")
            return
        }
        val parts = ArrayList<String>()
        for ((name, source) in SOURCES) {
            onStatus("LISTENING · $name")
            val peak = withContext(Dispatchers.IO) { listen(source) }
            parts.add(if (peak < 0) "$name FAIL" else "$name ${peak * 100 / Short.MAX_VALUE}%")
            onStatus(parts.joinToString(" · "))
        }
    }

    private suspend fun tone() {
        val n = RATE
        val pcm = ShortArray(n) { i ->
            val env = if (i < 2400) i / 2400.0 else if (i > n - 2400) (n - i) / 2400.0 else 1.0
            (sin(2 * PI * TONE_HZ * i / RATE) * env * 12_000).toInt().toShort()
        }
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(n * 2)
                .build()
            track.write(pcm, 0, n)
            track.play()
            delay(1_200)
        } catch (e: Exception) {
            Log.w("Mirror", "tone failed: ${e.message}")
        } finally {
            track?.release()
        }
    }

    /** Returns the peak sample over 1.5 seconds from [source], or -1 when the recorder could not start or read. */
    private fun listen(source: Int): Int {
        val minBuf = AudioRecord.getMinBufferSize(RECORD_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(source, RECORD_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RECORD_RATE))
        } catch (e: Exception) {
            Log.w("Mirror", "record failed: ${e.message}"); return -1
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return -1 }
        var peak = -1
        try {
            rec.startRecording()
            peak = peakOf(RECORD_RATE * 3 / 2) { buf -> rec.read(buf, 0, buf.size) }
        } catch (e: Exception) {
            Log.w("Mirror", "record failed: ${e.message}")
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
        }
        Log.i("Mirror", "mic test: source=$source peak=$peak of ${Short.MAX_VALUE}")
        return peak
    }

    /** The peak of up to [want] samples; -1 when [read] reports an error, a negative count, or never brings any. */
    internal fun peakOf(want: Int, read: (ShortArray) -> Int): Int {
        val buf = ShortArray(RECORD_RATE / 10)
        var peak = -1
        var got = 0
        while (got < want) {
            val n = read(buf)
            if (n < 0) return -1
            if (n == 0) break
            for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
            got += n
        }
        return peak
    }
}
