package com.dadada.self_monitoring

/**
 * Counts screen-on time towards the next eye rest. A screen that was off for at
 * least the length of a rest counts as the rest itself and restarts the count.
 * Pure logic; times are milliseconds of a monotonic clock.
 */
class EyeRestTimer {
  private var used = 0L
  private var onSince: Long? = null
  private var offSince: Long? = null

  fun screenOn(now: Long, restMs: Long) {
    if (onSince != null) return
    offSince?.let { if (now - it >= restMs) used = 0 }
    offSince = null
    onSince = now
  }

  fun screenOff(now: Long) {
    val since = onSince ?: return
    used += now - since
    onSince = null
    offSince = now
  }

  /** Screen use left until the rest is due, or null while the screen is off. */
  fun remaining(now: Long, intervalMs: Long): Long? {
    val since = onSince ?: return null
    return (intervalMs - used - (now - since)).coerceAtLeast(0)
  }

  /** The rest was announced or taken: start over. */
  fun reset(now: Long) {
    used = 0
    if (onSince != null) onSince = now
  }

  /** The next reminder comes after `delayMs` of screen use. */
  fun snooze(now: Long, intervalMs: Long, delayMs: Long) {
    reset(now)
    used = intervalMs - delayMs
  }
}
