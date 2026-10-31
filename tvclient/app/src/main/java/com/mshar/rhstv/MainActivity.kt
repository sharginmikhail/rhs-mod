package com.mshar.rhstv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

sealed interface Screen {
  data object Login : Screen

  /** A nav rail section; [genreId] filters Каталог, Фильмы and Сериалы. */
  data class Section(val item: NavItem, val genreId: Long? = null) : Screen

  data class Detail(val id: Long) : Screen

  data class Player(val id: Long, val episodeId: Long? = null, val fromStart: Boolean = false) : Screen
}

class MainActivity : ComponentActivity() {
  private lateinit var voice: VoiceInput
  private lateinit var api: RhsApi
  /** A screen to open, set by the debug broadcast DEBUG_PLAY. */
  private val debugOpen = androidx.compose.runtime.mutableStateOf<Screen?>(null)
  private var okDown: KeyEvent? = null
  private var okHeld = false
  private var debugReceiver: BroadcastReceiver? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val session = Session(this)
    api = RhsApi(session, cacheDir)
    val assistant = Assistant(this, cacheDir) { api.genres(cached = true) ?: runCatching { api.genres() }.getOrNull().orEmpty() }
    voice = VoiceInput(this)
    setContent { RhsTheme { App(api, session, voice, assistant, debugOpen, onQuit = ::finish) } }
    if (BuildConfig.DEBUG) registerDebugVoice()
  }

  /**
   * Debug builds take phrases over adb: `am broadcast -a com.mshar.rhstv.DEBUG_VOICE --es text "пауза"`;
   * DEBUG_REC (--ei ms 5000) records the microphone into cache/rec.wav and logs its loudness.
   */
  private fun registerDebugVoice() {
    val receiver =
        object : BroadcastReceiver() {
          override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
              DEBUG_VOICE -> intent.getStringExtra("text")?.let(voice::deliver)
              DEBUG_REC -> debugRecord(intent.getIntExtra("ms", 5000))
              // --ez on true: the player stops reporting progress to RHS (testing on a real account).
              DEBUG_QUIET -> api.reportViews = !intent.getBooleanExtra("on", true)
              // --el id <video id>: the player opens it.
              DEBUG_PLAY -> debugOpen.value = Screen.Player(intent.getLongExtra("id", 0))
              // A held OK of --ei ms milliseconds.
              DEBUG_HOLD -> {
                voice.release()
                voice.service = intent.getStringExtra("svc")?.let(android.content.ComponentName::unflattenFromString)
                voice.preferOffline = intent.getBooleanExtra("offline", false)
                voice.start(hold = true)
                window.decorView.postDelayed({ voice.letGo() }, intent.getIntExtra("ms", 6000).toLong())
              }
            }
          }
        }
    val filter = IntentFilter().apply {
      addAction(DEBUG_VOICE)
      addAction(DEBUG_REC)
      addAction(DEBUG_HOLD)
      addAction(DEBUG_QUIET)
      addAction(DEBUG_PLAY)
    }
    ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    debugReceiver = receiver
  }

  private fun debugRecord(ms: Int) {
    val recorder = Recorder().apply { onLevel = { android.util.Log.d("RhsRec", "rms $it") } }
    if (!recorder.start()) return android.util.Log.w("RhsRec", "recorder did not start").let {}
    window.decorView.postDelayed({ java.io.File(cacheDir, "rec.wav").writeBytes(recorder.stop()) }, ms.toLong())
  }

  override fun onDestroy() {
    debugReceiver?.let(::unregisterReceiver)
    voice.release()
    super.onDestroy()
  }

  /**
   * Holding OK on the remote talks to the app (the Assistant button belongs to the system).
   * A short press is held back until release and then replayed, so clicks still work; a long
   * press never reaches the focused button.
   */
  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    when (event.keyCode) {
      KeyEvent.KEYCODE_DPAD_CENTER,
      KeyEvent.KEYCODE_NUMPAD_ENTER -> {
        when (event.action) {
          KeyEvent.ACTION_DOWN -> {
            if (event.repeatCount == 0) {
              okDown = KeyEvent(event)
              okHeld = false
            } else if (!okHeld) {
              okHeld = true
              okDown = null
              voice.start(hold = true)
            }
            return true
          }
          KeyEvent.ACTION_UP -> {
            // Listening lasts as long as OK is held (and a moment more: the remote's sound lags).
            if (okHeld) {
              okHeld = false
              voice.letGo()
              return true
            }
            val down = okDown ?: return super.dispatchKeyEvent(event)
            okDown = null
            super.dispatchKeyEvent(down)
            return super.dispatchKeyEvent(event)
          }
        }
      }
      KeyEvent.KEYCODE_SEARCH,
      KeyEvent.KEYCODE_VOICE_ASSIST -> {
        if (event.action == KeyEvent.ACTION_UP) voice.start()
        return true
      }
      KeyEvent.KEYCODE_BACK ->
          if (voice.isListening) {
            if (event.action == KeyEvent.ACTION_UP) voice.cancel()
            return true
          }
    }
    return super.dispatchKeyEvent(event)
  }

  companion object {
    const val DEBUG_VOICE = "com.mshar.rhstv.DEBUG_VOICE"
    const val DEBUG_REC = "com.mshar.rhstv.DEBUG_REC"
    const val DEBUG_HOLD = "com.mshar.rhstv.DEBUG_HOLD"
    const val DEBUG_QUIET = "com.mshar.rhstv.DEBUG_QUIET"
    const val DEBUG_PLAY = "com.mshar.rhstv.DEBUG_PLAY"
  }
}

