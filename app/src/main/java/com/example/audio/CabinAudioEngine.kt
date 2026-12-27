package com.example.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.core.content.ContextCompat
import com.example.data.FlightPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure native Android stereo PCM cabin ambience synthesizer (zero external audio files).
 * Layers:
 * - Warm stereo filtered pink noise (pressurized cabin airflow)
 * - Deep brown noise low-pass (fuselage / turbofan rumble)
 * - Subtle dual-harmonic sine drone sculpted by flight phase
 * - Authentic Airbus/Boeing single (880 Hz) & HI-LO double (G5 -> E5) seatbelt chimes
 *
 * Manages Android AudioFocus (duck on transient duck, pause/resume on transient loss,
 * pause on permanent loss) and registers ACTION_AUDIO_BECOMING_NOISY to auto-pause
 * when headphones or Bluetooth audio disconnect.
 */
class CabinAudioEngine internal constructor(
    context: Context?,
    private val ambienceTrackFactory: (sampleRate: Int) -> AudioTrackHandle,
    private val chimeTrackFactory: (sampleRate: Int, bufferBytes: Int) -> AudioTrackHandle
) {
    constructor(context: Context? = null) : this(
        context = context,
        ambienceTrackFactory = ::defaultAmbienceTrackFactory,
        chimeTrackFactory = ::defaultChimeTrackFactory
    )

    internal interface AudioTrackHandle {
        fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int)
        fun play()
        fun stop()
        fun release()
    }

    private val appContext: Context? = context?.applicationContext
    private val audioManager: AudioManager? =
        appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val audioLock = Any()

    private var ambienceJob: Job? = null
    private var chimeJob: Job? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var isPlaying = false

    @Volatile
    private var isDucking = false

    @Volatile
    private var pausedByAudioFocus = false

    @Volatile
    private var noisyReceiverRegistered = false

    @Volatile
    private var volume = 0.42f

    @Volatile
    private var currentPhase = FlightPhase.CRUISE

    internal val isScopeActive: Boolean
        get() = scope.isActive

    internal val isPlayingAmbience: Boolean
        get() = isPlaying

    internal val isDuckingAmbience: Boolean
        get() = isDucking

    internal val isNoisyReceiverRegistered: Boolean
        get() = noisyReceiverRegistered

    internal val hasAudioFocus: Boolean
        get() = synchronized(audioLock) { audioFocusRequest != null }

    internal val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pausedByAudioFocus = false
                stopAmbience()
            }
        }
    }

    internal fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                isDucking = false
                pausedByAudioFocus = false
                stopAmbience()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                isDucking = false
                if (isPlaying) {
                    pausedByAudioFocus = true
                    stopAmbienceInternal(abandonFocus = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                isDucking = true
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                isDucking = false
                if (pausedByAudioFocus) {
                    pausedByAudioFocus = false
                    startAmbience()
                }
            }
        }
    }

    fun setVolume(vol: Float) {
        volume = vol.coerceIn(0f, 1f)
    }

    fun setPhase(phase: FlightPhase) {
        currentPhase = phase
    }

    fun startAmbience() {
        if (!scope.isActive) return
        if (isPlaying) return
        if (!requestAudioFocus()) return

        pausedByAudioFocus = false
        isDucking = false
        isPlaying = true
        registerBecomingNoisyReceiver()

        ambienceJob?.cancel()
        ambienceJob = scope.launch {
            val sampleRate = 22050
            val track = runCatching {
                ambienceTrackFactory(sampleRate)
            }.getOrNull() ?: run {
                isPlaying = false
                unregisterBecomingNoisyReceiver()
                abandonAudioFocus()
                return@launch
            }

            try {
                track.play()
                val frames = 1024
                val chunk = ShortArray(frames * 2)
                var lp1L = 0.0
                var lp2L = 0.0
                var lp1R = 0.0
                var lp2R = 0.0
                var brownL = 0.0
                var brownR = 0.0
                var phase1 = 0.0
                var phase2 = 0.0
                var smoothGain = 0.0
                val rngL = Random(42)
                val rngR = Random(1337)

                while (isActive && isPlaying) {
                    val (targetCutoff, targetDroneHz, targetDroneMix, phaseScale) = when (currentPhase) {
                        FlightPhase.BOARDING, FlightPhase.TRANSIT -> Quad(0.055, 76.0, 0.03, 0.42)
                        FlightPhase.TAXI_OUT, FlightPhase.TAXI_IN -> Quad(0.08, 86.0, 0.07, 0.65)
                        FlightPhase.TAKEOFF -> Quad(0.16, 118.0, 0.13, 1.0)
                        FlightPhase.CRUISE -> Quad(0.105, 94.0, 0.085, 0.85)
                        FlightPhase.DESCENT -> Quad(0.09, 88.0, 0.065, 0.72)
                        FlightPhase.ARRIVED -> Quad(0.04, 70.0, 0.02, 0.25)
                    }
                    val duckScale = if (isDucking) DUCK_VOLUME_SCALE else 1.0
                    val targetGain = volume * phaseScale * duckScale
                    val inc1 = 2.0 * PI * targetDroneHz / sampleRate
                    val inc2 = 2.0 * PI * (targetDroneHz * 1.498) / sampleRate

                    for (i in 0 until frames) {
                        smoothGain += (targetGain - smoothGain) * 0.0022
                        val wL = rngL.nextDouble(-1.0, 1.0)
                        val wR = rngR.nextDouble(-1.0, 1.0)

                        lp1L += (wL - lp1L) * targetCutoff
                        lp2L += (lp1L - lp2L) * (targetCutoff * 0.78)
                        brownL = (brownL + 0.022 * wL) / 1.022

                        lp1R += (wR - lp1R) * targetCutoff
                        lp2R += (lp1R - lp2R) * (targetCutoff * 0.78)
                        brownR = (brownR + 0.022 * wR) / 1.022

                        val drone = sin(phase1) * 0.65 + sin(phase2) * 0.35
                        phase1 = (phase1 + inc1) % (2.0 * PI)
                        phase2 = (phase2 + inc2) % (2.0 * PI)

                        val mixL = (lp2L * 1.85 + brownL * 1.15 + drone * targetDroneMix) * smoothGain
                        val mixR = (lp2R * 1.85 + brownR * 1.15 + drone * targetDroneMix) * smoothGain
                        chunk[i * 2] = (mixL * 16500.0).coerceIn(-32767.0, 32767.0).toInt().toShort()
                        chunk[i * 2 + 1] = (mixR * 16500.0).coerceIn(-32767.0, 32767.0).toInt().toShort()
                    }
                    track.write(chunk, 0, chunk.size)
                }
            } catch (_: Throwable) {
                // Gracefully exit on release or audio device change
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    fun stopAmbience() {
        pausedByAudioFocus = false
        stopAmbienceInternal(abandonFocus = true)
    }

    private fun stopAmbienceInternal(abandonFocus: Boolean) {
        isPlaying = false
        isDucking = false
        ambienceJob?.cancel()
        ambienceJob = null
        unregisterBecomingNoisyReceiver()
        if (abandonFocus) {
            abandonAudioFocus()
        }
    }

    /**
     * Plays either single cruise/descent chime (880 Hz) or classic double HI-LO chime (G5 -> E5).
     */
    fun playSeatbeltChime(doubleTone: Boolean = true) {
        if (!scope.isActive) return
        chimeJob?.cancel()
        chimeJob = scope.launch {
            val sampleRate = 22050
            val durSec = if (doubleTone) 1.05 else 0.75
            val totalSamples = (sampleRate * durSec).toInt()
            val pcm = ShortArray(totalSamples)
            val split = (sampleRate * 0.42).toInt()

            for (i in 0 until totalSamples) {
                val sample = if (!doubleTone) {
                    val t = i.toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 90.0)) * exp(-t * 4.8)
                    (sin(2.0 * PI * 880.0 * t) + 0.18 * sin(2.0 * PI * 1760.0 * t)) * env
                } else if (i < split) {
                    val t = i.toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 90.0)) * exp(-t * 5.2)
                    (sin(2.0 * PI * 783.99 * t) + 0.22 * sin(2.0 * PI * 1567.98 * t)) * env
                } else {
                    val t = (i - split).toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 90.0)) * exp(-t * 4.2)
                    (sin(2.0 * PI * 659.25 * t) + 0.18 * sin(2.0 * PI * 1318.5 * t)) * env
                }
                pcm[i] = (sample * 13500.0).coerceIn(-32767.0, 32767.0).toInt().toShort()
            }

            val track = runCatching {
                chimeTrackFactory(sampleRate, pcm.size * 2)
            }.getOrNull() ?: return@launch

            try {
                track.write(pcm, 0, pcm.size)
                track.play()
                kotlinx.coroutines.delay((durSec * 1000).toLong() + 100L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Gracefully ignore audio hardware/device errors while still releasing track
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    fun release() {
        pausedByAudioFocus = false
        stopAmbienceInternal(abandonFocus = true)
        chimeJob?.cancel()
        chimeJob = null
        scope.cancel()
    }

    private fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        synchronized(audioLock) {
            if (audioFocusRequest != null) return true
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            val res = runCatching { am.requestAudioFocus(req) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                audioFocusRequest = req
                return true
            }
            return false
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        synchronized(audioLock) {
            val req = audioFocusRequest ?: return
            audioFocusRequest = null
            runCatching { am.abandonAudioFocusRequest(req) }
        }
    }

    private fun registerBecomingNoisyReceiver() {
        val ctx = appContext ?: return
        synchronized(audioLock) {
            if (noisyReceiverRegistered) return
            runCatching {
                ContextCompat.registerReceiver(
                    ctx,
                    becomingNoisyReceiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                noisyReceiverRegistered = true
            }
        }
    }

    private fun unregisterBecomingNoisyReceiver() {
        val ctx = appContext ?: return
        synchronized(audioLock) {
            if (!noisyReceiverRegistered) return
            noisyReceiverRegistered = false
            runCatching { ctx.unregisterReceiver(becomingNoisyReceiver) }
        }
    }

    private data class Quad(val a: Double, val b: Double, val c: Double, val d: Double)

    companion object {
        private const val DUCK_VOLUME_SCALE = 0.25

        private fun wrapAudioTrack(track: AudioTrack): AudioTrackHandle = object : AudioTrackHandle {
            override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int) {
                track.write(pcm, offsetInShorts, sizeInShorts)
            }

            override fun play() {
                track.play()
            }

            override fun stop() {
                track.stop()
            }

            override fun release() {
                track.release()
            }
        }

        private fun defaultAmbienceTrackFactory(sampleRate: Int): AudioTrackHandle {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            return wrapAudioTrack(track)
        }

        private fun defaultChimeTrackFactory(sampleRate: Int, bufferBytes: Int): AudioTrackHandle {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            return wrapAudioTrack(track)
        }
    }
}
