package com.farmhome.app

data class DebounceUpdate(
    val consecutiveFrames: Int,
    val triggered: Boolean,
)

class OnDeviceDebouncer(
    var requiredFrames: Int = 3,
    var cooldownMillis: Long = 8_000L,
) {
    private var consecutiveFrames = 0
    private var lastTriggeredAt = Long.MIN_VALUE

    init {
        require(requiredFrames in 1..120) { "requiredFrames must be in 1..120" }
        require(cooldownMillis >= 0L) { "cooldownMillis must not be negative" }
    }

    fun onFrame(personCount: Int, nowMillis: Long): DebounceUpdate {
        if (personCount <= 0) {
            consecutiveFrames = 0
            return DebounceUpdate(0, false)
        }
        consecutiveFrames = (consecutiveFrames + 1).coerceAtMost(requiredFrames)
        val cooldownFinished =
            lastTriggeredAt == Long.MIN_VALUE || nowMillis - lastTriggeredAt >= cooldownMillis
        if (consecutiveFrames < requiredFrames || !cooldownFinished) {
            return DebounceUpdate(consecutiveFrames, false)
        }
        lastTriggeredAt = nowMillis
        return DebounceUpdate(consecutiveFrames, true)
    }

    fun reset() {
        consecutiveFrames = 0
    }
}
