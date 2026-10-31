package com.mshar.rhstv

import android.util.Log
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class TrackMenu(val title: String) {
  Audio("Озвучка"),
  Text("Субтитры"),
  Quality("Качество"),
  Aspect("Масштаб"),
}

/** [language]: the track's language code when the stream names one. */
private data class TrackOption(val label: String, val selected: Boolean, val language: String? = null, val apply: () -> Unit)

/**
 * Plays a film or an episode. [videoId] may be a series (the episode to resume is picked), an
 * episode or a film; [episodeId] picks a specific episode of a series.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    api: RhsApi,
    session: Session,
    voice: VoiceInput,
    videoId: Long,
    episodeId: Long?,
    fromStart: Boolean,
    assistant: Assistant,
    onExit: () -> Unit,
    onHome: () -> Unit,
    onNav: (NavItem) -> Unit,
    onSearch: (query: String, phrase: String?, understood: Understanding.Find?) -> Unit,
    onUnauthorized: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()
  val player = remember {
    ExoPlayer.Builder(context).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build().apply {
      trackSelectionParameters = trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).build()
    }
  }
  var series by remember { mutableStateOf<Video?>(null) }
  var current by remember { mutableStateOf<Video?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  var loading by remember { mutableStateOf(true) }
  var isPlaying by remember { mutableStateOf(false) }
  var position by remember { mutableLongStateOf(0L) }
  var duration by remember { mutableLongStateOf(0L) }
  var buffered by remember { mutableLongStateOf(0L) }
  var tracks by remember { mutableStateOf(Tracks.EMPTY) }
  var controls by remember { mutableStateOf(true) }
  var touched by remember { mutableLongStateOf(0L) }
  var menu by remember { mutableStateOf<TrackMenu?>(null) }
  var seekHint by remember { mutableStateOf<String?>(null) }
  /** Where the seek bar's thumb is being moved to with the remote; null when it is not. */
  var scrubTo by remember { mutableStateOf<Long?>(null) }
  var resizeMode by remember {
    mutableIntStateOf(
        when (session.resizeMode) {
          1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
          2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
          else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    )
  }
  var autoNextSeconds by remember { mutableIntStateOf(-1) }
  var autoNextCancelled by remember { mutableStateOf(false) }

  val seekBar = remember { FocusRequester() }
  val root = remember { FocusRequester() }
  val playButton = remember { FocusRequester() }
  val skipButton = remember { FocusRequester() }

  fun showControls() {
    controls = true
    touched = System.currentTimeMillis()
  }

  fun playEpisode(target: Video, startFromBeginning: Boolean = false) {
    scope.launch {
      loading = true
      error = null
      autoNextSeconds = -1
      autoNextCancelled = false
      try {
        val full = if (target.isPlayable) target else api.video(target.id)
        if (!full.isPlayable) {
          error = "У «${full.title}» нет ссылки на поток. Возможно, нужна подписка."
          return@launch
        }
        current = full
        val startMs = if (startFromBeginning || full.isWatched) 0L else full.lastPositionSec * 1000
        player.setMediaItem(mediaItem(full, session.token), startMs)
        player.prepare()
        player.play()
        Log.d(TAG, "play ${full.id} «${full.title}» drm=${full.licenseUrl != null} url=${full.url ?: full.hls}")
      } catch (e: Exception) {
        if ((e as? ApiException)?.code == 401) onUnauthorized() else error = errorText(e)
      } finally {
        loading = false
      }
    }
  }

  fun next(): Video? = current?.let { c -> series?.episodeAfter(c) }

  // Lifecycle awareness: pause on background, stop playback leaks
  DisposableEffect(lifecycleOwner, player) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
        player.pause()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  LaunchedEffect(videoId, episodeId) {
    try {
      if (episodeId != null) {
        val show = api.video(videoId)
        series = show
        playEpisode(show.episodes.firstOrNull { it.id == episodeId } ?: show.episodeToResume() ?: show, fromStart)
        return@LaunchedEffect
      }
      val brief = api.videoBrief(videoId)
      if (brief.episodes.isNotEmpty() || brief.type == "series") {
        val show = if (brief.episodes.isNotEmpty()) brief else api.video(videoId)
        series = show
        playEpisode(show.episodeToResume() ?: show, fromStart)
      } else {
        playEpisode(brief, fromStart)
        if (brief.seriesId > 0) series = runCatching { api.video(brief.seriesId) }.getOrNull()
      }
    } catch (e: Exception) {
      loading = false
      if ((e as? ApiException)?.code == 401) onUnauthorized() else error = errorText(e)
    }
  }

  fun optionsFor(type: Int): List<TrackOption> {
    val out = mutableListOf<TrackOption>()
    val params = player.trackSelectionParameters
    val pinned = params.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO }
    tracks.groups.filter { it.type == type }.forEachIndexed { g, group ->
      for (i in 0 until group.length) {
        if (!group.isTrackSupported(i)) continue
        val format = group.getTrackFormat(i)
        val label =
            when (type) {
              C.TRACK_TYPE_VIDEO -> if (format.height > 0) "${format.height}p" else "Дорожка ${i + 1}"
              else -> trackName(format.label, format.language) ?: "Дорожка ${g + 1}.${i + 1}"
            }
        val selected = group.isTrackSelected(i) && (type != C.TRACK_TYPE_VIDEO || pinned)
        out +=
            TrackOption(label, selected, format.language) {
              if (type == C.TRACK_TYPE_AUDIO) session.preferredAudio = label
              player.trackSelectionParameters =
                  player.trackSelectionParameters
                      .buildUpon()
                      .setTrackTypeDisabled(type, false)
                      .setForceHighestSupportedBitrate(false)
                      .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                      .build()
            }
      }
    }
    if (type == C.TRACK_TYPE_VIDEO) {
      out.sortByDescending { it.label.removeSuffix("p").toIntOrNull() ?: 0 }
      out.add(0, TrackOption("Максимальное", !pinned && params.forceHighestSupportedBitrate) {
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setForceHighestSupportedBitrate(true).build()
      })
      out.add(TrackOption("Авто (по скорости сети)", !pinned && !params.forceHighestSupportedBitrate) {
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setForceHighestSupportedBitrate(false).build()
      })
    }
    if (type == C.TRACK_TYPE_TEXT) {
      val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) || out.none { it.selected }
      out.add(0, TrackOption("Выключены", off) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
      })
    }
    return out.distinctBy { it.label }
  }

  fun optionsForMenu(m: TrackMenu): List<TrackOption> =
      when (m) {
        TrackMenu.Audio -> optionsFor(C.TRACK_TYPE_AUDIO)
        TrackMenu.Text -> optionsFor(C.TRACK_TYPE_TEXT)
        TrackMenu.Quality -> optionsFor(C.TRACK_TYPE_VIDEO)
        TrackMenu.Aspect ->
            listOf(
                TrackOption("Оригинал (Fit)", resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                  resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                  session.resizeMode = 0
                },
                TrackOption("Увеличение (Zoom)", resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                  resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                  session.resizeMode = 1
                },
                TrackOption("Растянуть (Fill)", resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) {
                  resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                  session.resizeMode = 2
                },
            )
      }

  DisposableEffect(player) {
    val listener =
        object : Player.Listener {
          override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
          }

          override fun onTracksChanged(newTracks: Tracks) {
            tracks = newTracks
            val pref = session.preferredAudio
            if (!pref.isNullOrBlank()) {
              val audios = optionsFor(C.TRACK_TYPE_AUDIO)
              val curSelected = audios.firstOrNull { it.selected }
              if (curSelected == null || !curSelected.label.equals(pref, ignoreCase = true)) {
                val match = audios.firstOrNull { it.label.contains(pref, ignoreCase = true) || pref.contains(it.label, ignoreCase = true) }
                match?.apply?.invoke()
              }
            }
          }

          override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
              next()?.let { playEpisode(it, startFromBeginning = true) } ?: showControls()
            }
          }

          override fun onPlayerError(e: PlaybackException) {
            Log.e(TAG, "playback error", e)
            error = describe(e)
          }
        }
    player.addListener(listener)
    onDispose {
      player.removeListener(listener)
      val last = current
      val pos = player.currentPosition / 1000
      player.release()
      if (last != null && pos > 0) CoroutineScope(Dispatchers.IO).launch { runCatching { api.sendView(last.id, pos) } }
    }
  }

  LaunchedEffect(Unit) {
    while (true) {
      position = player.currentPosition
      duration = player.duration.coerceAtLeast(0)
      buffered = player.bufferedPosition
      delay(400)
    }
  }

  LaunchedEffect(current?.id) {
    val id = current?.id ?: return@LaunchedEffect
    var lastSent = -1L
    while (true) {
      delay(5000)
      val sec = player.currentPosition / 1000
      if (player.isPlaying && sec != lastSent) {
        runCatching { api.sendView(id, sec) }
            .onSuccess { lastSent = sec }
            .onFailure { if ((it as? ApiException)?.code == 401) onUnauthorized() }
      }
    }
  }

  LaunchedEffect(controls, touched, isPlaying, menu) {
    if (controls && isPlaying && menu == null) {
      delay(5000)
      controls = false
    }
  }

  LaunchedEffect(controls, loading, menu) {
    if (loading || menu != null) return@LaunchedEffect
    withFrameNanos {}
    runCatching { if (controls) seekBar.requestFocus() else root.requestFocus() }
  }

  LaunchedEffect(seekHint) {
    if (seekHint != null) {
      delay(1200)
      seekHint = null
    }
  }

  val episode = current
  val introVisible =
      episode != null && episode.skipIntroTo > 0 &&
          position / 1000 in episode.skipIntroFrom until episode.skipIntroTo
  val creditsVisible = episode != null && episode.creditsFrom > 0 && position / 1000 >= episode.creditsFrom && next() != null

  // Auto-next episode countdown
  LaunchedEffect(creditsVisible, isPlaying) {
    if (creditsVisible && next() != null && !autoNextCancelled) {
      if (autoNextSeconds == -1) autoNextSeconds = 10
      while (autoNextSeconds > 0 && !autoNextCancelled) {
        delay(1000)
        autoNextSeconds--
        if (autoNextSeconds == 0) {
          next()?.let { playEpisode(it, startFromBeginning = true) }
          autoNextSeconds = -1
          break
        }
      }
    } else if (!creditsVisible) {
      autoNextSeconds = -1
      autoNextCancelled = false
    }
  }

  LaunchedEffect(introVisible, creditsVisible, controls) {
    if ((introVisible || creditsVisible) && !controls) runCatching { skipButton.requestFocus() }
  }

  fun seekBy(ms: Long, hint: Boolean = true): String {
    val target = (player.currentPosition + ms).coerceIn(0, player.duration.coerceAtLeast(0))
    player.seekTo(target)
    position = target
    val label = "${if (ms < 0) "−" else "+"}${clock(kotlin.math.abs(ms))}  →  ${clock(target)}"
    if (hint) seekHint = label
    return label
  }

  fun scrub(forward: Boolean, repeat: Int) {
    val length = player.duration
    if (length <= 0) {
      seekBy(if (forward) 10_000 else -10_000)
      return
    }
    val step =
        when {
          repeat == 0 -> 10_000L
          repeat < 20 -> 5_000L
          repeat < 60 -> 15_000L
          else -> 30_000L
        }
    scrubTo = ((scrubTo ?: player.currentPosition) + if (forward) step else -step).coerceIn(0, length)
    showControls()
  }

  fun commitScrub(): Boolean {
    val target = scrubTo ?: return false
    player.seekTo(target)
    position = target
    scrubTo = null
    return true
  }

  LaunchedEffect(scrubTo) {
    if (scrubTo == null) return@LaunchedEffect
    delay(700)
    commitScrub()
  }

  fun selectedLabel(type: Int): String? = optionsFor(type).firstOrNull { it.selected }?.label

  val aspectLabel =
      when (resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Растянуть"
        else -> "16:9"
      }

  fun perform(cmd: VoiceCommand, phrase: String): String? =
      when (cmd) {
        VoiceCommand.Pause -> { player.pause(); showControls(); "Пауза" }
        VoiceCommand.Resume -> { player.play(); "Играю" }
        is VoiceCommand.SeekBy -> seekBy(cmd.seconds * 1000, hint = false)
        is VoiceCommand.SeekTo -> { player.seekTo(cmd.seconds * 1000); "→ ${clock(cmd.seconds * 1000)}" }
        VoiceCommand.NextEpisode -> next()?.let { playEpisode(it, true); "Серия ${it.episodeNumber}" } ?: "Это последняя серия"
        VoiceCommand.PreviousEpisode ->
            current?.let { c -> series?.episodeBefore(c) }?.let { playEpisode(it, true); "Серия ${it.episodeNumber}" } ?: "Предыдущей серии нет"
        is VoiceCommand.Episode -> {
          val s = cmd.season ?: current?.seasonNumber ?: 1
          series?.episodes?.firstOrNull { it.seasonNumber == s && it.episodeNumber == cmd.episode }
              ?.let { playEpisode(it, true); "С$s · Серия ${cmd.episode}" } ?: "Нет серии ${cmd.episode} в $s сезоне"
        }
        VoiceCommand.SkipIntro -> {
          val c = current
          if (c != null && c.skipIntroTo > 0) { player.seekTo(c.skipIntroTo * 1000); "Заставка пропущена" }
          else seekBy(85_000, hint = false)
        }
        is VoiceCommand.Subtitles -> {
          val options = optionsFor(C.TRACK_TYPE_TEXT)
          val tracks = options.drop(1)
          val language = cmd.language
          val pick = if (language == null) tracks.firstOrNull() else tracks.firstOrNull { it.isLanguage(language) }
          when {
            !cmd.on -> { options.first().apply(); "Субтитры выключены" }
            pick != null -> { pick.apply(); "Субтитры: ${pick.label}" }
            language != null && tracks.isNotEmpty() -> "Нет субтитров: ${languageName(language)}"
            else -> "Субтитров нет"
          }
        }
        is VoiceCommand.Audio -> {
          val options = optionsFor(C.TRACK_TYPE_AUDIO)
          val wanted = cmd.name?.let(::audioAlias)
          val pick =
              if (wanted != null) options.firstOrNull { it.label.lowercase().contains(wanted) || wanted.contains(it.label.lowercase()) }
              else options.getOrNull((options.indexOfFirst { it.selected } + 1) % options.size.coerceAtLeast(1))
          when {
            pick != null -> { pick.apply(); "Озвучка: ${pick.label}" }
            cmd.name == "original" -> "Оригинальной озвучки нет"
            wanted != null -> "Нет озвучки «${cmd.name}»"
            else -> "Других озвучек нет"
          }
        }
        is VoiceCommand.Quality -> {
          val options = optionsFor(C.TRACK_TYPE_VIDEO)
          val pick =
              when (val h = cmd.height) {
                null -> options.last()
                Int.MAX_VALUE -> options.first()
                else -> options.drop(1).dropLast(1).minByOrNull { kotlin.math.abs((it.label.removeSuffix("p").toIntOrNull() ?: 0) - h) }
              }
          pick?.let { it.apply(); "Качество: ${it.label}" } ?: "Качество не выбрать"
        }
        VoiceCommand.Back -> seekBy(-10_000, hint = false)
        VoiceCommand.Home -> { onHome(); null }
        is VoiceCommand.Search -> { onSearch(cmd.query, phrase, null); null }
      }

  val handler by rememberUpdatedState { phrase: String ->
    val cmd = VoiceParser.parse(phrase)
    when {
      cmd != null -> perform(cmd, phrase)
      !assistant.enabled -> "Не понял команду"
      else -> {
        val c = current
        val screen = Assistant.playerScreen(series?.title ?: c?.title, c?.seasonNumber ?: 0, c?.episodeNumber ?: 0)
        scope.launch {
          voice.update(
              when (val u = assistant.understand(phrase, screen)) {
                is Understanding.Control -> perform(u.command, phrase)
                is Understanding.Find -> { onSearch(phrase, phrase, u); null }
                is Understanding.Open -> navItemFor(u.section)?.let { onNav(it); null } ?: "Не понял команду"
                is Understanding.Unknown -> "Не понял команду"
                null -> "Не понял: ${assistant.lastError ?: "нет ответа"}"
              })
        }
        VoiceInput.THINKING
      }
    }
  }

  val listening = voice.isListening
  LaunchedEffect(listening) { player.volume = if (listening) 0.15f else 1f }

  DisposableEffect(Unit) {
    voice.overrideHandler = { handler(it) }
    onDispose { voice.overrideHandler = null }
  }

  BackHandler(enabled = autoNextSeconds > 0 || menu != null || controls && isPlaying) {
    if (autoNextSeconds > 0) {
      autoNextCancelled = true
      autoNextSeconds = -1
    } else if (menu != null) {
      menu = null
    } else {
      controls = false
    }
  }

  Box(
      Modifier.fillMaxSize()
          .background(Color.Black)
          .onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (native.keyCode) {
              KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (player.isPlaying) player.pause() else player.play(); showControls(); true }
              KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); true }
              KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); showControls(); true }
              KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(10_000); true }
              KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000); true }
              KeyEvent.KEYCODE_MEDIA_NEXT -> { next()?.let { playEpisode(it, true) }; true }
              else ->
                  if (controls || menu != null) {
                    touched = System.currentTimeMillis()
                    false
                  } else if ((introVisible || creditsVisible) &&
                      native.keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
                    false
                  } else {
                    when (native.keyCode) {
                      KeyEvent.KEYCODE_DPAD_LEFT -> { scrub(false, native.repeatCount); true }
                      KeyEvent.KEYCODE_DPAD_RIGHT -> { scrub(true, native.repeatCount); true }
                      KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (player.isPlaying) player.pause() else player.play()
                        showControls()
                        true
                      }
                      KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { showControls(); true }
                      else -> false
                    }
                  }
            }
          }
          .focusRequester(root)
          .focusable()) {
        val exo = player
        AndroidView(
            factory = {
              PlayerView(it).apply {
                useController = false
                this.player = exo
                keepScreenOn = true
                isFocusable = false
                this.resizeMode = resizeMode
                setShutterBackgroundColor(android.graphics.Color.BLACK)
              }
            },
            update = {
              it.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (loading && error == null) CenterMessage("Загрузка…")

        if (controls && error == null && menu == null) {
          Controls(
              episode = episode,
              series = series,
              isPlaying = isPlaying,
              position = scrubTo ?: position,
              scrubDelta = scrubTo?.let { it - position },
              duration = duration,
              buffered = buffered,
              next = next(),
              audioLabel = selectedLabel(C.TRACK_TYPE_AUDIO),
              textLabel = selectedLabel(C.TRACK_TYPE_TEXT),
              qualityLabel =
                  player.videoFormat?.height?.takeIf { it > 0 }?.let { h ->
                    when (selectedLabel(C.TRACK_TYPE_VIDEO)) {
                      "Максимальное" -> "Макс. ${h}p"
                      null, "Авто (по скорости сети)" -> "Авто · ${h}p"
                      else -> "${h}p"
                    }
                  } ?: selectedLabel(C.TRACK_TYPE_VIDEO),
              aspectLabel = aspectLabel,
              playButton = playButton,
              seekBar = seekBar,
              onBarKey = { e ->
                val key = e.nativeKeyEvent
                if (e.type != KeyEventType.KeyDown) false
                else
                    when (key.keyCode) {
                      KeyEvent.KEYCODE_DPAD_LEFT -> { scrub(false, key.repeatCount); true }
                      KeyEvent.KEYCODE_DPAD_RIGHT -> { scrub(true, key.repeatCount); true }
                      KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (commitScrub()) player.play() else if (player.isPlaying) player.pause() else player.play()
                        touched = System.currentTimeMillis()
                        true
                      }
                      else -> false
                    }
              },
              onPlayPause = { if (player.isPlaying) player.pause() else player.play(); touched = System.currentTimeMillis() },
              onSeek = { seekBy(it); touched = System.currentTimeMillis() },
              onNext = { next()?.let { playEpisode(it, true) } },
              onMenu = { menu = it },
          )
        }

        if ((introVisible || creditsVisible) && error == null) {
          val nextVideo = next()
          val showCountdown = creditsVisible && nextVideo != null && autoNextSeconds > 0
          PillButton(
              when {
                introVisible -> "Пропустить заставку"
                showCountdown -> "Следующая серия (${autoNextSeconds}с)"
                else -> "Следующая серия"
              },
              onClick = {
                if (introVisible) episode?.let { player.seekTo(it.skipIntroTo * 1000) }
                else nextVideo?.let { playEpisode(it, true) }
              },
              icon = if (introVisible) null else RhsIcons.Next,
              height = 34.dp,
              modifier = Modifier.align(Alignment.BottomEnd).padding(end = 60.dp, bottom = if (controls) 150.dp else 50.dp).focusRequester(skipButton),
          )
        }

        seekHint?.let {
          if (!controls) {
            Text(
                it,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier.align(Alignment.Center).clip(CircleShape).background(Rhs.Scrim).padding(horizontal = 18.dp, vertical = 9.dp),
            )
          }
        }

        menu?.let { m ->
          TrackPanel(
              title = m.title,
              options = optionsForMenu(m),
              onPick = {
                it.apply()
                menu = null
              },
              modifier = Modifier.align(Alignment.CenterEnd),
          )
        }

        error?.let { message ->
          Column(
              Modifier.align(Alignment.Center).width(560.dp).clip(RoundedCornerShape(14.dp)).background(Rhs.Scrim).padding(24.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text("Не удалось воспроизвести", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(message, color = Rhs.Soft, fontSize = 12.sp, lineHeight = 17.sp)
            Text(widevineSummary(), color = Rhs.Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
              PillButton("Повторить", onClick = { current?.let { playEpisode(it) } ?: onExit() }, primary = true, modifier = Modifier.focusRequester(playButton))
              PillButton("Назад", onClick = onExit)
            }
          }
          LaunchedEffect(message) { runCatching { playButton.requestFocus() } }
        }
      }
}

@Composable
private fun Controls(
    episode: Video?,
    series: Video?,
    isPlaying: Boolean,
    position: Long,
    scrubDelta: Long?,
    duration: Long,
    buffered: Long,
    next: Video?,
    audioLabel: String?,
    textLabel: String?,
    qualityLabel: String?,
    aspectLabel: String,
    playButton: FocusRequester,
    seekBar: FocusRequester,
    onBarKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onMenu: (TrackMenu) -> Unit,
) {
  Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color(0xD90A0908), Color.Transparent))))
    Box(
        Modifier.align(Alignment.BottomStart)
            .fillMaxWidth()
            .height(220.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEB0A0908)))))
    Column(Modifier.padding(start = 60.dp, top = 32.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(series?.title ?: episode?.title.orEmpty(), fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1)
      if (episode != null && episode.episodeNumber > 0) {
        Text(
            "${episode.seasonNumber} сезон · ${episode.episodeNumber} серия · ${episode.title}",
            color = Rhs.Soft,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Column(Modifier.align(Alignment.BottomStart).padding(start = 60.dp, end = 60.dp, bottom = 34.dp)) {
      ProgressBar(position, buffered, duration, seekBar, below = playButton, onKey = onBarKey)
      Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            if (scrubDelta == null) clock(position)
            else "${clock(position)}   ${if (scrubDelta < 0) "−" else "+"}${clock(kotlin.math.abs(scrubDelta))}",
            color = if (scrubDelta == null) Rhs.Soft else Rhs.Focus,
            fontSize = if (scrubDelta == null) 11.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text("−${clock((duration - position).coerceAtLeast(0))}", color = Rhs.Soft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
      }
      Spacer(Modifier.height(14.dp))
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
          RoundIconButton(RhsIcons.Back10, "Назад на 10 секунд", onClick = { onSeek(-10_000) })
          RoundIconButton(
              if (isPlaying) RhsIcons.Pause else RhsIcons.Play,
              if (isPlaying) "Пауза" else "Играть",
              onClick = onPlayPause,
              size = 44.dp,
              background = Rhs.Text,
              tint = Rhs.Ground,
              modifier = Modifier.focusRequester(playButton),
          )
          RoundIconButton(RhsIcons.Fwd10, "Вперёд на 10 секунд", onClick = { onSeek(10_000) })
          if (next != null) PillButton("Серия ${next.episodeNumber}", onClick = onNext, icon = RhsIcons.Next)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
          PillButton(aspectLabel, onClick = { onMenu(TrackMenu.Aspect) }, height = 32.dp)
          PillButton(audioLabel ?: "Озвучка", onClick = { onMenu(TrackMenu.Audio) }, icon = RhsIcons.Audio, height = 32.dp)
          PillButton(
              textLabel?.takeUnless { it == "Выключены" } ?: "Без субтитров",
              onClick = { onMenu(TrackMenu.Text) },
              icon = RhsIcons.Subtitles,
              height = 32.dp,
          )
          PillButton(qualityLabel ?: "Авто", onClick = { onMenu(TrackMenu.Quality) }, height = 32.dp)
        }
      }
    }
  }
}

