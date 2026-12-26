package com.oppzippy.openscq30.features.masking

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioDeviceInfo
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/** Generates bounded pink-ish masking noise; microphone level changes only its gain. */
internal class MaskingEngine(
    private val device: AudioDeviceInfo,
    private val level: () -> Float,
    private val adaptive: () -> Boolean,
) {
    private val sampleRate = 24_000
    private val frameSize = 480
    private val random = Random.Default
    @Volatile private var running = true
    private var mic: AudioRecord? = null

    fun stop() { running = false }

    fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val outputMin = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        require(outputMin > 0) { "Audio playback is unavailable" }
        val output = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(max(outputMin, frameSize * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        check(output.state == AudioTrack.STATE_INITIALIZED) { "Unable to initialize masking output" }
        if (!output.setPreferredDevice(device)) {
            output.release()
            error("Cannot route masking audio to the selected headphones")
        }
        try {
            val inputMin = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (adaptive() && inputMin > 0) {
                try {
                    val input = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(inputMin, frameSize * 4))
                    if (input.state == AudioRecord.STATE_INITIALIZED) mic = input else input.release()
                } catch (_: SecurityException) { /* Fixed-level masking remains available. */ }
            }
            val samples = ShortArray(frameSize)
            val microphone = ShortArray(frameSize)
            val filter = DoubleArray(3)
            var gain = 0.0
            var envelope = 0.0
            output.play()
            if (adaptive()) mic?.startRecording()
            while (running && output.playState == AudioTrack.PLAYSTATE_PLAYING && output.routedDevice?.id == device.id) {
                val input = mic
                if (adaptive() && input != null) {
                    val count = input.read(microphone, 0, microphone.size, AudioRecord.READ_NON_BLOCKING)
                    if (count > 0) {
                        val rms = sqrt((0 until count).sumOf { microphone[it].toDouble().pow(2) } / count) / Short.MAX_VALUE
                        envelope = envelope * 0.92 + rms * 0.08
                    }
                }
                val target = level().coerceIn(0f, 0.2f) *
                    if (adaptive() && input != null) (0.6 + min(0.8, envelope * 12)) else 1.0
                for (i in samples.indices) {
                    gain += (target - gain) * 0.0008
                    val white = random.nextDouble(-1.0, 1.0)
                    filter[0] = 0.99765 * filter[0] + white * 0.0990460
                    filter[1] = 0.96300 * filter[1] + white * 0.2965164
                    filter[2] = 0.57000 * filter[2] + white * 1.0526913
                    val shaped = ((filter[0] + filter[1] + filter[2] + white * 0.1848) / 5.0).coerceIn(-1.0, 1.0)
                    samples[i] = (shaped * gain * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                var written = 0
                while (running && written < samples.size) {
                    val count = output.write(samples, written, samples.size - written, AudioTrack.WRITE_BLOCKING)
                    if (count <= 0) { running = false; break }
                    written += count
                }
            }
        } finally {
            mic?.run { if (recordingState == AudioRecord.RECORDSTATE_RECORDING) stop(); release() }
            mic = null
            try { output.pause(); output.flush() } catch (_: IllegalStateException) {}
            output.release()
        }
    }
}
