package com.dadada.self_monitoring

import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

const val PIN_LENGTH = 4

/** Wrong PINs in a row allowed before each further try has to wait. */
private const val FREE_TRIES = 5
private const val PENALTY_MS = 30_000L

/** How long the camera or the file picker may be open before the gallery locks anyway. */
private const val EXTERNAL_LIMIT_MS = 5 * 60_000L

sealed interface PinResult {
  data object Ok : PinResult
  data object Wrong : PinResult
  data class Wait(val seconds: Int) : PinResult
}

/**
 * The PIN of the gallery. Only a salted hash is stored. The gallery stays open until
 * the app leaves the screen.
 */
class GalleryLock(
  private val prefs: SharedPreferences,
  private val now: () -> Long = System::currentTimeMillis,
  private val uptime: () -> Long = SystemClock::elapsedRealtime,
) {
  private val open = MutableStateFlow(false)
  val unlocked = open.asStateFlow()

  /** When the gallery opened the camera or the file picker, null otherwise. */
  private var externalSince: Long? = null

  val hasPin get() = prefs.contains("hash")

  /** Null until the user has allowed or declined the fingerprint. */
  val fingerprint: Boolean? get() = if (prefs.contains("fingerprint")) prefs.getBoolean("fingerprint", false) else null

  fun setFingerprint(allowed: Boolean) = prefs.edit().putBoolean("fingerprint", allowed).apply()

  fun setPin(pin: String) {
    require(pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }) { "PIN-код состоит из $PIN_LENGTH цифр" }
    val salt = ByteArray(16).also(SecureRandom()::nextBytes)
    prefs.edit().clear().putString("salt", encode(salt)).putString("hash", encode(hash(pin, salt))).apply()
  }

  /** Slow on purpose; call off the main thread. Does not unlock by itself. */
  @Synchronized
  fun check(pin: String): PinResult {
    val wait = prefs.getLong("blocked_until", 0) - now()
    // The upper bound frees a user whose clock was moved back.
    if (wait in 1..PENALTY_MS) return PinResult.Wait(((wait + 999) / 1000).toInt())
    val salt = decode(prefs.getString("salt", null) ?: return PinResult.Wrong)
    val stored = decode(prefs.getString("hash", null) ?: return PinResult.Wrong)
    if (MessageDigest.isEqual(stored, hash(pin, salt))) {
      prefs.edit().remove("failures").remove("blocked_until").apply()
      return PinResult.Ok
    }
    val failures = prefs.getInt("failures", 0) + 1
    val edit = prefs.edit().putInt("failures", failures)
    if (failures >= FREE_TRIES) edit.putLong("blocked_until", now() + PENALTY_MS)
    edit.apply()
    return if (failures >= FREE_TRIES) PinResult.Wait((PENALTY_MS / 1000).toInt()) else PinResult.Wrong
  }

  fun unlock() {
    open.value = true
  }

  /** The app left the screen. */
  fun appHidden() {
    if (externalSince == null) open.value = false
  }

  fun externalOpened() {
    externalSince = uptime()
  }

  fun externalClosed() {
    val since = externalSince ?: return
    externalSince = null
    if (uptime() - since > EXTERNAL_LIMIT_MS) open.value = false
  }

  /** Forgets the PIN; used on logout. */
  fun clear() {
    prefs.edit().clear().apply()
    externalSince = null
    open.value = false
  }

  private fun hash(pin: String, salt: ByteArray): ByteArray =
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
      .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 100_000, 256))
      .encoded

  private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

  private fun decode(text: String) = Base64.decode(text, Base64.NO_WRAP)
}
