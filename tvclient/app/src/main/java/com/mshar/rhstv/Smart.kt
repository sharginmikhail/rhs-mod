package com.mshar.rhstv

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min

/** What the phrase interpreter (Gemini) made of a phrase the rules did not understand. */
sealed interface Understanding {
  /** A few Russian words on how the phrase was understood, for the screen. */
  val summary: String

  /**
   * Something to watch. [titles]: real films and series that fit the description, to look up
   * in RHS's catalog; [exact]: the viewer named one title. [kind], [genres], the years and
   * [minRating] filter the genre pages that fill the results after the titles.
   */
  data class Find(
      override val summary: String,
      val query: String,
      val exact: Boolean,
      val titles: List<Candidate>,
      val kind: String?,
      val genres: List<Long>,
      val yearFrom: Int?,
      val yearTo: Int?,
      val minRating: Double?,
      val sort: Sort,
  ) : Understanding

  /** A section of the app: home, search, catalog, movies, series, recommendations, favorites, profile. */
  data class Open(override val summary: String, val section: String) : Understanding

  /** A player command the rules missed ("я прослушал, что он сказал"). */
  data class Control(override val summary: String, val command: VoiceCommand) : Understanding

  data class Unknown(override val summary: String) : Understanding
}

/** A title the interpreter suggests: Russian release title, original title, year (0 = unknown). */
data class Candidate(val title: String, val original: String?, val year: Int)

enum class Sort { RELEVANCE, NEW, RATING }

/** Prompt, answer parsing and result ranking of the phrase interpreter. Pure Kotlin, unit-tested. */
object Smart {
  /** Part of the cache key: a changed prompt must not reuse old answers. */
  const val VERSION = 4

  fun parse(text: String): Understanding? = runCatching { parse(JSONObject(text)) }.getOrNull()

  fun parse(o: JSONObject): Understanding? {
    val summary = o.text("summary").orEmpty()
    return when (o.optString("action")) {
      "search" -> o.optJSONObject("search")?.let { find(summary, it) }
      "open" -> o.text("open")?.let { Understanding.Open(summary, it) }
      "player" -> o.optJSONObject("player")?.let(::command)?.let { Understanding.Control(summary, it) }
      "unknown" -> Understanding.Unknown(summary)
      else -> null
    }
  }

  private fun find(summary: String, s: JSONObject): Understanding.Find? {
    val titles = s.optJSONArray("titles")
    val candidates =
        (0 until (titles?.length() ?: 0)).mapNotNull { i ->
          val t = titles?.optJSONObject(i) ?: return@mapNotNull null
          t.text("ru")?.let { Candidate(it, t.text("original"), t.optInt("year")) }
        }
    val query = s.text("query") ?: candidates.firstOrNull()?.title ?: return null
    val era = s.optJSONObject("era")
    val genres = s.optJSONArray("genres")
    return Understanding.Find(
        summary = summary.ifEmpty { query },
        query = query,
        exact = s.optBoolean("exact"),
        titles = candidates.distinctBy { normalize(it.title) }.take(10),
        kind = s.text("kind")?.takeIf { it == "movie" || it == "series" },
        genres = (0 until (genres?.length() ?: 0)).map { genres!!.optLong(it) }.filter { it > 0 }.distinct().take(3),
        yearFrom = era?.optInt("from")?.takeIf { it > 1900 },
        yearTo = era?.optInt("to")?.takeIf { it > 1900 },
        minRating = s.optDouble("minRating").takeIf { !it.isNaN() && it > 0 },
        sort =
            when (s.optString("sort")) {
              "new" -> Sort.NEW
              "rating" -> Sort.RATING
              else -> Sort.RELEVANCE
            },
    )
  }

