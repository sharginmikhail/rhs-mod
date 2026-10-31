@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.mshar.rhstv

import androidx.compose.foundation.background
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** A home row: [load] answers from the device copy when `cached`, else from the server. */
private class HomeRow(val key: String, val title: String, val wide: Boolean = false, val load: suspend RhsApi.(Boolean) -> List<Video>?)

/** The original's home, top to bottom (keys are its api/video/main/<key> sections). */
private val HOME_ROWS =
    listOf(
        HomeRow("continue", "Продолжить просмотр", wide = true) { continueWatching(it) },
        HomeRow("carousel", "Подборка RHS") { mainCarousel(it) },
        HomeRow("news", "Новинки") { section("news", it) },
        HomeRow("expected_releases", "Скоро") { section("expected_releases", it) },
        HomeRow("releases_rhs", "Релизы RHS") { section("releases_rhs", it) },
        HomeRow("top_week", "Топ этой недели") { section("top_week", it) },
        HomeRow("recommendations", "Рекомендуем") { recommendations(it) },
        HomeRow("movie", "Фильмы") { section("movie", it) },
        HomeRow("series", "Сериалы") { section("series", it) },
        HomeRow("anime", "Аниме") { section("anime", it) },
        HomeRow("dramy", "Дорамы") { section("dramy", it) },
        HomeRow("marvel", "Marvel") { section("marvel", it) },
    )

/** The genre chips go right after this row, as in the original. */
private const val GENRES_AFTER = "top_week"

/** Survives trips to a card and back, so the home screen does not reload every time. */
class HomeModel {
  var hero by mutableStateOf<Video?>(null)
  val rows = mutableStateMapOf<String, List<Video>>()
  var genres by mutableStateOf<List<Genre>>(emptyList())
  var error by mutableStateOf<String?>(null)
  var loaded = false
  /** Bumped by "Повторить" to load the screen again. */
  var attempt by mutableStateOf(0)
}

