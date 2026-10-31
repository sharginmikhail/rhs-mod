package com.mshar.rhstv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** How far Gemini got with the current search. */
sealed interface SmartState {
  data object Off : SmartState

  data object Thinking : SmartState

  data class Understood(val find: Understanding.Find) : SmartState

  data class Failed(val reason: String) : SmartState
}

class SearchModel {
  var query by mutableStateOf("")
  /** Bumped to run the search now (keyboard action, voice) instead of after the typing pause. */
  var trigger by mutableStateOf(0)
  /**
   * The phrase for Gemini with the next trigger: one spoken, or typed and confirmed with the
   * keyboard's search key. Typing alone never reaches Gemini (15 requests a minute).
   */
  var phrase: String? = null
  /** Gemini's answer already made elsewhere (in the player) for the next trigger. */
  var preset: Understanding.Find? = null
  var results by mutableStateOf<List<Video>?>(null)
  var searchedFor by mutableStateOf("")
  var popular by mutableStateOf<List<String>>(emptyList())
  var error by mutableStateOf<String?>(null)
  var busy by mutableStateOf(false)
  var smart by mutableStateOf<SmartState>(SmartState.Off)
  /** How many results fit the phrase itself (the rest only share its genres); -1: not counted. */
  var matched by mutableStateOf(-1)
  /** Index in [results] where the genre titles start, and their header. */
  var restHeader by mutableStateOf<Pair<Int, String>?>(null)

  fun submit(text: String, spoken: String? = null, understood: Understanding.Find? = null) {
    query = text
    phrase = spoken
    preset = understood
    trigger++
  }
}

