package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.data.FlightPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
 */
class CabinAudioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ambienceJob: Job? = null
    private var chimeJob: Job? = null

    @Volatile
    private var isPlaying = false

    @Volatile
    private var volume = 0.42f

    @Volatile
    private var currentPhase = FlightPhase.CRUISE

    fun setVolume(vol: Float) {
        volume = vol.coerceIn(0f, 1f)
    }

    fun setPhase(phase: FlightPhase) {
        currentPhase = phase
    }

    fun startAmbience() {
        if (isPlaying) return
        isPlaying = true
        ambienceJob?.cancel()
        ambienceJob = scope.launch {
            val sampleRate = 22050
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = runCatching {
                AudioTrack.Builder()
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
            }.getOrNull() ?: run {
                isPlaying = false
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
                    val targetGain = volume * phaseScale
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
                // Gracefully exit on release
            } finally {
                runCatching {
                    track.stop()
                    track.release()
                }
            }
        }
    }

    fun stopAmbience() {
        isPlaying = false
        ambienceJob?.cancel()
        ambienceJob = null
    }

    /**
     * Plays either single cruise/descent chime (880 Hz) or classic double HI-LO chime (G5 -> E5).
     */
    fun playSeatbeltChime(doubleTone: Boolean = true) {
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

            runCatching {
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
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                kotlinx.coroutines.delay((durSec * 1000).toLong() + 100L)
                track.stop()
                track.release()
            }
        }
    }

    fun release() {
        stopAmbience()
        chimeJob?.cancel()
    }

    private data class Quad(val a: Double, val b: Double, val c: Double, val d: Double)
}