  private fun command(p: JSONObject): VoiceCommand? {
    val seconds = if (p.isNull("seconds")) null else p.optLong("seconds")
    val value = p.text("value")
    return when (p.optString("command")) {
      "pause" -> VoiceCommand.Pause
      "resume" -> VoiceCommand.Resume
      "seek_by" -> VoiceCommand.SeekBy(seconds?.takeIf { it != 0L } ?: 10)
      "seek_to" -> VoiceCommand.SeekTo(seconds?.coerceAtLeast(0) ?: 0)
      "next_episode" -> VoiceCommand.NextEpisode
      "previous_episode" -> VoiceCommand.PreviousEpisode
      "episode" ->
          p.optInt("episode").takeIf { it > 0 }?.let { VoiceCommand.Episode(p.optInt("season").takeIf { s -> s > 0 }, it) }
      "skip_intro" -> VoiceCommand.SkipIntro
      "subtitles_on" -> VoiceCommand.Subtitles(true, value?.let(VoiceParser::languageCode))
      "subtitles_off" -> VoiceCommand.Subtitles(false)
      "audio" -> VoiceCommand.Audio(value)
      "quality" ->
          VoiceCommand.Quality(
              when {
                value == null || value == "auto" -> null
                value == "max" -> Int.MAX_VALUE
                else -> value.filter(Char::isDigit).toIntOrNull()
              })
      else -> null
    }
  }

  /**
   * The RHS title among [found] (a search answer for [candidate]) that is the candidate: the
   * same name; one name starting the other ("Зверополис 2" for "Зверополис"); or the same name
   * spelled a little differently, as misheard names and transliterations are ("Тензинг" and
   * "Тенцинг"). A name in the middle does not count: "Большой куш" is not "One Piece. Большой
   * куш". The closer match wins, then the closest year.
   */
  fun match(candidate: Candidate, found: List<Video>): Video? {
    val names = listOfNotNull(candidate.title, candidate.original).map(::normalize).filter { it.isNotEmpty() }
    return found
        .filter { it.type !in NOT_TITLES }
        .mapNotNull { v ->
          val title = normalize(v.title)
          when {
            names.any { it == title } -> v to 0
            names.any { n -> min(n.length, title.length) >= 5 && (title.startsWith("$n ") || n.startsWith("$title ")) } -> v to 1
            names.any { n -> similar(n, title) } -> v to 2
            else -> null
          }
        }
        .minWithOrNull(
            compareBy<Pair<Video, Int>> { it.second }
                .thenBy { (v, _) -> if (candidate.year > 0 && v.year > 0) abs(v.year - candidate.year) else 50 })
        ?.first
  }

  /**
   * The RHS title found by searching the candidate's original name ("Tenzing"): RHS lists it
   * under its Russian name, which may be spelled unlike Gemini's ("Тенцинг"). Taken when the
   * year agrees, or, for a title the viewer named ([lenient]), when it is the only one found.
   */
  fun matchByOriginal(candidate: Candidate, found: List<Video>, lenient: Boolean): Video? {
    match(candidate, found)?.let { return it }
    val titles = found.filter { it.type !in NOT_TITLES }
    val sameYear = titles.filter { candidate.year > 0 && it.year > 0 && abs(it.year - candidate.year) <= 1 }
    return sameYear.singleOrNull() ?: titles.singleOrNull()?.takeIf { lenient }
  }

  /**
   * Two names that differ by a misheard or transliterated letter or two: "тэнзинг" and
   * "тенцинг". Short names must be equal: "дюна" is not "луна".
   */
  fun similar(a: String, b: String): Boolean {
    val x = phonetic(a)
    val y = phonetic(b)
    if (x == y) return x.isNotEmpty()
    val allowed =
        when (min(x.length, y.length)) {
          in 0..4 -> 0
          in 5..8 -> 1
          else -> 2
        }
    return allowed > 0 && abs(x.length - y.length) <= allowed && distance(x, y) <= allowed
  }

  /** The start of the main word of a title, to look for it when its whole name finds nothing. */
  fun stemOf(title: String): String? =
      normalize(title).split(' ').filter { it.length >= 4 }.maxByOrNull { it.length }?.let { phonetic(it).take(3) }

