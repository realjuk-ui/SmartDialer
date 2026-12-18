package kr.smartdialer.core.ai

import kotlin.math.*

/** Bounded streaming windowed-sinc resampler with an anti-alias low-pass filter. */
class AudioResampler(private val rate: Int, private val emit: (Float) -> Unit) {
    init { require(rate in 8000..192000) }
    private val taps = 64
    private val phases = 1024
    private val ring = FloatArray(taps * 2)
    private var count = 0L
    private var position = 0.0
    private var finished = false
    private val step = rate / 16000.0
    private val filters = Array(phases) { phase ->
        val cutoff = 0.45 * min(1.0, 16000.0 / rate)
        val frac = phase.toDouble() / phases
        DoubleArray(taps) { k ->
            val x = k - taps / 2 + 1 - frac
            val sinc = if (abs(x) < 1e-9) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
            sinc * (0.5 + 0.5 * cos(PI * x / (taps / 2)))
        }.let { values -> val sum = values.sum(); FloatArray(taps) { (values[it] / sum).toFloat() } }
    }
    fun accept(value: Float) {
        check(!finished)
        ring[(count % ring.size).toInt()] = value.coerceIn(-1f, 1f); count++
        if (rate == 16000) { emit(value.coerceIn(-1f, 1f)); return }
        while (floor(position).toLong() + taps / 2 < count) output()
    }
    private fun output() {
        val base = floor(position).toLong()
        val filter = filters[((position - base) * phases).toInt().coerceIn(0, phases - 1)]
        var value = 0f
        for (k in 0 until taps) {
            val index = base + k - taps / 2 + 1
            if (index in maxOf(0, count - ring.size) until count) value += ring[(index % ring.size).toInt()] * filter[k]
        }
        emit(value.coerceIn(-1f, 1f)); position += step
    }
    fun finish() {
        if (finished) return
        finished = true
        if (rate != 16000) while (position < count) output()
    }
}
