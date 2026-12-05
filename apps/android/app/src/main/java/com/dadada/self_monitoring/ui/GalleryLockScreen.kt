package com.dadada.self_monitoring.ui

import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.PIN_LENGTH
import com.dadada.self_monitoring.PinResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Step { Create, Repeat, Enter, AskFingerprint }

private fun fingerprintAvailable(activity: FragmentActivity) =
  BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

/** Cancelling or failing leaves the user on the PIN pad. */
private fun scanFingerprint(activity: FragmentActivity, title: String, onSuccess: () -> Unit) {
  val callback = object : BiometricPrompt.AuthenticationCallback() {
    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
  }
  val info = BiometricPrompt.PromptInfo.Builder()
    .setTitle(title)
    .setNegativeButtonText("Отмена")
    .setAllowedAuthenticators(BIOMETRIC_STRONG)
    .build()
  BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
}

/** Shows `content` only after the PIN or the fingerprint; asks to create the PIN the first time. */
@Composable
fun GalleryGate(app: App, content: @Composable () -> Unit) {
  val activity = LocalContext.current as FragmentActivity
  // No screenshots of the gallery, including the preview in the list of recent apps.
  DisposableEffect(activity) {
    activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
  }
  val unlocked by app.galleryLock.unlocked.collectAsStateWithLifecycle()
  if (unlocked) content() else LockScreen(app, activity)
}

@Composable
private fun LockScreen(app: App, activity: FragmentActivity) {
  val lock = app.galleryLock
  var step by remember { mutableStateOf(if (lock.hasPin) Step.Enter else Step.Create) }
  var pin by remember { mutableStateOf("") }
  var first by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  var checking by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val canScan = step == Step.Enter && lock.fingerprint == true && fingerprintAvailable(activity)

  fun scan() = scanFingerprint(activity, "Открыть галерею") { lock.unlock() }

  /** The PIN is confirmed; the fingerprint question comes once, as soon as one is enrolled. */
  fun passed() {
    if (lock.fingerprint == null && fingerprintAvailable(activity)) step = Step.AskFingerprint else lock.unlock()
  }

  fun submit(entered: String) {
    checking = true
    scope.launch {
      when (step) {
        Step.Create -> {
          first = entered
          step = Step.Repeat
        }
        Step.Repeat ->
          if (entered == first) {
            withContext(Dispatchers.Default) { lock.setPin(entered) }
            passed()
          } else {
            step = Step.Create
            error = "PIN-коды не совпали, попробуйте ещё раз"
          }
        Step.Enter -> when (val result = withContext(Dispatchers.Default) { lock.check(entered) }) {
          PinResult.Ok -> passed()
          PinResult.Wrong -> error = "Неверный PIN-код"
          is PinResult.Wait -> error = "Слишком много попыток. Подождите ${result.seconds} с"
        }
        Step.AskFingerprint -> {}
      }
      pin = ""
      checking = false
    }
  }

  fun press(digit: Char) {
    if (checking || pin.length >= PIN_LENGTH) return
    error = null
    pin += digit
    if (pin.length == PIN_LENGTH) submit(pin)
  }

  // Offer the fingerprint right away, once the app is actually on screen.
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(Unit) {
    if (canScan) owner.lifecycle.withResumed { scan() }
  }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
  ) {
    Icon(Icons.Filled.Lock, contentDescription = null, Modifier.size(40.dp), tint = Accent)
    Text(
      when (step) {
        Step.Create -> "Придумайте PIN-код для галереи"
        Step.Repeat -> "Повторите PIN-код"
        else -> "Введите PIN-код"
      },
      style = MaterialTheme.typography.headlineSmall,
      textAlign = TextAlign.Center,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
      repeat(PIN_LENGTH) {
        val color = if (it < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        Box(Modifier.size(16.dp).background(color, CircleShape))
      }
    }
    Box(Modifier.size(width = 300.dp, height = 40.dp), contentAlignment = Alignment.Center) {
      error?.let { ErrorText(it) }
    }
    listOf("123", "456", "789").forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { row.forEach { Digit(it) { press(it) } } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
      Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        if (canScan) {
          IconButton(onClick = ::scan, Modifier.size(72.dp)) {
            Icon(Icons.Filled.Fingerprint, "Войти по отпечатку", Modifier.size(36.dp))
          }
        }
      }
      Digit('0') { press('0') }
      IconButton(onClick = { if (!checking) pin = pin.dropLast(1) }, Modifier.size(72.dp)) {
        Icon(Icons.AutoMirrored.Filled.Backspace, "Стереть")
      }
    }
    if (step == Step.Enter) Note("Забыли PIN-код? Выйдите из аккаунта в настройках и войдите снова.")
  }

  if (step == Step.AskFingerprint) {
    fun decline() {
      lock.setFingerprint(false)
      lock.unlock()
    }
    AlertDialog(
      // Closing the dialog without an answer is not a refusal; it is asked again next time.
      onDismissRequest = { lock.unlock() },
      title = { Text("Вход по отпечатку") },
      text = { Text("Разрешить открывать галерею по отпечатку пальца?") },
      confirmButton = {
        TextButton(onClick = {
          scanFingerprint(activity, "Приложите палец") {
            lock.setFingerprint(true)
            lock.unlock()
          }
        }) { Text("Разрешить") }
      },
      dismissButton = { TextButton(onClick = ::decline) { Text("Отклонить") } },
    )
  }
}

@Composable
private fun Digit(digit: Char, onClick: () -> Unit) {
  FilledTonalButton(onClick, Modifier.size(72.dp), shape = CircleShape) {
    Text(digit.toString(), style = MaterialTheme.typography.titleLarge)
  }
}
