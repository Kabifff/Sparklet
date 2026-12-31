// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin 1950s retro tactile haptics & synthesized space-age audio feedback engine.
 * Requires zero bundled audio assets and cleanly respects user mute/haptics toggles.
 */
class RetroFeedbackEngine(
    context: Context,
    @Volatile var soundEnabled: Boolean = true,
    @Volatile var hapticsEnabled: Boolean = true,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun onButtonPress() {
        if (hapticsEnabled) triggerHaptic(isHeavy = false)
        if (soundEnabled) {
            scope.launch {
                playPcm(synthesizeSwitchClick())
            }
        }
    }

    fun onMissionSuccess() {
        if (hapticsEnabled) triggerHaptic(isHeavy = true)
        if (soundEnabled) {
            scope.launch {
                playPcm(synthesizeSpaceAgeChime())
            }
        }
    }

    fun onMissionError() {
        if (hapticsEnabled) triggerHaptic(isHeavy = true)
        if (soundEnabled) {
            scope.launch {
                playPcm(synthesizeRetroAlert())
            }
        }
    }

    private fun triggerHaptic(isHeavy: Boolean) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val effectId = if (isHeavy) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_CLICK
                vibrator.vibrate(VibrationEffect.createPredefined(effectId))
            } else {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(if (isHeavy) 32L else 14L, VibrationEffect.DEFAULT_AMPLITUDE),
                )
            }
        }
    }

    private fun playPcm(samples: ShortArray) {
        runCatching {
            val byteSize = samples.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(byteSize.coerceAtLeast(2048))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(samples, 0, samples.size)
            track.play()
            val durationMs = (samples.size * 1000L) / SAMPLE_RATE + 40L
            Thread.sleep(durationMs)
            track.stop()
            track.release()
        }
    }

    companion object {
        private const val SAMPLE_RATE = 22_050

        /** Short 14ms tactile bakelite toggle switch click. */
        fun synthesizeSwitchClick(): ShortArray {
            val count = (SAMPLE_RATE * 0.014).toInt()
            return ShortArray(count) { i ->
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * 280.0)
                val wave = sin(2.0 * PI * 1450.0 * t) * 0.6 + sin(2.0 * PI * 520.0 * t) * 0.4
                (wave * env * 9000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
        }

        /** Warm 1950s Space-Age rising triad chime (C5 -> E5 -> G5 -> C6). */
        fun synthesizeSpaceAgeChime(): ShortArray {
            val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
            val stepSamples = (SAMPLE_RATE * 0.085).toInt()
            val tailSamples = (SAMPLE_RATE * 0.24).toInt()
            val total = stepSamples * notes.size + tailSamples
            val out = DoubleArray(total)

            notes.forEachIndexed { idx, freq ->
                val start = idx * stepSamples
                val dur = (SAMPLE_RATE * 0.28).toInt()
                for (j in 0 until dur) {
                    val pos = start + j
                    if (pos >= total) break
                    val t = j.toDouble() / SAMPLE_RATE
                    val env = exp(-t * 9.5) * (1.0 - exp(-t * 220.0))
                    val fundamental = sin(2.0 * PI * freq * t)
                    val warmHarmonic = 0.22 * sin(2.0 * PI * (freq * 2.0) * t)
                    out[pos] += (fundamental + warmHarmonic) * env * 0.28
                }
            }

            return ShortArray(total) { i ->
                (out[i] * 26000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
        }

        /** Gentle two-pulse retro console warning tone. */
        fun synthesizeRetroAlert(): ShortArray {
            val pulseSamples = (SAMPLE_RATE * 0.11).toInt()
            val gapSamples = (SAMPLE_RATE * 0.05).toInt()
            val total = pulseSamples * 2 + gapSamples
            return ShortArray(total) { i ->
                val local = when {
                    i < pulseSamples -> i
                    i >= pulseSamples + gapSamples -> i - pulseSamples - gapSamples
                    else -> -1
                }
                if (local < 0) {
                    0
                } else {
                    val t = local.toDouble() / SAMPLE_RATE
                    val env = exp(-t * 14.0)
                    val freq = if (i < pulseSamples) 340.0 else 270.0
                    (sin(2.0 * PI * freq * t) * env * 12000.0).toInt().coerceIn(-32767, 32767).toShort()
                }
            }
        }
    }
}

val LocalRetroFeedback = staticCompositionLocalOf<RetroFeedbackEngine?> { null }
