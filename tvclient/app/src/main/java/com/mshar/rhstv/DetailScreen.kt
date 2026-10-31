package com.mshar.rhstv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    api: RhsApi,
    id: Long,
    onPlay: (series: Video, episode: Video?, fromStart: Boolean) -> Unit,
    onUnauthorized: () -> Unit,
    onSearch: (String) -> Unit = {},
) {
  var video by remember { mutableStateOf<Video?>(null) }
  var complete by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var season by remember { mutableIntStateOf(0) }
  val scope = rememberCoroutineScope()
  val primary = remember { FocusRequester() }

  var attempt by remember { mutableIntStateOf(0) }
  // The brief answer paints the card at once; seasons and episodes follow (slow for big shows).
  LaunchedEffect(id, attempt) {
    error = null
    runCatching { api.videoBrief(id) }
        .onSuccess { if (video == null) video = it }
        .onFailure { if ((it as? ApiException)?.code == 401) return@LaunchedEffect onUnauthorized() }
    runCatching { api.video(id) }
        .onSuccess {
          video = it
          complete = true
          season = it.episodeToResume()?.seasonNumber ?: it.seasons.firstOrNull() ?: 0
        }
        .onFailure {
          if ((it as? ApiException)?.code == 401) onUnauthorized()
          else if (video == null) error = errorText(it) else complete = true
        }
  }
  val v = video
  if (v == null) {
    CenterMessage(error ?: "Загрузка…", Modifier.background(Rhs.Ground), onRetry = if (error != null) ({ attempt++ }) else null)
    return
  }
  LaunchedEffect(v.id) { runCatching { primary.requestFocus() } }

  val resume = v.episodeToResume()
  Box(Modifier.fillMaxSize().background(Rhs.Ground)) {
    Backdrop(v, Modifier.offset(x = 360.dp).fillMaxWidth().height(320.dp))
    // No scrolling: the header is pinned at the top and the episodes at the bottom, sized so
    // they always fit (a series gets a two-line description). A scrolling card slid its title
    // off the top when focus went down to the episodes.
    Column(Modifier.fillMaxSize().padding(top = 36.dp, bottom = SAFE_V)) {
      Column(Modifier.padding(start = 60.dp).width(470.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        val long = v.title.length > 16
        Text(
            v.title,
            fontFamily = Unbounded,
            fontWeight = FontWeight.Bold,
            fontSize = if (long) 28.sp else 38.sp,
            lineHeight = if (long) 32.sp else 42.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        MetaLine(v)
        v.description?.takeIf { it.isNotBlank() }?.let {
          Text(
              it,
              color = Rhs.Soft,
              fontSize = 13.sp,
              lineHeight = 19.sp,
              maxLines = if (v.isSeries) 2 else 4,
              overflow = TextOverflow.Ellipsis,
          )
        }
        if (v.actors.isNotEmpty()) {
          Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text("В ролях:", color = Rhs.Muted, fontSize = 11.sp)
            v.actors.take(3).forEach { actor ->
              Box(
                  Modifier.tvFocus(8.dp, zoom = 1.03f)
                      .clip(RoundedCornerShape(6.dp))
                      .background(Rhs.Glass)
                      .tvClick { onSearch(actor) }
                      .padding(horizontal = 6.dp, vertical = 2.dp),
              ) {
                Text(actor, color = Rhs.Text, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
              }
            }
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.padding(top = 4.dp)) {
          val started = resume != null && resume.lastPositionSec > 0 && !resume.isWatched
          val label =
              when {
                v.isSeries && !complete -> "Смотреть"
                resume == null ->
                    if (v.lastPositionSec > 0 && !v.isWatched) "Продолжить · ${clock(v.lastPositionSec * 1000)}" else "Смотреть"
                started -> "Продолжить · С${resume.seasonNumber} Э${resume.episodeNumber} · ${clock(resume.lastPositionSec * 1000)}"
                else -> "Смотреть · С${resume.seasonNumber} Э${resume.episodeNumber}"
              }
          PillButton(
              label,
              onClick = { onPlay(v, resume, false) },
              icon = RhsIcons.Play,
              primary = true,
              height = 38.dp,
              modifier = Modifier.focusRequester(primary),
          )
          if (started || (resume == null && v.lastPositionSec > 0 && !v.isWatched)) {
            PillButton(if (resume != null) "С начала серии" else "С начала", onClick = { onPlay(v, resume, true) }, height = 38.dp)
          }
          PillButton(
              if (v.isFavorite) "В избранном" else "В избранное",
              icon = if (v.isFavorite) RhsIcons.HeartFilled else RhsIcons.Heart,
              iconTint = if (v.isFavorite) Rhs.Favorite else Color.White,
              height = 38.dp,
              onClick = {
                // The heart turns at once; the slow server confirms behind it, and a failure turns it back.
                val favorite = !v.isFavorite
                video = v.copy(isFavorite = favorite)
                scope.launch {
                  runCatching { api.setFavorite(api.favoriteId(v), favorite) }.onFailure {
                    video = video?.copy(isFavorite = !favorite)
                  }
                }
              },
          )
        }
      }

      Spacer(Modifier.weight(1f))
      if (v.isSeries && !complete) {
        Text("Загружаю серии…", color = Rhs.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 60.dp))
      }
      if (v.episodes.isNotEmpty()) {
        Row(
            Modifier.padding(start = 60.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          v.seasons.forEach { s -> SeasonTab("$s сезон", selected = s == season, onClick = { season = s }) }
          val count = v.episodes.count { it.seasonNumber == season }
          Text("$count ${episodesWord(count)}", color = Rhs.Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 9.dp))
        }
        val episodes = v.episodes.filter { it.seasonNumber == season }
        val listState = rememberLazyListState(episodes.indexOfFirst { it.id == resume?.id }.coerceAtLeast(0))
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(start = 60.dp, end = 60.dp, top = ROW_PAD, bottom = ROW_PAD),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          items(episodes, key = { it.id }) { e ->
            // The server often names every episode after the show; then the number says more.
            val generic = e.title == v.title || e.title.startsWith(v.title)
            val caption =
                listOfNotNull(
                        e.durationSec.takeIf { it > 0 }?.let { "${it / 60} мин" },
                        when {
                          e.isWatched -> "просмотрено"
                          e.id == resume?.id && e.lastPositionSec > 0 -> "смотрите сейчас"
                          else -> null
                        },
                    )
                    .joinToString(" · ")
            WideCard(
                e,
                title = if (generic) "Серия ${e.episodeNumber}" else e.title,
                caption = caption,
                badge = if (generic) null else "Серия ${e.episodeNumber}",
                width = 180.dp,
                onClick = { onPlay(v, e, false) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SeasonTab(text: String, selected: Boolean, onClick: () -> Unit) {
  Box(
      Modifier.tvFocus(14.dp, zoom = 1.04f)
          .height(28.dp)
          .background(if (selected) Rhs.Text else Color.Transparent, CircleShape)
          .tvClick(onClick)
          .padding(horizontal = 14.dp),
      contentAlignment = Alignment.Center,
  ) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) Rhs.Ground else Rhs.Muted)
  }
}

private fun episodesWord(n: Int): String =
    when {
      n % 10 == 1 && n % 100 != 11 -> "серия"
      n % 10 in 2..4 && n % 100 !in 12..14 -> "серии"
      else -> "серий"
    }

/** 83 000 ms -> "1:23", 3 723 000 ms -> "1:02:03". */
fun clock(ms: Long): String {
  val total = (ms / 1000).coerceAtLeast(0)
  val h = total / 3600
  val m = total % 3600 / 60
  val s = total % 60
  return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