@Composable
fun HomeScreen(
    api: RhsApi,
    model: HomeModel,
    onNav: (NavItem) -> Unit,
    onOpen: (Video) -> Unit,
    onPlay: (Video) -> Unit,
    onGenre: (Genre) -> Unit,
    onUnauthorized: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  LaunchedEffect(model.attempt) {
    if (model.loaded) return@LaunchedEffect
    model.error = null
    // The device copy paints at once; the server (slow: seconds per row) then refreshes it.
    HOME_ROWS.forEach { row -> runCatching { api.(row.load)(true) }.getOrNull()?.let { model.rows[row.key] = it } }
    model.rows["continue"]?.let { TvChannels.syncContinueWatching(context, it) }
    runCatching { api.genres(cached = true) }.getOrNull()?.let { model.genres = it }
    // The favorites list tells the hearts of "continue watching" episodes their series' state.
    runCatching { api.favorites(cached = true) }
    model.hero = model.hero ?: firstVideo(model)?.let(api::withFavorite)
    coroutineScope {
      HOME_ROWS.forEach { row ->
        launch {
          runCatching { api.(row.load)(false) }
              .onSuccess { items ->
                items?.let {
                  model.rows[row.key] = it
                  if (row.key == "continue") TvChannels.syncContinueWatching(context, it)
                }
              }
              .onFailure {
                if ((it as? ApiException)?.code == 401) onUnauthorized()
                else if (model.rows.isEmpty()) model.error = errorText(it)
              }
          if (model.hero == null) model.hero = firstVideo(model)?.let(api::withFavorite)
        }
      }
      launch { runCatching { api.genres() }.getOrNull()?.let { model.genres = it } }
    }
    model.loaded = true
  }

  val heroFocus = remember { FocusRequester() }
  LaunchedEffect(model.hero != null) { if (model.hero != null) runCatching { heroFocus.requestFocus() } }
  // The top block follows focus only once it rests on a card, so flicking along a row does not
  // make the top of the screen flicker.
  var focused by remember { mutableStateOf<Video?>(null) }
  LaunchedEffect(focused) {
    val v = focused ?: return@LaunchedEffect
    delay(HERO_DELAY_MS)
    model.hero = api.withFavorite(v)
  }
  // An episode from "continue watching" comes without its series id, and its heart belongs to
  // the series: the episode's brief (quick) names it.
  val seriesOf = remember { mutableMapOf<Long, Long>() }
  LaunchedEffect(model.hero) {
    val hero = model.hero ?: return@LaunchedEffect
    if (hero.type != "episode" || hero.seriesId > 0) return@LaunchedEffect
    val seriesId =
        seriesOf[hero.id] ?: runCatching { api.videoBrief(hero.id).seriesId }.getOrNull()?.takeIf { it > 0 } ?: return@LaunchedEffect
    seriesOf[hero.id] = seriesId
    model.hero?.takeIf { it.id == hero.id }?.let { model.hero = api.withFavorite(it.copy(seriesId = seriesId)) }
  }

  RailScaffold(NavItem.Home, onNav) {
    val hero = model.hero
    Backdrop(hero, Modifier.offset(x = 300.dp).fillMaxWidth().height(HERO_HEIGHT + 50.dp))
    // The hero has a fixed slot and clips to it, so a long title or description can never
    // ride over the rows below, and the rows do not jump as focus changes the hero.
    Column(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxWidth().height(HERO_HEIGHT).clipToBounds()) {
        if (hero != null) {
          Hero(
              hero,
              focus = heroFocus,
              onPlay = { onPlay(hero) },
              onOpen = { onOpen(hero) },
              onFavorite = { favorite ->
                // The heart turns at once; the slow server confirms behind it, and a failure turns it back.
                model.hero = hero.copy(isFavorite = favorite)
                scope.launch {
                  runCatching { api.setFavorite(api.favoriteId(hero), favorite) }.onFailure {
                    model.hero?.takeIf { it.id == hero.id }?.let { model.hero = it.copy(isFavorite = !favorite) }
                  }
                }
              },
              modifier = Modifier.padding(start = ROW_START, top = SAFE_V).width(560.dp),
          )
        } else {
          CenterMessage(model.error ?: "Загрузка…", onRetry = if (model.error != null) ({ model.loaded = false; model.attempt++ }) else null)
        }
      }
      // The row with focus rises to the top of this area with its title, so no half-cut row
      // peeks above it. Only the vertical list gets this rule; rows keep the default.
      val rowSpec = LocalBringIntoViewSpec.current
      val titlePx = with(LocalDensity.current) { ROW_TITLE.toPx() }
      val pivot = remember(titlePx) {
        object : BringIntoViewSpec {
          override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - titlePx
        }
      }
      CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            // Room below the last row, so it too can rise to the top.
            contentPadding = PaddingValues(bottom = 200.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          HOME_ROWS.forEach { row ->
            val items = model.rows[row.key].orEmpty()
            if (items.isNotEmpty()) {
              item(key = row.key) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                  VideoRow(row.title, items, row.wide, onOpen, onPlay, onFocused = { focused = it })
                }
              }
            }
            if (row.key == GENRES_AFTER && model.genres.isNotEmpty()) {
              item(key = "genres") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) { GenreRow(model.genres, onGenre) }
              }
            }
          }
        }
      }
    }
  }
}

private fun firstVideo(model: HomeModel): Video? =
    model.rows["continue"]?.firstOrNull() ?: model.rows["carousel"]?.firstOrNull() ?: model.rows["news"]?.firstOrNull()

@Composable
private fun VideoRow(
    title: String,
    items: List<Video>,
    wide: Boolean,
    onOpen: (Video) -> Unit,
    onPlay: (Video) -> Unit,
    onFocused: (Video) -> Unit,
) {
  HomeRowFrame(title) { first ->
    items(items.size, key = { items[it].id }) { i ->
      val v = items[i]
      val mark = if (i == 0) Modifier.focusRequester(first) else Modifier
      if (wide) WideCard(v, title = v.title, caption = continueCaption(v), onClick = { onPlay(v) }, width = 164.dp, onFocused = { onFocused(v) }, modifier = mark)
      else PosterCard(v, onClick = { onOpen(v) }, width = 80.dp, onFocused = { onFocused(v) }, details = false, modifier = mark)
    }
  }
}

@Composable
private fun GenreRow(genres: List<Genre>, onGenre: (Genre) -> Unit) {
  HomeRowFrame("Жанры") { first ->
    items(genres.size, key = { genres[it].id }) { i ->
      PillButton(genres[i].name, onClick = { onGenre(genres[i]) }, height = 32.dp, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier)
    }
  }
}

/**
 * A titled home row. Coming in from above or below always lands on its first card, and a row
 * that focus leaves winds back to its start, so it is there next time.
 */