@Composable
fun SearchScreen(
    api: RhsApi,
    model: SearchModel,
    voice: VoiceInput,
    assistant: Assistant,
    onNav: (NavItem) -> Unit,
    onOpen: (Video) -> Unit,
) {
  LaunchedEffect(Unit) {
    if (model.popular.isEmpty()) model.popular = runCatching { api.popularSearches() }.getOrDefault(emptyList())
  }
  // Live search: a pause in typing runs it; Enter on the keyboard or a voice phrase runs it at once
  // and also asks Gemini what the phrase means.
  val handledTrigger = androidx.compose.runtime.remember { intArrayOf(model.trigger) }
  LaunchedEffect(model.query, model.trigger) {
    val q = model.query.trim()
    val immediate = model.trigger != handledTrigger[0]
    handledTrigger[0] = model.trigger
    val preset = model.preset.also { model.preset = null }
    val phrase = model.phrase.also { model.phrase = null }
    val smart = preset != null || (phrase != null && assistant.enabled)
    if (q.length < 2 || (q == model.searchedFor && !smart)) return@LaunchedEffect
    if (!immediate) delay(600)
    model.busy = true
    model.smart = if (smart) SmartState.Thinking else SmartState.Off
    model.matched = -1
    model.restHeader = null
    coroutineScope {
      val understanding = if (smart) async { preset ?: assistant.understand(phrase ?: q) } else null
      // A spoken phrase ("что-нибудь похожее на …") goes to the server without its filler words.
      val server = runCatching { api.search(if (smart) VoiceParser.searchQuery(q).ifBlank { q } else q) }
      model.results = server.getOrNull()
      model.error = server.exceptionOrNull()?.let(::errorText)
      model.searchedFor = q
      val understood = understanding?.await()
      if (understood is Understanding.Open) navItemFor(understood.section)?.let { onNav(it); return@coroutineScope }
      if (understood is Understanding.Find) {
        model.smart = SmartState.Understood(understood)
        smartSearch(api, assistant, model, understood, phrase ?: q, q, server.getOrDefault(emptyList()))
        return@coroutineScope
      }
      // A failure is told (no network, out of quota); a phrase Gemini found nothing to look for in is not.
      if (smart) model.smart = if (understood == null) SmartState.Failed(assistant.lastError ?: "нет ответа") else SmartState.Off
      // Without Gemini: the server matches whole phrases poorly ("сериал про драконов" finds 1,
      // "дракон" finds 4) and knows nothing of genres. So: the phrase, then each word's stem,
      // then any genre named.
      val words = SearchIndex.stems(q).filter { it.length >= 3 && it !in SearchIndex.STOP }
      val byStem = words.flatMap { w -> runCatching { api.search(w) }.getOrDefault(emptyList()) }
      val genres = runCatching { api.genres() }.getOrNull().orEmpty()
      val genre = genres.firstOrNull { g -> SearchIndex.stems(g.name).any { s -> words.any { it.startsWith(s) || s.startsWith(it) } } }
      val byGenre = genre?.let { runCatching { api.byGenre(it.id) }.getOrDefault(emptyList()) }.orEmpty()
      val all = (server.getOrDefault(emptyList()) + byStem + byGenre).distinctBy { it.id }
      if (server.isSuccess || all.isNotEmpty()) {
        model.results = all
        model.error = null
      }
    }
    model.busy = false
  }

  val field = androidx.compose.runtime.remember { FocusRequester() }
  LaunchedEffect(Unit) { runCatching { field.requestFocus() } }

  RailScaffold(NavItem.Search, onNav) {
    // Header items carry the side padding themselves: the result grid pads its own edges.
    Column(Modifier.fillMaxSize().padding(top = 36.dp)) {
      Row(
          Modifier.padding(horizontal = ROW_START),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        val listening = voice.isListening
        RoundIconButton(
            RhsIcons.Mic,
            "Сказать голосом",
            onClick = { if (listening) voice.finish() else voice.start() },
            size = 46.dp,
            background = if (listening) Rhs.Accent else Rhs.Raised,
            tint = Color.White,
        )
        TvTextField(
            value = model.query,
            onValueChange = { model.query = it },
            placeholder = "Название, жанр или актёр",
            imeAction = ImeAction.Search,
            onImeAction = { model.submit(model.query, spoken = model.query) },
            height = 46.dp,
            fontSize = 18,
            leading = { Icon(RhsIcons.Search, null, Modifier.size(18.dp), tint = Rhs.Muted) },
            trailing = {
              if (listening) Text("СЛУШАЮ…", color = Rhs.Focus, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            },
            modifier = Modifier.weight(1f).focusRequester(field),
        )
      }
      Text(
          if (assistant.enabled) "Подержите ОК, дождитесь «Говорите…» и скажите, что хотите: «комедию на вечер», «похожее на Игру престолов»."
          else "Подержите ОК на пульте, дождитесь «Говорите…» и скажите: «найди комедии», «сериал про драконов».",
          color = Rhs.Muted,
          fontSize = 11.sp,
          modifier = Modifier.padding(start = ROW_START + 10.dp, top = 10.dp, bottom = 12.dp),
      )
      if (model.popular.isNotEmpty()) {
        Row(Modifier.padding(start = ROW_START), verticalAlignment = Alignment.CenterVertically) {
          Text("Популярное:", color = Rhs.Muted, fontSize = 11.sp, modifier = Modifier.padding(end = 10.dp))
          LazyRow(
              horizontalArrangement = Arrangement.spacedBy(7.dp),
              contentPadding = PaddingValues(end = 40.dp, top = ROW_PAD, bottom = ROW_PAD),
          ) {
            items(model.popular) { q -> PillButton(q, onClick = { model.submit(q) }, height = 27.dp) }
          }
        }
      }
      val results = model.results
      val smart = model.smart
      val understood = (smart as? SmartState.Understood)?.find
      // The main line, then in grey how Gemini understood the phrase (or why it could not).
      val (heading, detail) =
          when {
            smart is SmartState.Thinking -> "Подбираю по смыслу…" to null
            understood != null && model.busy ->
                (if (model.matched > 0) "Подобрал ${model.matched}…" else "Подбираю…") to understood.summary
            model.busy -> "Ищу «${model.query.trim()}»…" to null
            model.error != null -> model.error!! to null
            results == null -> "" to null
            understood != null && understood.exact && results.isEmpty() ->
                "«${understood.titles.firstOrNull()?.title ?: understood.query}» в каталоге RHS нет" to null
            results.isEmpty() -> "По запросу «${model.searchedFor}» ничего не нашлось" to (smart as? SmartState.Failed)?.reason
            understood != null && model.matched == 0 -> "Под описание в RHS ничего нет" to understood.summary
            understood != null ->
                (if (understood.exact) "Нашлось ${results.size}" else "Подобрал ${model.matched.takeIf { it >= 0 } ?: results.size}") to
                    understood.summary
            smart is SmartState.Failed -> "Нашлось ${results.size}" to "без подбора по смыслу: ${smart.reason}"
            else -> "Нашлось ${results.size}" to null
          }
      if (heading.isNotEmpty()) {
        Row(Modifier.padding(start = ROW_START, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
          Text(heading, fontSize = 15.sp, fontWeight = FontWeight.Bold)
          if (detail != null) Text("  ·  $detail", fontSize = 13.sp, color = Rhs.Muted, maxLines = 1)
        }
      }
      // No focus jump into the results: it would close the keyboard mid-typing.
      if (!results.isNullOrEmpty()) {
        PosterGrid(
            results, onOpen, Modifier.fillMaxWidth(), focusFirst = false,
            headers = model.restHeader?.let { mapOf(it) }.orEmpty(),
        )
      }
    }
  }
}

/**
 * Results for an understood phrase, shown as they arrive. First what fits the phrase: the
 * suggested titles RHS has (in Gemini's order), the titles Gemini picks from the genre pages,
 * RHS's own search for the corrected query. Then, under a header, the rest of those genre pages.
 * The quick results stay on screen until something better comes.
 */
private suspend fun smartSearch(
    api: RhsApi,
    assistant: Assistant,
    model: SearchModel,
    find: Understanding.Find,
    phrase: String,
    q: String,
    quick: List<Video>,
) = coroutineScope {
  val hits = arrayOfNulls<Video>(find.titles.size)
  var byQuery = if (Smart.normalize(find.query) == Smart.normalize(q)) quick else emptyList()
  var pool = emptyList<Video>()
  var picks = emptyList<Video>()
  val names = api.genres(cached = true).orEmpty().associate { it.id to it.name }
  fun publish() {
    val main = (hits.filterNotNull() + picks + byQuery).distinctBy { it.id }
    val shown = main.mapTo(HashSet()) { it.id }
    val rest = pool.filter { it.id !in shown }.take(60)
    if (main.isEmpty() && rest.isEmpty()) return
    model.results = main + rest
    model.matched = main.size
    model.restHeader = if (rest.isNotEmpty()) main.size to Smart.restTitle(find, names) else null
    model.error = null
  }
  // RHS has no "several titles" search: one request per title, a few at a time.
  val gate = Semaphore(4)
  suspend fun search(text: String) = gate.withPermit { runCatching { api.search(text) }.getOrDefault(emptyList()) }
  val lookups =
      find.titles.mapIndexed { i, candidate ->
        launch {
          hits[i] =
              Smart.match(candidate, search(candidate.title))
                  // RHS may spell the Russian name otherwise ("Тенцинг", not "Тензинг"): its
                  // search finds titles by their original names too.
                  ?: candidate.original?.let { Smart.matchByOriginal(candidate, search(it), lenient = find.exact) }
          publish()
        }
      }
  val queryLookup =
      if (byQuery.isEmpty()) launch {
        byQuery = search(find.query)
        publish()
      } else null
  // A named title still not found: look for the start of its main word ("тен" for
  // "Тензинг") and take a name that sounds the same.
  if (find.exact) launch {
    (lookups + listOfNotNull(queryLookup)).joinAll()
    if (hits.any { it != null } || byQuery.isNotEmpty()) return@launch
    val names = find.titles.map { it.title } + find.query + q
    val stems = names.mapNotNull(Smart::stemOf).distinct().take(2)
    val found = stems.flatMap { search(it) }
    byQuery = found.filter { v -> names.any { Smart.similar(it, v.title) } }.distinctBy { it.id }
    publish()
  }
  if (!find.exact) launch {
    pool = Smart.pool(find, poolPages(api, find), names, limit = 120)
    publish()
    val ids = assistant.pick(phrase, find, pool) ?: return@launch
    val byId = pool.associateBy { it.id }
    picks = ids.mapNotNull { byId[it] }
    publish()
  }
}

/** First pages of the asked genres (or of the asked kind), from the device copy when there is one. */
private suspend fun poolPages(api: RhsApi, find: Understanding.Find): List<Video> = coroutineScope {
  suspend fun page(type: String?, genre: Long?) =
      api.catalogPage(type, genre, 1, cached = true) ?: runCatching { api.catalogPage(type, genre, 1) }.getOrNull()
  val pages =
      when {
        find.genres.isNotEmpty() -> find.genres.map { g -> async { page(null, g) } }
        find.kind != null -> listOf(async { page(find.kind, null) })
        else -> emptyList()
      }
  pages.awaitAll().flatMap { it?.items.orEmpty() }
}
