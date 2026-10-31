package com.mshar.rhstv

/**
 * Search over the whole catalog on the TV itself: titles, descriptions, genres and actors,
 * matched by word stems, so "сериал про драконов" finds a show whose description says
 * "драконы". The server's own search only sees the words as typed.
 */
class SearchIndex(videos: List<Video>) {
  private data class Doc(val video: Video, val title: Set<String>, val tags: Set<String>, val text: Set<String>)

  private val docs =
      videos.map { v ->
        Doc(
            v,
            title = stems(v.title),
            tags = stems((v.genres + v.actors).joinToString(" ")),
            text = stems(v.description.orEmpty()),
        )
      }

  val size: Int
    get() = docs.size

  /** Best matches first; every query word must match somewhere unless none would remain. */
  fun search(query: String, limit: Int = 60): List<Video> {
    val words = stems(query).filterNot { it in STOP }
    if (words.isEmpty()) return emptyList()
    val scored =
        docs.mapNotNull { d ->
          var score = 0
          var matched = 0
          for (w in words) {
            val s =
                when {
                  d.title.any { match(it, w) } -> 6
                  d.tags.any { match(it, w) } -> 4
                  d.text.any { match(it, w) } -> 1
                  else -> 0
                }
            if (s > 0) matched++
            score += s
          }
          if (matched == 0) null else Triple(d.video, matched, score)
        }
    val best = scored.maxOfOrNull { it.second } ?: return emptyList()
    return scored
        .filter { it.second == best }
        .sortedByDescending { it.third }
        .take(limit)
        .map { it.first }
  }

  companion object {
    fun stems(text: String): Set<String> =
        VoiceParser.normalize(text).split(' ').filter { it.length > 1 }.map(::stem).toSet()

    /** Light Russian stemmer: drops one inflectional ending, keeps at least three letters. */
    fun stem(word: String): String {
      val w = word.lowercase().replace('ё', 'е')
      if (w.any { it in 'a'..'z' } || w.any(Char::isDigit)) return w
      val ending = ENDINGS.firstOrNull { w.endsWith(it) && w.length - it.length >= 3 } ?: return w
      return w.dropLast(ending.length)
    }

    private fun match(docStem: String, queryStem: String): Boolean =
        docStem == queryStem ||
            (queryStem.length >= 4 && docStem.startsWith(queryStem)) ||
            (docStem.length >= 4 && queryStem.startsWith(docStem))

    // Longest first, so "ами" goes before "и".
    private val ENDINGS =
        listOf(
                "иями", "ями", "ами", "иях", "ого", "его", "ому", "ему", "ыми", "ими",
                "ях", "ах", "ов", "ев", "ей", "ий", "ый", "ой", "ая", "яя", "ое", "ее", "ые", "ие",
                "ым", "им", "ом", "ем", "ую", "юю", "ия", "ии", "ья", "ье", "ью", "ам", "ям",
                "а", "я", "о", "е", "ы", "и", "у", "ю", "ь", "й",
            )
            .sortedByDescending { it.length }

    val STOP =
        setOf("сериал", "фильм", "кин", "мульт", "мультфильм", "пр", "про", "что", "нибудь", "найд", "покаж", "хоч", "посмотрет")
            .map(::stem)
            .toSet()
  }
}
