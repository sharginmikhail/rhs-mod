package com.mshar.rhstv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

sealed interface VoiceState {
  data object Idle : VoiceState

  /** [ready]: the microphone delivers sound. The remote's Bluetooth mic needs ~2 s to wake. */
  data class Listening(val partial: String, val ready: Boolean = false) : VoiceState

  data class Heard(val text: String, val feedback: String?) : VoiceState

  data class Failed(val message: String) : VoiceState
}

/**
 * Speech input through the system recognizer (on Google TV it listens through the remote's
 * microphone). Screens decide what a phrase means: [handler] returns the text for the result
 * chip, or null for none.
 */
class VoiceInput(private val activity: ComponentActivity) : RecognitionListener {
  var state: VoiceState by mutableStateOf(VoiceState.Idle)
    private set

  /** The app-wide meaning of a phrase (search, navigation). */
  var defaultHandler: (String) -> String? = { null }

  /** Set by the player while it is on screen; wins over [defaultHandler]. */
  var overrideHandler: ((String) -> String?)? = null

  private var recognizer: SpeechRecognizer? = null

  /** Recognition service to use instead of the system default; null = default. */
  var service: android.content.ComponentName? = null
  var preferOffline = false
  private val main = Handler(Looper.getMainLooper())
  private val hide = Runnable { state = VoiceState.Idle }

  private val permission =
      activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else show(VoiceState.Failed("Нет доступа к микрофону"))
      }

  val isListening: Boolean
    get() = state is VoiceState.Listening

  /**
   * The viewer holds OK: the session lasts until [letGo], however long they wait to speak. The
   * system recognizer decides on its own that a phrase is over (and on Google TV gives up after
   * a second or two of nothing), so while OK is held it is simply started again.
   */
  private var held = false
  /** Phrases recognized during this session: a held one may hear several. */
  private val heard = StringBuilder()
  private var sessionStarted = 0L
  private val stopAfterRelease = Runnable { recognizer?.stopListening() }
  private val listenAgain = Runnable { if (isListening) listen() }

  /** [hold]: push-to-talk, until [letGo]; otherwise the session ends on silence. */
  fun start(hold: Boolean = false) {
    if (isListening) return
    held = hold
    heard.clear()
    sessionStarted = System.currentTimeMillis()
    val granted =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    if (granted) begin() else permission.launch(Manifest.permission.RECORD_AUDIO)
  }

  /** The viewer let go of OK. The remote's sound lags behind, so the session ends a moment later. */
  fun letGo() {
    if (!held) return
    held = false
    if (isListening) main.postDelayed(stopAfterRelease, RELEASE_TAIL_MS)
  }

  /** The on-screen microphone pressed again: stop and recognize what was said so far. */
  fun finish() {
    held = false
    if (isListening) recognizer?.stopListening()
  }

  fun cancel() {
    held = false
    heard.clear()
    main.removeCallbacks(stopAfterRelease)
    main.removeCallbacks(listenAgain)
    recognizer?.cancel()
    show(VoiceState.Idle)
  }

  /** Acts on [text] as if it had been spoken (also used by the debug broadcast). */
  fun deliver(text: String) {
    val feedback =
        runCatching { (overrideHandler ?: defaultHandler)(text) }
            .getOrElse { "Ошибка: ${it.message}" }
    Log.d(TAG, "heard: $text → ${feedback ?: "—"}")
    // A handler that asked Gemini answers later through update(); the pill waits for it. A
    // phrase handed to the search leaves soon: the search field shows it already.
    val hideAfter =
        when (feedback) {
          THINKING -> 15_000L
          SEARCHING -> 1500L
          else -> 3500L
        }
    show(VoiceState.Heard(text, feedback), hideAfterMs = hideAfter)
  }

  /** The late result of the phrase on screen (a handler returned [THINKING] for it). */
  fun update(feedback: String?) {
    Log.d(TAG, "answer: ${feedback ?: "—"}")
    val heard = state as? VoiceState.Heard ?: return
    show(heard.copy(feedback = feedback), hideAfterMs = 3500)
  }

  fun release() {
    main.removeCallbacks(hide)
    main.removeCallbacks(stopAfterRelease)
    main.removeCallbacks(listenAgain)
    recognizer?.destroy()
    recognizer = null
  }

  private fun begin() {
    if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
      show(VoiceState.Failed("Распознавание речи недоступно на этом устройстве"), hideAfterMs = 4000)
      return
    }
    show(VoiceState.Listening(""))
    listen()
  }

  private fun listen() {
    val r =
        recognizer
            ?: (service?.let { SpeechRecognizer.createSpeechRecognizer(activity, it) } ?: SpeechRecognizer.createSpeechRecognizer(activity)).also {
              it.setRecognitionListener(this)
              recognizer = it
            }
    val intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Asks the recognizer not to end the phrase early; it may not listen, hence the restarts.
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, if (held) MAX_SESSION_MS else 3000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
    r.startListening(intent)
  }

  /** Whether a phrase the recognizer considers over (or never heard) is not the end yet. */
  private fun keepListening(): Boolean =
      held && isListening && System.currentTimeMillis() - sessionStarted < MAX_SESSION_MS

  /** The session is over: act on everything heard. */
  private fun complete() {
    main.removeCallbacks(stopAfterRelease)
    val text = heard.toString().trim()
    heard.clear()
    if (text.isEmpty()) show(VoiceState.Failed("Ничего не расслышал"), hideAfterMs = 2500) else deliver(text)
  }

  private fun show(newState: VoiceState, hideAfterMs: Long = 0) {
    main.removeCallbacks(hide)
    state = newState
    if (hideAfterMs > 0) main.postDelayed(hide, hideAfterMs)
  }

  override fun onPartialResults(partialResults: Bundle?) {
    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
    if (!text.isNullOrBlank() && isListening) show(VoiceState.Listening("$heard $text".trim(), ready = true))
  }

  override fun onResults(results: Bundle?) {
    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
    if (!text.isNullOrBlank()) heard.append(' ').append(text)
    Log.d(TAG, "result «${text.orEmpty()}»${if (held) ", OK still held" else ""}")
    if (keepListening()) {
      show(VoiceState.Listening(heard.toString().trim(), ready = true))
      main.post(listenAgain)
    } else complete()
  }

  override fun onError(error: Int) {
    Log.w(TAG, "recognizer error $error${if (held) ", OK still held" else ""}")
    val silence =
        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
    if (silence && keepListening()) {
      main.postDelayed(listenAgain, if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 300 else 0)
      return
    }
    // Stopped by us (OK let go) or by silence: what was heard so far is the phrase.
    if (silence || heard.isNotEmpty() || error == SpeechRecognizer.ERROR_CLIENT) {
      complete()
      return
    }
    val message =
        when (error) {
          SpeechRecognizer.ERROR_NETWORK,
          SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет связи с сервисом распознавания"
          SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет доступа к микрофону"
          SpeechRecognizer.ERROR_AUDIO -> "Микрофон пульта недоступен"
          else -> "Ошибка распознавания ($error)"
        }
    show(VoiceState.Failed(message), hideAfterMs = 3000)
  }

  override fun onReadyForSpeech(params: Bundle?) {
    (state as? VoiceState.Listening)?.let { show(it.copy(ready = true)) }
  }

  override fun onBeginningOfSpeech() {
    (state as? VoiceState.Listening)?.let { show(it.copy(ready = true)) }
  }

  override fun onRmsChanged(rmsdB: Float) {}

  override fun onBufferReceived(buffer: ByteArray?) {}

  override fun onEndOfSpeech() {}

  override fun onEvent(eventType: Int, params: Bundle?) {}

  companion object {
    /** Result chip while Gemini works out a phrase the rules did not understand. */
    const val THINKING = "Думаю…"
    /** Result chip of a phrase that went to the search screen. */
    const val SEARCHING = "Ищу"
    private const val TAG = "RhsVoice"
    private const val MAX_SESSION_MS = 30_000L
    /** How long after OK is let go the session still listens: the remote's sound comes late. */
    private const val RELEASE_TAIL_MS = 700L
  }
}