@Composable
private fun HomeRowFrame(title: String, content: LazyListScope.(first: FocusRequester) -> Unit) {
  val state = rememberLazyListState()
  val first = remember { FocusRequester() }
  val scope = rememberCoroutineScope()
  Column {
    Text(
        title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = ROW_START, bottom = 6.dp),
    )
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        // Padding on every side, so a focused card's zoom and ring are never cut by the row.
        contentPadding = PaddingValues(start = ROW_START, end = 48.dp, top = ROW_PAD, bottom = ROW_PAD),
        modifier =
            Modifier.onFocusChanged { if (!it.hasFocus && state.firstVisibleItemIndex > 0) scope.launch { state.animateScrollToItem(0) } }
                .focusProperties { enter = { first } }
                .focusGroup(),
    ) {
      content(first)
    }
  }
}

@Composable
fun Backdrop(video: Video?, modifier: Modifier = Modifier) {
  Box(modifier) {
    if (video != null) Artwork(video.previewUrl, video.title, Modifier.fillMaxSize(), showTitle = false, fadeMs = 350)
    Box(
        Modifier.fillMaxHeight()
            .width(380.dp)
            .background(Brush.horizontalGradient(listOf(Rhs.Ground, Rhs.Ground.copy(alpha = 0.85f), Rhs.Ground.copy(alpha = 0f)))))
    Box(
        Modifier.align(Alignment.BottomStart)
            .fillMaxWidth()
            .height(110.dp)
            .background(Brush.verticalGradient(listOf(Rhs.Ground.copy(alpha = 0f), Rhs.Ground))))
  }
}

@Composable
private fun Hero(
    video: Video,
    focus: FocusRequester,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    onFavorite: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
  // One line of everything, one size: the block keeps its exact height whatever is focused.
  Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      video.kindLabel?.let { Chip(it, background = Rhs.Accent) }
      Chip("Озвучка RHS")
    }
    Text(
        video.title,
        fontFamily = Unbounded,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    MetaLine(video)
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.padding(top = 2.dp)) {
      PillButton(playLabel(video), onPlay, icon = RhsIcons.Play, primary = true, modifier = Modifier.focusRequester(focus))
      PillButton("Подробнее", onOpen)
      RoundIconButton(
          if (video.isFavorite) RhsIcons.HeartFilled else RhsIcons.Heart,
          if (video.isFavorite) "Убрать из избранного" else "В избранное",
          onClick = { onFavorite(!video.isFavorite) },
          tint = if (video.isFavorite) Rhs.Favorite else Rhs.Text,
      )
    }
  }
}

@Composable
fun MetaLine(video: Video) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
    val parts =
        listOfNotNull(
            video.year.takeIf { it > 0 }?.toString(),
            video.genres.take(2).joinToString(", ").ifEmpty { null },
            video.seasons.size.takeIf { it > 0 }?.let { seasonsLabel(it) },
        )
    Text(parts.joinToString("  ·  "), color = Rhs.Soft, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    video.ratingKp?.let { Chip("КП $it") }
    video.ratingImdb?.let { Chip("IMDb $it") }
  }
}

fun playLabel(video: Video): String =
    when {
      video.episodeNumber > 0 -> "Смотреть · С${video.seasonNumber} Э${video.episodeNumber}"
      video.lastPositionSec > 0 && !video.isWatched -> "Продолжить"
      else -> "Смотреть"
    }

private fun continueCaption(v: Video): String {
  val left = (v.durationSec - v.lastPositionSec).coerceAtLeast(0) / 60
  val where = if (v.episodeNumber > 0) "С${v.seasonNumber} Э${v.episodeNumber}" else v.kindLabel.orEmpty()
  val rest = if (v.durationSec > 0) (if (left > 0) "осталось $left мин" else "досмотрено") else ""
  return listOf(where, rest).filter { it.isNotEmpty() }.joinToString(" · ")
}

fun seasonsLabel(n: Int): String =
    "$n " +
        when {
          n % 10 == 1 && n % 100 != 11 -> "сезон"
          n % 10 in 2..4 && n % 100 !in 12..14 -> "сезона"
          else -> "сезонов"
        }

/** A third of the screen: the rest shows two full rows. */
private val HERO_HEIGHT = 180.dp

private const val HERO_DELAY_MS = 250L

/** Left edge of content right after the rail; the padding sits inside each row so focused cards are not clipped. */
val ROW_START = 6.dp

/** Room around a row's cards for the focus zoom and ring. */
val ROW_PAD = 7.dp

/** Row title plus the row's top padding: what stays visible above a focused card. */
private val ROW_TITLE = 31.dp
