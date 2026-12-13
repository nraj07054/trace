package com.homeboundlabs.trace.clink

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The phone side of a clink: the speaker plays a frame's tune, the microphone listens for one,
 * and the accelerometer reports knocks. Everything stays on the phone; nothing needs the internet.
 */
class ClinkIo(private val context: Context) {
    val modem = ToneModem(SAMPLE_RATE)

    /** True while our own tune is playing, so the listener drops what it hears (our own echo). */
    @Volatile private var speaking = false

    /** Plays [msg] and returns once the tune has finished. */
    suspend fun play(msg: ClinkMessage) = withContext(Dispatchers.IO) {
        val samples = modem.modulate(msg.encode())
        val pcm = ShortArray(samples.size) { (samples[it] * Short.MAX_VALUE).roundToInt().toShort() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        speaking = true
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            delay((pcm.size * 1000L / SAMPLE_RATE) + 120)
        } finally {
            track.release()
            speaking = false
        }
    }

    /** True if the media volume is so low the other phone probably won't hear the tune. */
    fun volumeTooLow(): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 3 < max
    }

    /**
     * Messages heard through the microphone. Needs RECORD_AUDIO, which the caller checks first.
     * Keeps the last few seconds of sound and scans them a few times a second.
     */
    @SuppressLint("MissingPermission")
    fun listen(): Flow<ClinkMessage> = flow {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // UNPROCESSED skips noise suppression, which would eat the tones; fall back where it's missing.
        val source = if (supportsUnprocessed()) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val rec = AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE))
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
        val chunk = ShortArray(SAMPLE_RATE / 10) // 100 ms
        var buf = FloatArray(0)
        val keep = SAMPLE_RATE * 3 // a whole frame plus margin
        try {
            rec.startRecording()
            var sinceScan = 0
            while (currentCoroutineContext().isActive) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                if (speaking) { buf = FloatArray(0); continue }
                val add = FloatArray(n) { chunk[it] / 32768f }
                buf = (if (buf.size + n > keep) buf.copyOfRange(buf.size + n - keep, buf.size) else buf) + add
                sinceScan += n
                if (sinceScan < SAMPLE_RATE / 5) continue // scan every 200 ms
                sinceScan = 0
                val found = modem.demodulate(buf) ?: continue
                buf = buf.copyOfRange(found.endIndex.coerceAtMost(buf.size), buf.size)
                Frame.unwrap(found.frame)?.let(ClinkMessage::decode)?.let { emit(it) }
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }.flowOn(Dispatchers.IO)

    private fun supportsUnprocessed(): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        return am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    }

    /** Emits the time (ms since boot) of each knock the accelerometer feels. */
    fun bumps(detector: BumpDetector): Flow<Long> = callbackFlow {
        val sm = context.getSystemService(SensorManager::class.java)
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || accel == null) {
            // No motion sensor: no knocks to report. "Play tune now" still works.
            close()
            awaitClose()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val ms = e.timestamp / 1_000_000
                if (detector.feed(ms, e.values[0], e.values[1], e.values[2])) trySend(SystemClock.elapsedRealtime())
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        detector.reset()
        // 200 Hz: fast enough to catch a knock, and the most Android 12+ allows without an extra permission.
        sm.registerListener(listener, accel, 5_000)
        awaitClose { sm.unregisterListener(listener) }
    }

    companion object {
        const val SAMPLE_RATE = 44_100
    }
}