/** The pill at the top of the screen from the mockup: microphone, phrase, result. */
@Composable
fun VoiceOverlay(state: VoiceState, modifier: Modifier = Modifier) {
  AnimatedVisibility(state != VoiceState.Idle, modifier, enter = fadeIn(), exit = fadeOut()) {
    Row(
        Modifier.widthIn(max = 640.dp)
            .clip(CircleShape)
            .background(Color(0xE00F0D0C))
            .padding(start = 9.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
      val listening = (state as? VoiceState.Listening)?.ready == true
      Box(
          Modifier.size(32.dp).clip(CircleShape).background(if (listening) Rhs.Accent else Rhs.Raised),
          contentAlignment = Alignment.Center,
      ) {
        Icon(RhsIcons.Mic, null, Modifier.size(15.dp), tint = Color.White)
      }
      val text =
          when (state) {
            is VoiceState.Listening ->
                when {
                  state.partial.isNotEmpty() -> "«${state.partial}»"
                  state.ready -> "Говорите…"
                  else -> "Включаю микрофон пульта…"
                }
            is VoiceState.Heard -> "«${state.text}»"
            is VoiceState.Failed -> state.message
            VoiceState.Idle -> ""
          }
      Text(
          text,
          fontSize = 15.sp,
          fontWeight = FontWeight.SemiBold,
          color = if (state is VoiceState.Failed) Rhs.Muted else Rhs.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
      )
      val feedback = (state as? VoiceState.Heard)?.feedback
      if (feedback != null) {
        Text(
            feedback,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Rhs.Ground,
            maxLines = 1,
            modifier =
                Modifier.clip(CircleShape).background(Rhs.Focus).padding(horizontal = 10.dp, vertical = 5.dp),
        )
      }
    }
  }
}