@Composable
fun App(
    api: RhsApi,
    session: Session,
    voice: VoiceInput,
    assistant: Assistant,
    debugOpen: androidx.compose.runtime.MutableState<Screen?>,
    onQuit: () -> Unit,
) {
  val stack = remember {
    mutableStateListOf<Screen>(if (session.token != null) Screen.Section(NavItem.Home) else Screen.Login)
  }
  val home = remember { HomeModel() }
  val search = remember { SearchModel() }
  val catalogs = remember { mutableMapOf<String, CatalogModel>() }
  val current = stack.last()
  val context = androidx.compose.ui.platform.LocalContext.current
  val updater = remember { AppUpdater(context) }
  var updateBanner by remember { mutableStateOf<UpdateInfo?>(null) }
  LaunchedEffect(Unit) {
    delay(4000)
    runCatching { updater.checkForUpdate() }.getOrNull()?.let { updateBanner = it }
  }

  fun open(screen: Screen) {
    stack.add(screen)
  }

  fun back() {
    if (stack.size > 1) stack.removeAt(stack.lastIndex) else onQuit()
  }

  /** Nav rail sections sit right above Home, so Back from any of them lands on Home. */
  fun section(item: NavItem, genreId: Long? = null) {
    stack.clear()
    stack.add(Screen.Section(NavItem.Home))
    if (item != NavItem.Home) stack.add(Screen.Section(item, genreId))
  }

  fun signedOut() {
    session.signOut(cacheDir = null)
    api.clearMemoryCache()
    home.loaded = false
    home.hero = null
    catalogs.clear()
    stack.clear()
    stack.add(Screen.Login)
  }

  /** [phrase]: the words for Gemini; [understood]: its answer when the player already has it. */
  fun searchFor(query: String, phrase: String? = null, understood: Understanding.Find? = null) {
    search.submit(query, phrase, understood)
    if (current != Screen.Section(NavItem.Search)) section(NavItem.Search)
  }

  SideEffect {
    voice.defaultHandler = { phrase ->
      if (stack.last() == Screen.Login) "Сначала войдите в аккаунт"
      else
          when (val cmd = VoiceParser.parse(phrase)) {
            VoiceCommand.Home -> { section(NavItem.Home); null }
            VoiceCommand.Back -> { back(); null }
            is VoiceCommand.Search -> { searchFor(cmd.query, phrase); VoiceInput.SEARCHING }
            // Not a command: the search screen asks Gemini what the phrase wants (it may also
            // be "открой избранное"); without Gemini the words go to the search as they are.
            null -> {
              if (assistant.enabled) searchFor(phrase, phrase) else searchFor(VoiceParser.searchQuery(phrase))
              VoiceInput.SEARCHING
            }
            else ->
                if (assistant.enabled) {
                  searchFor(phrase, phrase)
                  VoiceInput.SEARCHING
                } else "Эта команда работает в плеере"
          }
    }
  }
  BackHandler(enabled = stack.size > 1) { back() }
  LaunchedEffect(debugOpen.value) { debugOpen.value?.let { open(it); debugOpen.value = null } }

  // Once signed in, and after the home screen has had its turn, fill every tab's device copy.
  val signedIn = session.token != null
  LaunchedEffect(signedIn) {
    if (!signedIn) return@LaunchedEffect
    delay(6000)
    runCatching { api.warmCache() }
  }

  Box(Modifier.fillMaxSize().background(Rhs.Ground)) {
    key(current) {
      when (val s = current) {
        Screen.Login ->
            LoginScreen(api, session) {
              home.loaded = false
              section(NavItem.Home)
            }
        is Screen.Section ->
            when (s.item) {
              NavItem.Home ->
                  HomeScreen(
                      api,
                      home,
                      onNav = { section(it) },
                      onOpen = { open(Screen.Detail(it.id)) },
                      onPlay = { open(Screen.Player(it.id)) },
                      onGenre = { section(NavItem.Catalog, it.id) },
                      onUnauthorized = ::signedOut,
                  )
              NavItem.Search ->
                  SearchScreen(api, search, voice, assistant, { section(it) }, onOpen = { open(Screen.Detail(it.id)) })
              NavItem.Catalog,
              NavItem.Movies,
              NavItem.Series ->
                  CatalogScreen(
                      api,
                      s.item,
                      s.genreId,
                      catalogs,
                      onNav = { section(it) },
                      // A genre tile opens over the tiles, so Back returns to them.
                      onGenre = { open(Screen.Section(NavItem.Catalog, it.id)) },
                      onOpen = { open(Screen.Detail(it.id)) },
                      onUnauthorized = ::signedOut,
                  )
              NavItem.Recommendations ->
                  ListScreen(
                      api,
                s.item, "Фильмы и сериалы с высоким рейтингом (8.0+)", { recommendations(it) },
                      { section(it) }, { open(Screen.Detail(it.id)) }, ::signedOut,
                  )
              NavItem.Favorites ->
                  ListScreen(
                      api,
                s.item, null, { favorites(it) },
                      { section(it) }, { open(Screen.Detail(it.id)) }, ::signedOut,
                  )
              NavItem.Profile -> ProfileScreen(api, { section(it) }, onSignOut = ::signedOut)
            }
        is Screen.Detail ->
            DetailScreen(
                api,
                s.id,
                onPlay = { series, episode, fromStart -> open(Screen.Player(series.id, episode?.id, fromStart)) },
                onUnauthorized = ::signedOut,
                onSearch = { searchFor(it) },
            )
        is Screen.Player ->
            PlayerScreen(
                api,
                session,
                voice,
                s.id,
                s.episodeId,
                s.fromStart,
                assistant,
                onExit = ::back,
                onHome = { section(NavItem.Home) },
                onNav = { section(it) },
                onSearch = ::searchFor,
                onUnauthorized = ::signedOut,
            )
      }
    }
    VoiceOverlay(voice.state, Modifier.align(Alignment.TopCenter).padding(top = SAFE_V))
    updateBanner?.let { info ->
      Row(
          Modifier
              .align(Alignment.BottomEnd)
              .padding(end = 40.dp, bottom = SAFE_V)
              .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
              .background(Rhs.Scrim)
              .padding(horizontal = 14.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Доступно обновление ${info.versionName}", fontSize = 12.sp, color = Rhs.Text)
        PillButton("Обновить", primary = true, height = 28.dp, onClick = {
          section(NavItem.Profile)
          updateBanner = null
        })
        PillButton("Позже", height = 28.dp, onClick = { updateBanner = null })
      }
    }
  }
}
