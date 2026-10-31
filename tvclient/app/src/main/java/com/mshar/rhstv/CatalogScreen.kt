package com.mshar.rhstv

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** One filtered list of the catalog, kept while the app runs (keyed by type and genre). */
class CatalogModel {
  var items by mutableStateOf<List<Video>?>(null)
  var page = 0
  var hasMore by mutableStateOf(true)
  var loading by mutableStateOf(false)
  var error by mutableStateOf<String?>(null)
  /** Bumped by "Повторить" to load page 1 again. */
  var attempt by mutableStateOf(0)
}

/**
 * Каталог (genre tiles, then a genre's titles), Фильмы, Сериалы: a poster grid that pages in
 * 60 at a time as focus nears the end, like the original's catalog, and says so at the bottom
 * while the next page loads (8-10 s on RHS's side).
 */
@Composable
fun CatalogScreen(
    api: RhsApi,
    item: NavItem,
    genreId: Long?,
    models: MutableMap<String, CatalogModel>,
    onNav: (NavItem) -> Unit,
    onGenre: (Genre) -> Unit,
    onOpen: (Video) -> Unit,
    onUnauthorized: () -> Unit,
) {
  if (item == NavItem.Catalog && genreId == null) {
    GenreTiles(api, onNav, onGenre)
    return
  }
  val type =
      when (item) {
        NavItem.Movies -> "movie"
        NavItem.Series -> "series"
        else -> null
      }
  val model = models.getOrPut("$type/$genreId") { CatalogModel() }
  var genreName by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()

  fun loadMore() {
    if (model.loading || !model.hasMore) return
    scope.launch {
      model.loading = true
      model.error = null
      runCatching { api.catalogPage(type, genreId, model.page + 1) }
          .onSuccess { page ->
            if (page != null) {
              model.items = (model.items.orEmpty() + page.items).distinctBy { it.id }
              model.page++
              model.hasMore = page.hasMore && page.items.isNotEmpty()
            }
          }
          .onFailure { if ((it as? ApiException)?.code == 401) onUnauthorized() else model.error = errorText(it) }
      model.loading = false
    }
  }

  LaunchedEffect(type, genreId, model.attempt) {
    if (genreId != null) {
      genreName = runCatching { api.genres(cached = true) ?: api.genres() }.getOrNull()?.firstOrNull { it.id == genreId }?.name
    }
    if (model.items == null) {
      // The device copy of page 1 shows at once; the server's fresh page 1 (8-10 s on RHS's
      // side) replaces it. With no copy yet, Фильмы/Сериалы borrow the home row (0.4 s).
      api.catalogPage(type, genreId, 1, cached = true)?.let { model.items = it.items }
      if (model.items == null && type != null && genreId == null) {
        runCatching { api.section(type) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { model.items = it }
      }
      model.page = 0
      model.hasMore = true
      model.loading = true
      model.error = null
      runCatching { api.catalogPage(type, genreId, 1) }
          .onSuccess { page ->
            page?.let {
              model.items = it.items
              model.page = 1
              model.hasMore = it.hasMore && it.items.isNotEmpty()
            }
          }
          .onFailure { if ((it as? ApiException)?.code == 401) onUnauthorized() else model.error = errorText(it) }
      model.loading = false
    }
  }

  RailScaffold(item, onNav) {
    Column(Modifier.fillMaxSize().padding(top = 32.dp)) {
      Text(
          genreName ?: item.label,
          fontFamily = Unbounded,
          fontWeight = FontWeight.Bold,
          fontSize = 26.sp,
          modifier = Modifier.padding(start = ROW_START, bottom = 6.dp),
      )
      val items = model.items
      when {
        items == null || (items.isEmpty() && !model.loading) -> {
          val retry: () -> Unit = { model.items = null; model.attempt++ }
          when {
            model.error != null -> CenterMessage(model.error!!, onRetry = retry)
            items == null -> CenterMessage("Загружаю каталог… Сервер RHS отдаёт его около 10 секунд, дальше откроется сразу.")
            else -> CenterMessage("Здесь пока пусто", onRetry = retry)
          }
        }
        else ->
            PosterGrid(items, onOpen, onNearEnd = ::loadMore) {
              PagingFooter(model, items.size, onRetry = ::loadMore)
            }
      }
    }
  }
}

/** The bottom of a paged grid: loading, a retry after a failure, or the end of the list. */
@Composable
private fun PagingFooter(model: CatalogModel, count: Int, onRetry: () -> Unit) {
  Row(
      Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
      horizontalArrangement = Arrangement.Center,
      verticalAlignment = Alignment.CenterVertically,
  ) {
    when {
      model.loading -> {
        CircularProgressIndicator(Modifier.size(18.dp), color = Rhs.Focus, strokeWidth = 2.dp)
        Text(
            "  Загружаю ещё… (показано $count, сервер отдаёт по 60 около 10 секунд)",
            color = Rhs.Muted,
            fontSize = 12.sp,
        )
      }
      model.error != null ->
          PillButton("Не удалось загрузить продолжение — повторить", onClick = onRetry, height = 32.dp)
      !model.hasMore -> Text("Это всё: $count", color = Rhs.Muted, fontSize = 12.sp)
    }
  }
}

/** Каталог's first screen: every genre as a big tile with its posters, as the original's genre buttons. */
@Composable
private fun GenreTiles(api: RhsApi, onNav: (NavItem) -> Unit, onGenre: (Genre) -> Unit) {
  var genres by remember { mutableStateOf<List<Genre>?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  var attempt by remember { mutableStateOf(0) }
  LaunchedEffect(attempt) {
    error = null
    runCatching { api.genres(cached = true) }.getOrNull()?.let { genres = it }
    runCatching { api.genres() }.onSuccess { fresh -> fresh?.let { genres = it } }.onFailure { if (genres == null) error = errorText(it) }
  }
  val first = remember { FocusRequester() }
  RailScaffold(NavItem.Catalog, onNav) {
    Column(Modifier.fillMaxSize().padding(top = 32.dp)) {
      Text("Каталог", fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.padding(start = ROW_START))
      Text("Выберите жанр", color = Rhs.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = ROW_START, top = 4.dp))
      val list = genres
      if (list == null) {
        CenterMessage(error ?: "Загрузка…", onRetry = if (error != null) ({ attempt++ }) else null)
      } else {
        LaunchedEffect(list.firstOrNull()?.id) { runCatching { first.requestFocus() } }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = ROW_START, end = 48.dp, top = 14.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          itemsIndexed(list, key = { _, g -> g.id }) { index, g ->
            GenreTile(g, onClick = { onGenre(g) }, modifier = if (index == 0) Modifier.focusRequester(first) else Modifier)
          }
        }
      }
    }
  }
}