@Composable
private fun ProgressBar(
    position: Long,
    buffered: Long,
    duration: Long,
    focus: FocusRequester,
    below: FocusRequester,
    onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean,
) {
  var focused by remember { mutableStateOf(false) }
  val played = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
  val loaded = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
  val track = if (focused) 7.dp else 5.dp
  val thumb = if (focused) 18.dp else 13.dp
  Box(
      Modifier.fillMaxWidth()
          .height(20.dp)
          .focusRequester(focus)
          .focusProperties { down = below }
          .onFocusChanged { focused = it.isFocused }
          .onPreviewKeyEvent(onKey)
          .focusable(),
      contentAlignment = Alignment.CenterStart,
  ) {
    Box(Modifier.fillMaxWidth().height(track).clip(CircleShape).background(Rhs.Track))
    Box(Modifier.fillMaxWidth(loaded).height(track).clip(CircleShape).background(Color(0x59F5EFE8)))
    Box(Modifier.fillMaxWidth(played).height(track).clip(CircleShape).background(Rhs.Focus))
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
      Box(
          Modifier.offset(x = maxWidth * played - thumb / 2)
              .size(thumb)
              .clip(CircleShape)
              .background(Color.White)
              .then(if (focused) Modifier.border(3.dp, Rhs.Focus, CircleShape) else Modifier))
    }
  }
}

