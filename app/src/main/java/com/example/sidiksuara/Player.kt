package com.example.sidiksuara

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.max
import kotlin.math.min

/**
 * Pemutar WAV dengan EQ parametrik nyata (rantai biquad). Rantai bisa diganti saat memutar (geser pita = langsung terdengar).
 * Menyediakan cuplikan terakhir sebelum dan sesudah EQ untuk grafik langsung.
 */
class Player(private val onEnded: () -> Unit) {
    @Volatile var wav: Wav? = null
        private set
    @Volatile var posFrames = 0
    @Volatile var loop = false
    @Volatile var eqOn = true
    @Volatile var playing = false
        private set

    private class Chain(val coefs: List<DoubleArray>)
    @Volatile private var chain = Chain(emptyList())
    @Volatile private var chainVersion = 0

    val tapN = Spec.FFT_N
    private val tapPre = FloatArray(tapN)
    private val tapPost = FloatArray(tapN)
    @Volatile private var tapPos = 0

    private var thread: Thread? = null
    @Volatile private var stopFlag = false

    fun load(w: Wav) {
        stop()
        wav = w
        posFrames = 0
    }

    fun setChain(c: List<DoubleArray>) {
        chain = Chain(c)
        chainVersion++
    }

    /** Salinan cuplikan terakhir (urut waktu). */
    fun snapshot(pre: FloatArray, post: FloatArray) {
        val p = tapPos
        for (i in 0 until tapN) {
            val idx = (p + i) % tapN
            pre[i] = tapPre[idx]
            post[i] = tapPost[idx]
        }
    }

    fun play() {
        val w = wav ?: return
        if (playing) return
        if (posFrames >= w.frames) posFrames = 0
        stopFlag = false
        playing = true
        thread = Thread({ run(w) }, "pemutar").also { it.start() }
    }

    fun pause() {
        stopFlag = true
        thread?.join(1500)
        thread = null
        playing = false
    }

    fun stop() {
        pause()
    }

    private fun run(w: Wav) {
        val chOut = w.ch
        val mask = if (chOut == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuf = AudioTrack.getMinBufferSize(w.fs, mask, AudioFormat.ENCODING_PCM_16BIT)
        val block = 1024
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(w.fs).setChannelMask(mask)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
                )
                .setBufferSizeInBytes(max(minBuf, block * chOut * 2 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            playing = false
            return
        }
        track.play()

        var ver = -1
        var states = emptyArray<DoubleArray>() // per biquad per kanal: z1,z2
        var cf = emptyList<DoubleArray>()
        val out = ShortArray(block * chOut)
        val x = DoubleArray(chOut)
        var ended = false

        while (!stopFlag) {
            var pos = posFrames
            if (pos >= w.frames) {
                if (loop) { posFrames = 0; continue }
                ended = true
                break
            }
            if (ver != chainVersion) {
                val c = chain
                // kalau jumlah biquad sama, state dipertahankan (tanpa klik); kalau beda, mulai bersih
                if (c.coefs.size != cf.size) states = Array(c.coefs.size * chOut) { DoubleArray(2) }
                cf = c.coefs
                ver = chainVersion
            }
            val n = min(block, w.frames - pos)
            val useEq = eqOn && cf.isNotEmpty()
            for (i in 0 until n) {
                var mono = 0.0
                for (c in 0 until chOut) {
                    val v = w.data[(pos + i) * chOut + c] / 32768.0
                    x[c] = v
                    mono += v
                }
                val tp = tapPos
                tapPre[tp] = (mono / chOut).toFloat()
                var mo = 0.0
                for (c in 0 until chOut) {
                    var y = x[c]
                    if (useEq) {
                        for (k in cf.indices) {
                            val co = cf[k]
                            val st = states[k * chOut + c]
                            val o = co[0] * y + st[0]
                            st[0] = co[1] * y - co[3] * o + st[1]
                            st[1] = co[2] * y - co[4] * o
                            y = o
                        }
                    }
                    mo += y
                    out[i * chOut + c] = (y * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                }
                tapPost[tp] = (mo / chOut).toFloat()
                tapPos = (tp + 1) % tapN
            }
            track.write(out, 0, n * chOut)
            pos += n
            posFrames = pos
        }
        try { track.stop() } catch (_: Exception) {}
        track.release()
        playing = false
        if (ended) {
            posFrames = 0
            onEnded()
        }
    }
}
