package com.forgeai.studio.agent

import com.forgeai.studio.data.RateLimitState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RateLimitPacer {

    private val mutex = Mutex()
    private val requestTimestamps = ArrayDeque<Long>()

    private val _state = MutableStateFlow(RateLimitState())
    val state: StateFlow<RateLimitState> = _state.asStateFlow()

    suspend fun awaitSlot(enabled: Boolean, maxRpm: Int) {
        if (!enabled || maxRpm <= 0) return
        val windowMs = 60_000L

        while (true) {
            var waitMs = 0L
            mutex.withLock {
                val now = System.currentTimeMillis()
                while (requestTimestamps.isNotEmpty() && now - requestTimestamps.first() >= windowMs) {
                    requestTimestamps.removeFirst()
                }
                if (requestTimestamps.size < maxRpm) {
                    requestTimestamps.addLast(now)
                    _state.value = RateLimitState()
                    return
                } else {
                    val oldest = requestTimestamps.first()
                    waitMs = (oldest + windowMs - now + 250L).coerceAtLeast(500L)
                }
            }

            val secs = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
            for (rem in secs downTo 1) {
                _state.value = RateLimitState(
                    isCoolingDown = true,
                    remainingSeconds = rem,
                    reason = "Free-Tier RPM Pacer ($maxRpm RPM limit)",
                    attemptNumber = 0
                )
                delay(1000L)
            }
            _state.value = RateLimitState()
        }
    }

    suspend fun countdownFor429(retryAfterSeconds: Int?, attempt: Int) {
        val baseWait = retryAfterSeconds ?: (12 * attempt).coerceAtMost(45)
        for (rem in baseWait downTo 1) {
            _state.value = RateLimitState(
                isCoolingDown = true,
                remainingSeconds = rem,
                reason = "HTTP 429 Rate Limit — Auto-resuming",
                attemptNumber = attempt
            )
            delay(1000L)
        }
        _state.value = RateLimitState()
    }

    fun clear() {
        _state.value = RateLimitState()
    }
}
