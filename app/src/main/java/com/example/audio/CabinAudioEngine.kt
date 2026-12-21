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
 * Pure native Android PCM cabin ambience synthesizer (zero external audio files needed).
 * Generates phase-sculpted warm pink/brown cabin airflow + subtle dual-frequency turbofan drone,
 * plus the signature HI-LO airline seatbelt chime (G5 -> E5).
 */
class CabinAudioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ambienceJob: Job? = null
    private var chimeJob: Job? = null

    @Volatile
    private var isPlaying = false

    @Volatile
    private var volume = 0.45f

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
                AudioFormat.CHANNEL_OUT_MONO,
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
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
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
                val chunk = ShortArray(1024)
                var lp1 = 0.0
                var lp2 = 0.0
                var phase1 = 0.0
                var phase2 = 0.0
                var smoothGain = 0.0
                val rng = Random(42)

                while (isActive && isPlaying) {
                    val (targetCutoff, targetDroneHz, targetDroneMix, phaseScale) = when (currentPhase) {
                        FlightPhase.BOARDING, FlightPhase.TRANSIT -> Quad(0.055, 74.0, 0.04, 0.42)
                        FlightPhase.TAXI_OUT, FlightPhase.TAXI_IN -> Quad(0.08, 86.0, 0.08, 0.65)
                        FlightPhase.TAKEOFF -> Quad(0.16, 128.0, 0.14, 1.0)
                        FlightPhase.CRUISE -> Quad(0.105, 96.0, 0.09, 0.85)
                        FlightPhase.DESCENT -> Quad(0.09, 88.0, 0.07, 0.72)
                        FlightPhase.ARRIVED -> Quad(0.04, 70.0, 0.02, 0.25)
                    }
                    val targetGain = volume * phaseScale
                    val inc1 = 2.0 * PI * targetDroneHz / sampleRate
                    val inc2 = 2.0 * PI * (targetDroneHz * 1.498) / sampleRate

                    for (i in chunk.indices) {
                        smoothGain += (targetGain - smoothGain) * 0.0025
                        val white = rng.nextDouble(-1.0, 1.0)
                        // Two-stage low-pass filter for warm cabin airflow
                        lp1 += (white - lp1) * targetCutoff
                        lp2 += (lp1 - lp2) * (targetCutoff * 0.78)
                        val drone = sin(phase1) * 0.65 + sin(phase2) * 0.35
                        phase1 = (phase1 + inc1) % (2.0 * PI)
                        phase2 = (phase2 + inc2) % (2.0 * PI)

                        val mixed = (lp2 * 2.4 + drone * targetDroneMix) * smoothGain
                        val clamped = (mixed * 18000.0).coerceIn(-32767.0, 32767.0)
                        chunk[i] = clamped.toInt().toShort()
                    }
                    track.write(chunk, 0, chunk.size)
                }
            } catch (_: Throwable) {
                // Gracefully exit audio loop on release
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
     * Plays the classic airline HI-LO cabin seatbelt chime (G5 783.99 Hz -> E5 659.25 Hz).
     */
    fun playSeatbeltChime() {
        chimeJob?.cancel()
        chimeJob = scope.launch {
            val sampleRate = 22050
            val durSec = 1.05
            val totalSamples = (sampleRate * durSec).toInt()
            val pcm = ShortArray(totalSamples)
            val split = (sampleRate * 0.42).toInt()

            for (i in 0 until totalSamples) {
                val sample = if (i < split) {
                    val t = i.toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 90.0)) * exp(-t * 5.2)
                    (sin(2.0 * PI * 783.99 * t) + 0.22 * sin(2.0 * PI * 1567.98 * t)) * env
                } else {
                    val t = (i - split).toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 90.0)) * exp(-t * 4.2)
                    (sin(2.0 * PI * 659.25 * t) + 0.18 * sin(2.0 * PI * 1318.5 * t)) * env
                }
                pcm[i] = (sample * 14000.0).coerceIn(-32767.0, 32767.0).toInt().toShort()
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
                kotlinx.coroutines.delay(1150)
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