@Composable
private fun GenreTile(genre: Genre, onClick: () -> Unit, modifier: Modifier = Modifier) {
  Box(
      modifier.tvFocus(12.dp, zoom = 1.05f).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).tvClick(onClick),
  ) {
    // Up to three of the genre's posters side by side, darkened so the name reads on top.
    Row(Modifier.fillMaxSize()) {
      val posters = genre.previews.take(3)
      if (posters.isEmpty()) Artwork(null, genre.name, Modifier.fillMaxSize(), showTitle = false)
      posters.forEach { url -> Artwork(url, genre.name, Modifier.weight(1f).fillMaxHeight(), showTitle = false) }
    }
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0x330F0D0C), Color(0xE60F0D0C)))))
    Text(
        genre.name,
        fontFamily = Unbounded,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
    )
  }
}

/** Рекомендации and Избранное: one list from the server, shown from the device copy first. */
@Composable
fun ListScreen(
    api: RhsApi,
    item: NavItem,
    subtitle: String?,
    load: suspend RhsApi.(cached: Boolean) -> List<Video>?,
    onNav: (NavItem) -> Unit,
    onOpen: (Video) -> Unit,
    onUnauthorized: () -> Unit,
) {
  var items by remember { mutableStateOf<List<Video>?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  var attempt by remember { mutableStateOf(0) }
  LaunchedEffect(item, attempt) {
    error = null
    runCatching { api.load(true) }.getOrNull()?.let { items = it }
    runCatching { api.load(false) }
        .onSuccess { fresh -> fresh?.let { items = it } }
        .onFailure { if ((it as? ApiException)?.code == 401) onUnauthorized() else if (items == null) error = errorText(it) }
  }
  RailScaffold(item, onNav) {
    Column(Modifier.fillMaxSize().padding(top = 32.dp)) {
      Text(item.label, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.padding(start = ROW_START))
      subtitle?.let { Text(it, color = Rhs.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = ROW_START, top = 4.dp)) }
      Spacer(Modifier.height(8.dp))
      val list = items
      when {
        list == null -> CenterMessage(error ?: "Загрузка…", onRetry = if (error != null) ({ attempt++ }) else null)
        list.isEmpty() ->
            CenterMessage(if (item == NavItem.Favorites) "В избранном пока пусто" else "Пока ничего нет", onRetry = { attempt++ })
        else -> PosterGrid(list, onOpen, focusFirst = true)
      }
    }
  }
}

/**
 * Poster grid with room around every card for the focus zoom and ring. [onNearEnd] fires
 * when cards close to the end come into view, to page in more.
 */
@Composable
fun PosterGrid(
    items: List<Video>,
    onOpen: (Video) -> Unit,
    modifier: Modifier = Modifier,
    focusFirst: Boolean = true,
    onNearEnd: (() -> Unit)? = null,
    /** Section headers, each shown above the item at its index (or at the end). */
    headers: Map<Int, String> = emptyMap(),
    footer: (@Composable () -> Unit)? = null,
) {
  val first = remember { FocusRequester() }
  if (focusFirst) LaunchedEffect(items.firstOrNull()?.id) { runCatching { first.requestFocus() } }
  LazyVerticalGrid(
      columns = GridCells.Adaptive(118.dp),
      modifier = modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = ROW_START, end = 48.dp, top = ROW_PAD, bottom = 60.dp),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    val cuts = (headers.keys.filter { it in 0..items.size } + items.size).distinct().sorted()
    var start = 0
    for (cut in cuts) {
      val from = start
      if (cut > from) {
        itemsIndexed(items.subList(from, cut), key = { _, v -> v.id }) { i, v ->
          val index = from + i
          if (onNearEnd != null && index >= items.size - 12) LaunchedEffect(items.size) { onNearEnd() }
          PosterCard(
              v,
              onClick = { onOpen(v) },
              width = 118.dp,
              modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
          )
        }
      }
      headers[cut]?.let { title ->
        item(key = "header-$cut", span = { GridItemSpan(maxLineSpan) }) {
          Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Rhs.Soft, modifier = Modifier.padding(top = 6.dp))
        }
      }
      start = cut
    }
    if (footer != null) item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { footer() }
  }
}
