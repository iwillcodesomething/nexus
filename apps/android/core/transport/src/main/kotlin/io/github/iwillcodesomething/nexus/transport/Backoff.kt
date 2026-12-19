package io.github.iwillcodesomething.nexus.transport

import kotlin.random.Random

/** 1, 2, 4 … 60 sn, ±%20 sapma (PROTOCOL §5.3). */
object Backoff {
    private val steps = longArrayOf(1_000, 2_000, 4_000, 8_000, 16_000, 32_000, 60_000)

    fun baseDelayMs(attempt: Int): Long = steps[attempt.coerceIn(0, steps.size - 1)]

    fun delayMs(attempt: Int, random: Random = Random.Default): Long {
        val base = baseDelayMs(attempt)
        val jitter = (base * 0.2 * (random.nextDouble() * 2 - 1)).toLong()
        return base + jitter
    }
}