  /** Spelling differences that do not change the sound: э/е, й/и, soft and hard signs, double letters. */
  private fun phonetic(s: String): String =
      normalize(s)
          .replace('э', 'е')
          .replace('й', 'и')
          .replace("ь", "")
          .replace("ъ", "")
          .replace(Regex("(.)\\1+"), "$1")

  /** Levenshtein distance. */
  private fun distance(a: String, b: String): Int {
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      val cur = IntArray(b.length + 1)
      cur[0] = i
      for (j in 1..b.length) {
        cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
      }
      prev = cur
    }
    return prev[b.length]
  }

  /**
   * Titles from genre or type pages that fit [find]: its kind, years and rating; those with
   * more of the asked genres first, then by rating or year when asked, else in server order.
   */
  fun pool(find: Understanding.Find, items: List<Video>, genreNames: Map<Long, String>, limit: Int = 48): List<Video> {
    val wanted = find.genres.mapNotNull { genreNames[it]?.lowercase() }
    fun score(v: Video) = wanted.count { g -> v.genres.any { it.lowercase() == g } }
    val fits =
        items.distinctBy { it.id }.filter { v ->
          v.type !in NOT_TITLES &&
              (find.kind == null || v.type == find.kind) &&
              (find.yearFrom == null || v.year == 0 || v.year >= find.yearFrom) &&
              (find.yearTo == null || v.year == 0 || v.year <= find.yearTo) &&
              (find.minRating == null || rating(v) >= find.minRating)
        }
    val order =
        when (find.sort) {
          Sort.RATING -> compareByDescending<Video> { score(it) }.thenByDescending { rating(it) }
          Sort.NEW -> compareByDescending<Video> { score(it) }.thenByDescending { it.year }
          Sort.RELEVANCE -> compareByDescending { score(it) }
        }
    return fits.sortedWith(order).take(limit)
  }

  /** Header over the genre titles that follow the matches: "Ещё из каталога: комедии, драма". */
  fun restTitle(find: Understanding.Find, genreNames: Map<Long, String>): String {
    val names =
        find.genres.mapNotNull { genreNames[it]?.lowercase() }.ifEmpty {
          listOfNotNull(
              when (find.kind) {
                "movie" -> "фильмы"
                "series" -> "сериалы"
                else -> null
              })
        }
    return if (names.isEmpty()) "Ещё из каталога" else "Ещё из каталога: ${names.joinToString(", ")}"
  }

  /**
   * The second request: from [pool], titles RHS really has, Gemini picks those that fit the
   * phrase. It knows their plots, tone and running time, which RHS's lists do not carry.
   */
  fun pickRequest(phrase: String, summary: String, pool: List<Video>): JSONObject {
    val lines =
        pool.joinToString("\n") { v ->
          listOf("${v.id}", v.title, if (v.year > 0) "${v.year}" else "", v.kindLabel.orEmpty(), v.genres.joinToString(", "))
              .joinToString(" | ")
        }
    return JSONObject()
        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", PICK_PROMPT))))
        .put(
            "contents",
            JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put(
                        "parts",
                        JSONArray().put(
                            JSONObject()
                                .put("text", "Запрос: «$phrase» (понято как: $summary)\nСписок (id | название | год | вид | жанры):\n$lines")))))
        .put(
            "generationConfig",
            JSONObject()
                .put("responseMimeType", "application/json")
                .put("responseSchema", JSONObject(PICK_SCHEMA))
                .put("temperature", 0.2)
                .put("maxOutputTokens", 512)
                .put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal")))
  }

  /** Ids from a pick answer; null when it is not one. */
  fun parsePick(text: String): List<Long>? =
      runCatching {
            val ids = JSONObject(text).getJSONArray("ids")
            (0 until ids.length()).map { ids.getLong(it) }.distinct()
          }
          .getOrNull()

  /** The better of the two ratings, 0 when there is none. */
  fun rating(v: Video): Double =
      listOfNotNull(v.ratingKp, v.ratingImdb).mapNotNull { it.replace(',', '.').toDoubleOrNull() }.maxOrNull() ?: 0.0

  /** Lower case, ё as е, letters and digits only: how titles are compared. */
  fun normalize(s: String): String =
      s.lowercase().replace('ё', 'е').replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

  /**
   * The generateContent body: instructions with RHS's genres, the screen, the phrase, the answer
   * schema. Away from the player ([player] false) the schema has no player commands at all: told
   * so in words, the model still answered «включи Начало» with "seek to 0:00".
   */
  fun request(phrase: String, screen: String, genres: List<Genre>, year: Int, player: Boolean): JSONObject {
    val schema = JSONObject(SCHEMA)
    if (!player) {
      val properties = schema.getJSONObject("properties")
      properties.remove("player")
      properties.getJSONObject("action").put("enum", JSONArray(listOf("search", "open", "unknown")))
      schema.put("propertyOrdering", JSONArray(listOf("action", "summary", "search", "open")))
    }
    val genreList = genres.joinToString("\n") { "${it.id}: ${it.name}" }.ifEmpty { "(список жанров недоступен)" }
    val instructions = PROMPT.replace("{GENRES}", genreList).replace("{YEAR}", "$year")
    return JSONObject()
        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
        .put(
            "contents",
            JSONArray().put(
                JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", "$screen\nФраза: «$phrase»")))))
        .put(
            "generationConfig",
            JSONObject()
                .put("responseMimeType", "application/json")
                .put("responseSchema", schema)
                .put("temperature", 0.2)
                .put("maxOutputTokens", 1024)
                .put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal")))
  }

  private fun JSONObject.text(key: String): String? =
      if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

  private val NOT_TITLES = setOf("episode", "season", "trailer")

  private const val PICK_PROMPT =
      "You pick films and series for a viewer of RHS MY (Russian dubbing studio Red Head Sound) from the list of what " +
          "the app really has. Use what you know about these titles: plot, tone, audience, running time. Return the ids of " +
          "the titles that fit the request, best first, at most 20. The subject the viewer asked about (dogs, space, a plot) matters most: " +
          "keep a title about that subject even if another wish (mood, genre, length) fits only partly. Return an empty list only if " +
          "nothing fits at all. Never return ids that are not in the list."

  private const val PICK_SCHEMA =
      """{"type": "OBJECT", "properties": {"ids": {"type": "ARRAY", "items": {"type": "INTEGER"}}}, "required": ["ids"]}"""

  // Tried on 16 phrases with gemini-3.5-flash-lite: a flat schema got its fields mixed up
  // (kind in value, no genres); one object per action keeps them apart.
  private val PROMPT =
      """
      You interpret one phrase from a viewer of RHS MY, a TV app of the Russian dubbing studio Red Head Sound. Its catalog: foreign films and series dubbed into Russian, anime, cartoons. The phrase usually comes from speech recognition, so it may be misheard, split wrongly or spell a foreign title by sound ("хаус оф зе дрэгон" is «Дом Дракона», "гангстер ленд" is «Гангстерленд»). Fix such errors. Answer with JSON only. The current year is {YEAR}.

      action:
      - "search": the viewer wants to find something to watch (a title, a genre, a plot, a mood, "что посмотреть"). Fill "search".
      - "open": the viewer asks to open a section of the app: home, search, catalog, movies, series, recommendations, favorites (избранное, закладки), profile (профиль, подписка). Put it in "open".
      - "player": only when the screen is the player and the viewer wants to control playback. Fill "player.command":
        pause, resume, seek_by (seconds: + forward, − back), seek_to (seconds from the start), next_episode, previous_episode,
        episode (season, episode), skip_intro, subtitles_on (value: language if named), subtitles_off,
        audio (value: dub or language name), quality (value: "max", "auto" or a height such as "720").
        "Хватит", "на сегодня всё" mean pause. A missed line ("я прослушал", "что он сказал") means seek_by −15.
      - "unknown": anything else.

      summary: how you understood the phrase, in Russian, at most 5 words, lower case, no quotes. Examples: "комедии, фильмы, недлинные", "открываю избранное", "назад на 15 секунд". For a named title, just the corrected title.

      search:
      - query: if the viewer named a specific title, that title corrected and in the Russian form used in Russia. Otherwise 1–3 Russian keywords of the subject (e.g. "драконы").
      - exact: true if the viewer named one specific title (possibly misheard), false for a description, genre or mood.
      - titles: for a description, 8–10 real, well-known films or series that fit everything said (subject, mood, length, era, audience, "похожее на …"): the Russian release title as used in Russia, the original title, the year. If the viewer named a title, only that title unless they asked for similar ones; for "похожее на X" do not include X itself. Never invent titles.
      - kind: "movie" or "series" if the viewer said so or it is clear, otherwise "any". Cartoons, anime and family films are expressed with genres, not kind.
      - genres: ids from this list that the request names or clearly implies (a plot about dragons implies fantasy; "страшное" implies horror), at most 3, best first. Empty when exact is true.
      {GENRES}
      - era: null unless the viewer named a period or asked for new releases ("новые" → from {YEAR}−2 to {YEAR}; "девяностых" → 1990 to 1999).
      - minRating: null unless quality is asked for ("хороший", "с высоким рейтингом" → 7.5).
      - sort: "new" for new releases, "rating" for the best ones, otherwise "relevance".
      """
          .trimIndent()

  private val SCHEMA =
      """
      {"type": "OBJECT",
       "properties": {
        "action": {"type": "STRING", "enum": ["search", "open", "player", "unknown"]},
        "summary": {"type": "STRING"},
        "search": {"type": "OBJECT",
         "properties": {
          "query": {"type": "STRING"},
          "exact": {"type": "BOOLEAN"},
          "titles": {"type": "ARRAY", "items": {"type": "OBJECT",
           "properties": {"ru": {"type": "STRING"}, "original": {"type": "STRING"}, "year": {"type": "INTEGER"}},
           "required": ["ru", "original", "year"]}},
          "kind": {"type": "STRING", "enum": ["movie", "series", "any"]},
          "genres": {"type": "ARRAY", "items": {"type": "INTEGER"}},
          "era": {"type": "OBJECT", "nullable": true,
           "properties": {"from": {"type": "INTEGER"}, "to": {"type": "INTEGER"}}, "required": ["from", "to"]},
          "minRating": {"type": "NUMBER", "nullable": true},
          "sort": {"type": "STRING", "enum": ["relevance", "new", "rating"]}},
         "required": ["query", "exact", "titles", "kind", "genres", "era", "minRating", "sort"],
         "propertyOrdering": ["query", "exact", "titles", "kind", "genres", "era", "minRating", "sort"]},
        "open": {"type": "STRING",
         "enum": ["home", "search", "catalog", "movies", "series", "recommendations", "favorites", "profile"]},
        "player": {"type": "OBJECT",
         "properties": {
          "command": {"type": "STRING", "enum": ["pause", "resume", "seek_by", "seek_to", "next_episode",
           "previous_episode", "episode", "skip_intro", "subtitles_on", "subtitles_off", "audio", "quality"]},
          "seconds": {"type": "INTEGER", "nullable": true},
          "season": {"type": "INTEGER", "nullable": true},
          "episode": {"type": "INTEGER", "nullable": true},
          "value": {"type": "STRING", "nullable": true}},
         "required": ["command", "seconds", "season", "episode", "value"]}},
       "required": ["action", "summary"],
       "propertyOrdering": ["action", "summary", "search", "open", "player"]}
      """
          .trimIndent()
}
