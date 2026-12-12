package com.example.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.example.model.AudioSpectrumAnalyzer
import com.example.model.AudioVisualizerBus
import com.example.model.VisualizerFrame
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Taps Media3 ExoPlayer's decoded PCM audio stream via [TeeAudioProcessor.AudioBufferSink]
 * and publishes ~30 FPS FFT spectrum and oscilloscope waveform frames to [AudioVisualizerBus].
 */
@OptIn(UnstableApi::class)
class AudioVisualizerSink : TeeAudioProcessor.AudioBufferSink {

    private val analyzer = AudioSpectrumAnalyzer(fftSize = FFT_SIZE)
    private val ringBuffer = FloatArray(FFT_SIZE)
    private val orderedWindow = FloatArray(FFT_SIZE)
    private var ringWritePos = 0
    private var ringCount = 0

    @Volatile
    private var sampleRateHz = 44100

    @Volatile
    private var channelCount = 2

    @Volatile
    private var encoding = C.ENCODING_PCM_16BIT

    @Volatile
    private var lastPublishElapsedMs = 0L

    @Volatile
    private var isPlaybackActive = true

    fun setPlaybackActive(active: Boolean) {
        isPlaybackActive = active
    }

    fun stepDecay(): VisualizerFrame {
        val frame = synchronized(this) {
            analyzer.decayFrame(sampleRateHz, channelCount)
        }
        AudioVisualizerBus.publish(frame)
        return frame
    }

    fun reset() {
        synchronized(this) {
            ringBuffer.fill(0f)
            ringWritePos = 0
            ringCount = 0
            analyzer.reset()
        }
        AudioVisualizerBus.clear()
    }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        synchronized(this) {
            this.sampleRateHz = sampleRateHz.coerceAtLeast(8000)
            this.channelCount = channelCount.coerceAtLeast(1)
            this.encoding = encoding
            ringBuffer.fill(0f)
            ringWritePos = 0
            ringCount = 0
        }
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!isPlaybackActive || !buffer.hasRemaining()) return

        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val channels = channelCount.coerceAtLeast(1)
        val enc = encoding

        synchronized(this) {
            when (enc) {
                C.ENCODING_PCM_16BIT -> {
                    val bytesPerFrame = channels * 2
                    val frameCount = dup.remaining() / bytesPerFrame
                    val stride = if (frameCount > FFT_SIZE * 4) frameCount / (FFT_SIZE * 2) else 1
                    var frameIdx = 0
                    while (frameIdx < frameCount && dup.remaining() >= bytesPerFrame) {
                        if (frameIdx % stride == 0) {
                            var sum = 0f
                            for (ch in 0 until channels) {
                                sum += dup.short / 32768f
                            }
                            pushSample(sum / channels.toFloat())
                        } else {
                            dup.position(dup.position() + bytesPerFrame)
                        }
                        frameIdx++
                    }
                }
                C.ENCODING_PCM_FLOAT -> {
                    val bytesPerFrame = channels * 4
                    val frameCount = dup.remaining() / bytesPerFrame
                    val stride = if (frameCount > FFT_SIZE * 4) frameCount / (FFT_SIZE * 2) else 1
                    var frameIdx = 0
                    while (frameIdx < frameCount && dup.remaining() >= bytesPerFrame) {
                        if (frameIdx % stride == 0) {
                            var sum = 0f
                            for (ch in 0 until channels) {
                                sum += dup.float.coerceIn(-1f, 1f)
                            }
                            pushSample(sum / channels.toFloat())
                        } else {
                            dup.position(dup.position() + bytesPerFrame)
                        }
                        frameIdx++
                    }
                }
                else -> return
            }

            val now = SystemClock.elapsedRealtime()
            if (now - lastPublishElapsedMs >= PUBLISH_INTERVAL_MS && ringCount >= 32) {
                lastPublishElapsedMs = now
                val count = ringCount.coerceAtMost(FFT_SIZE)
                val start = (ringWritePos - count + FFT_SIZE) % FFT_SIZE
                for (i in 0 until count) {
                    orderedWindow[i] = ringBuffer[(start + i) % FFT_SIZE]
                }
                val slice = if (count == FFT_SIZE) orderedWindow else orderedWindow.copyOf(count)
                val frame = analyzer.analyze(
                    monoSamples = slice,
                    sampleRateHz = sampleRateHz,
                    channelCount = channels
                )
                AudioVisualizerBus.publish(frame)
            }
        }
    }

    private fun pushSample(sample: Float) {
        ringBuffer[ringWritePos] = sample.coerceIn(-1f, 1f)
        ringWritePos = (ringWritePos + 1) % FFT_SIZE
        if (ringCount < FFT_SIZE) {
            ringCount++
        }
    }

    companion object {
        private const val FFT_SIZE = 256
        private const val PUBLISH_INTERVAL_MS = 32L
    }
}