@Composable
private fun TrackPanel(title: String, options: List<TrackOption>, onPick: (TrackOption) -> Unit, modifier: Modifier = Modifier) {
  val first = remember { FocusRequester() }
  val focusIndex = options.indexOfFirst { it.selected }.coerceAtLeast(0)
  Column(
      modifier.fillMaxHeight().width(300.dp).background(Color(0xF20F0D0C)).padding(28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(title, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    if (options.isEmpty()) Text("Вариантов нет", color = Rhs.Muted, fontSize = 13.sp)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      options.forEachIndexed { index, option ->
        val focusModifier = if (index == focusIndex) Modifier.focusRequester(first) else Modifier
        Row(
            focusModifier
                .tvFocus(10.dp, zoom = 1.03f)
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (option.selected) Rhs.Raised else Color.Transparent)
                .tvClick { onPick(option) }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(option.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
          if (option.selected) Box(Modifier.size(8.dp).clip(CircleShape).background(Rhs.Focus))
        }
      }
    }
  }
  LaunchedEffect(Unit) {
    withFrameNanos {}
    runCatching { first.requestFocus() }
  }
}

private fun TrackOption.isLanguage(language: String): Boolean {
  fun iso3(code: String) = runCatching { Locale.forLanguageTag(code).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() } ?: code.lowercase()
  this.language?.let { return iso3(it) == iso3(language) }
  val names = listOf(languageName(language), Locale.forLanguageTag(language).getDisplayLanguage(Locale.ENGLISH)).map { it.lowercase() }
  return names.any { it.isNotEmpty() && label.lowercase().startsWith(it.take(4)) }
}

private fun languageName(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag("ru"))

private fun trackName(label: String?, language: String?): String? {
  val code = label?.takeIf { it.length in 2..3 && it.all(Char::isLetter) && it.lowercase() == it } ?: if (label == null) language else null
  if (code == null) return label
  val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag("ru"))
  return if (name.isBlank() || name == code) label ?: code else name.replaceFirstChar(Char::uppercase)
}

@OptIn(UnstableApi::class)
private fun mediaItem(video: Video, token: String? = null): MediaItem {
  val url = video.url ?: video.hls!!
  val path = android.net.Uri.parse(url).path.orEmpty().lowercase()
  return MediaItem.Builder()
      .setUri(url)
      .setMediaId(video.id.toString())
      .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).build())
      .apply {
        when {
          path.endsWith(".mpd") -> setMimeType(MimeTypes.APPLICATION_MPD)
          path.endsWith(".m3u8") -> setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        video.licenseUrl?.let { licUrl ->
          val isClearKey = licUrl.contains("clearkey", ignoreCase = true)
          val drmUuid = if (isClearKey) C.CLEARKEY_UUID else C.WIDEVINE_UUID
          val headers = mutableMapOf<String, String>()
          video.contentId?.let { headers["Content-ID"] = it }
          token?.let { headers["Authorization"] = "Bearer $it" }
          val drmConfig =
              MediaItem.DrmConfiguration.Builder(drmUuid)
                  .setLicenseUri(licUrl)
                  .setMultiSession(true)
                  .apply {
                    if (headers.isNotEmpty()) setLicenseRequestHeaders(headers)
                  }
                  .build()
          setDrmConfiguration(drmConfig)
        }
      }
      .build()
}

@OptIn(UnstableApi::class)
private fun describe(e: PlaybackException): String {
  val causes = generateSequence(e.cause) { it.cause }.take(4).joinToString("\n") { cause ->
    when (cause) {
      is HttpDataSource.InvalidResponseCodeException ->
          "HTTP ${cause.responseCode} от ${cause.dataSpec.uri.host}"
      else -> "${cause.javaClass.simpleName}: ${cause.message.orEmpty().take(160)}"
    }
  }
  return "${e.errorCodeName}\n$causes"
}

private fun audioAlias(name: String): String =
    when {
      name.contains("рхс") || name.contains("ред хед") || name.contains("эрхэс") -> "rhs"
      name == "original" || name.contains("оригинал") -> "en"
      name.contains("русск") -> "рус"
      name.contains("англ") -> "англ"
      else -> name
    }

private const val TAG = "RhsPlayer"
