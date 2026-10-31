package com.mshar.rhstv

/** What a spoken phrase asks for. Pure Kotlin so it is unit-tested on the JVM. */
sealed interface VoiceCommand {
  data object Pause : VoiceCommand

  data object Resume : VoiceCommand

  data class SeekBy(val seconds: Long) : VoiceCommand

  data class SeekTo(val seconds: Long) : VoiceCommand

  data object NextEpisode : VoiceCommand

  data object PreviousEpisode : VoiceCommand

  data class Episode(val season: Int?, val episode: Int) : VoiceCommand

  data object SkipIntro : VoiceCommand

  /** [language]: ISO code of the language asked for ("en"), null for any. */
  data class Subtitles(val on: Boolean, val language: String? = null) : VoiceCommand

  /** Switch the dub; null name = next track. */
  data class Audio(val name: String?) : VoiceCommand

  /** Video height to cap at; null = automatic, Int.MAX_VALUE = best. */
  data class Quality(val height: Int?) : VoiceCommand

  data object Home : VoiceCommand

  data object Back : VoiceCommand

  data class Search(val query: String) : VoiceCommand
}

object VoiceParser {
  /** The command in [phrase], or null when it is none (outside the player: a search). */
  fun parse(phrase: String): VoiceCommand? {
    val text = normalize(phrase)
    if (text.isEmpty()) return null
    val words = text.split(' ')
    fun has(vararg stems: String) = words.any { w -> stems.any { w.startsWith(it) } }
    fun word(vararg exact: String) = words.any { it in exact }

    // "найди …" at the start wins: the query itself may contain any other keyword.
    val lead = words.indexOfFirst { it !in POLITE }
    if (lead >= 0 && SEARCH_VERBS.any { words[lead].startsWith(it) }) {
      val query = words.drop(lead + 1).filterNot { it in FILLER }.joinToString(" ")
      if (query.isNotEmpty()) return VoiceCommand.Search(query)
    }

    // Track settings carry a free argument (a dub's name), but the words before their keyword
    // must be command words: «включи озвучку RHS» is a command, «Трудности перевода» a title.
    fun keywordAfterCommand(vararg stems: String): Boolean {
      val at = words.indexOfFirst { w -> stems.any { w.startsWith(it) } }
      return at >= 0 && words.take(at).all(::isCommandWord)
    }

    if (keywordAfterCommand("субтитр")) {
      val on = !has("выключ", "убер", "убр", "без", "отключ", "скрой", "выкл", "спрячь")
      return VoiceCommand.Subtitles(on, if (on) languageCode(text) else null)
    }
    if (keywordAfterCommand(*AUDIO_WORDS.toTypedArray())) {
      if (has("оригинал")) return VoiceCommand.Audio("original")
      val keyword = words.indexOfFirst { w -> AUDIO_WORDS.any { w.startsWith(it) } }
      // The dub named after the keyword ("озвучка рхс") or as its adjective ("английская дорожка").
      val name =
          words.drop(keyword + 1).filterNot { it in FILLER }.joinToString(" ").ifEmpty {
            words.take(keyword).filter { languageCode(it) != null }.joinToString(" ")
          }
      return VoiceCommand.Audio(name.ifEmpty { null })
    }
    if (keywordAfterCommand("качеств")) {
      val number = words.firstNotNullOfOrNull { w -> w.takeWhile(Char::isDigit).toIntOrNull() }
      return VoiceCommand.Quality(
          when {
            has("4к", "4k", "ультра") || number == 4 -> 2160
            number != null -> number
            has("максим", "лучш", "высок") -> Int.MAX_VALUE
            else -> null
          })
    }

    // Everything else is made of command words only: «звёздные войны эпизод 8», «назад в
    // будущее», «включи час расплаты», «игра престолов» are titles to find, not commands.
    if (!words.all(::isCommandWord)) return null

    // "Пропусти начало", "промотай начало" skip the opening; "перемотай на начало" goes back
    // to the start (below).
    val skip = has("пропус", "пропуст", "скип")
    val wind = has("перемот", "промот", "мотай")
    if ((skip || wind) && has("заставк", "вступлен", "интро", "опенинг")) return VoiceCommand.SkipIntro
    if (skip && has("начал")) return VoiceCommand.SkipIntro
    if (wind && has("начал") && !word("на", "в", "к", "до")) return VoiceCommand.SkipIntro
    if (skip && has("титр")) return VoiceCommand.NextEpisode

    if (has("следующ")) return VoiceCommand.NextEpisode
    if (has("предыдущ", "прошл")) return VoiceCommand.PreviousEpisode
    episode(words)?.let { return it }

    if (text == "дальше") return VoiceCommand.Resume
    val backward = has("назад", "отмот", "верни")
    val forward = has("вперед", "перемот", "промот", "дальше")
    val seconds = duration(words)
    if (seconds != null && ordinalMoment(words)) return VoiceCommand.SeekTo(seconds)
    if (has("начал", "сначал")) return VoiceCommand.SeekTo(0)
    if (backward || forward) {
      if (seconds == null && words.size == 1) return if (backward) VoiceCommand.Back else VoiceCommand.SeekBy(10)
      val amount = seconds ?: 10
      return VoiceCommand.SeekBy(if (backward) -amount else amount)
    }
    if (seconds != null && (word("на", "с", "до") || has("перейд", "включ", "постав"))) {
      return VoiceCommand.SeekTo(seconds)
    }

    if (has("пауз", "стоп", "останов", "подожд", "замри")) return VoiceCommand.Pause
    if (words.size <= 2 && has("игра", "продолж", "воспроизв", "плей", "запуст", "смотр")) return VoiceCommand.Resume
    if (has("главн", "домой")) return VoiceCommand.Home
    if (text == "назад" || has("вернись", "выйди")) return VoiceCommand.Back
    return null
  }

  /** Text as a search query: lower case, without "найди", "сериал" and the like. */
  fun searchQuery(phrase: String): String =
      (parse(phrase) as? VoiceCommand.Search)?.query
          ?: normalize(phrase).split(' ').filterNot { it in FILLER || it in POLITE }.joinToString(" ")

  /** A word a command may consist of: a verb, a direction, a unit, a number, a filler. */
  fun isCommandWord(word: String): Boolean =
      word in POLITE || word in FILLER || word in COMMAND_WORDS || numberWord(word) != null ||
          COMMAND_STEMS.any { word.startsWith(it) } ||
          LANGUAGES.any { (stems, _) -> stems.any { word.startsWith(it) } }

  /** ISO code of a language named in Russian or English ("английские", "English"), or a code itself ("en"). */
  fun languageCode(text: String): String? {
    val t = normalize(text)
    if (Regex("[a-z]{2,3}").matches(t)) return t
    val words = t.split(' ')
    return LANGUAGES.firstOrNull { (stems, _) -> words.any { w -> stems.any { w.startsWith(it) } } }?.second
  }

  fun normalize(phrase: String): String =
      phrase
          .lowercase()
          .replace('ё', 'е')
          .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
          .replace(Regex("\\s+"), " ")
          .trim()

  /**
   * "сезон 2 серия 5", "2 сезон 5 серия", "пятая серия второго сезона", "серия 5": in every
   * order the first number belongs to the first of the two nouns, the second to the second.
   */
  private fun episode(words: List<String>): VoiceCommand.Episode? {
    data class Token(val kind: Char, val value: Int, val pos: Int)
    val tokens = mutableListOf<Token>()
    var i = 0
    while (i < words.size) {
      val w = words[i]
      when {
        w.startsWith("сезон") -> tokens += Token('S', 0, i)
        (w.startsWith("сери") && !w.startsWith("сериал")) || w.startsWith("эпизод") -> tokens += Token('E', 0, i)
        else ->
            numberStartingAt(words, i)?.let { (n, length) ->
              tokens += Token('N', n, i)
              i += length - 1
            }
      }
      i++
    }
    val nouns = tokens.filter { it.kind != 'N' }.distinctBy { it.kind }
    val numbers = tokens.filter { it.kind == 'N' }
    val episodeNoun = nouns.firstOrNull { it.kind == 'E' } ?: return null
    if (numbers.isEmpty()) return null
    if (nouns.size == 2 && numbers.size >= 2) {
      val byNoun = nouns.zip(numbers).associate { (noun, number) -> noun.kind to number.value }
      return VoiceCommand.Episode(byNoun['S'], byNoun.getValue('E'))
    }
    val episodeNumber = numbers.minBy { kotlin.math.abs(it.pos - episodeNoun.pos) }
    val seasonNoun = nouns.firstOrNull { it.kind == 'S' }
    val seasonNumber =
        seasonNoun?.let { s -> numbers.filter { it != episodeNumber }.minByOrNull { kotlin.math.abs(it.pos - s.pos) } }
    return VoiceCommand.Episode(seasonNumber?.value, episodeNumber.value)
  }

  /**
   * "на 10 минуту", "на десятую минуту", "с пятой минуты" name a moment of the film, while
   * "на 10 минут" and "на 21 минуту" are a distance: Russian tells them apart by the form.
   */
  private fun ordinalMoment(words: List<String>): Boolean =
      words.indices.any { i ->
        val w = words[i]
        if (i == 0 || unit(w) == null) return@any false
        val before = words[i - 1]
        val digits = before.takeWhile(Char::isDigit).toIntOrNull()
        when {
          digits != null -> (w == "минуту" || w == "секунду") && !(digits % 10 == 1 && digits % 100 != 11)
          numberWord(before) != null -> ORDINAL_ENDINGS.any { before.endsWith(it) }
          else -> false
        }
      }

  private val ORDINAL_ENDINGS = listOf("ую", "ой", "ая", "ый", "ий", "ого", "ому", "ом")

  /** Sum of "<number> <unit>" pairs in seconds, e.g. "минуту и тридцать секунд" = 90. */
  fun duration(words: List<String>): Long? {
    var total = 0L
    var found = false
    var i = 0
    while (i < words.size) {
      val w = words[i]
      val u = unit(w)
      when {
        w.startsWith("полчас") -> total += 1800
        w.startsWith("полминут") -> total += 30
        w.startsWith("полтор") && i + 1 < words.size && unit(words[i + 1]) != null -> {
          total += unit(words[i + 1])!! * 3 / 2
          i++
        }
        u != null -> total += (numberEndingAt(words, i - 1)?.first ?: 1) * u
        else -> {
          i++
          continue
        }
      }
      found = true
      i++
    }
    return if (found) total else null
  }

  private fun unit(word: String): Long? =
      when {
        word.startsWith("сек") -> 1
        word.startsWith("мин") && !word.startsWith("минус") -> 60
        word.startsWith("час") && !word.startsWith("част") -> 3600
        else -> null
      }

  private fun numberStartingAt(words: List<String>, start: Int): Pair<Int, Int>? {
    var value: Int? = null
    var i = start
    while (i < words.size) {
      val n = numberWord(words[i]) ?: break
      value =
          when {
            value == null -> n
            value % 100 == 0 && n < 100 -> value + n
            value % 10 == 0 && value < 100 && n < 10 -> value + n
            else -> break
          }
      i++
    }
    return value?.let { it to i - start }
  }

  private fun numberEndingAt(words: List<String>, end: Int): Pair<Int, Int>? {
    var start = end
    while (start >= 0 && numberWord(words[start]) != null) start--
    if (start == end) return null
    return numberStartingAt(words, start + 1)
  }

  fun numberWord(word: String): Int? {
    word.takeWhile(Char::isDigit).takeIf { it.isNotEmpty() }?.let { return it.toIntOrNull() }
    if (word == "сто" || word.startsWith("сотн")) return 100
    return STEMS.firstOrNull { (stem, _) -> word.startsWith(stem) }?.second
  }

  // Longer stems first: "пятнадцат" must win over "пят", "тридцат" over "три".
  private val STEMS =
      listOf(
          "одиннадцат" to 11, "двенадцат" to 12, "тринадцат" to 13, "четырнадцат" to 14,
          "пятнадцат" to 15, "шестнадцат" to 16, "семнадцат" to 17, "восемнадцат" to 18,
          "девятнадцат" to 19, "двадцат" to 20, "тридцат" to 30, "сорок" to 40,
          "пятьдесят" to 50, "пятидесят" to 50, "шестьдесят" to 60, "шестидесят" to 60,
          "семьдесят" to 70, "семидесят" to 70, "восемьдесят" to 80, "восьмидесят" to 80,
          "девяност" to 90, "десят" to 10, "девят" to 9, "восем" to 8, "восьм" to 8,
          "седьм" to 7, "семь" to 7, "шест" to 6, "пят" to 5, "четыр" to 4,
          "четверт" to 4, "трет" to 3, "три" to 3, "два" to 2, "две" to 2, "втор" to 2,
          "один" to 1, "одна" to 1, "одну" to 1, "перв" to 1, "ноль" to 0,
      )

  private val COMMAND_STEMS =
      listOf(
          // verbs
          "включ", "постав", "перейд", "перейт", "перемот", "промот", "отмот", "мотай", "мотни", "верн",
          "пропус", "пропуст", "скип", "открой", "иди", "сделай", "выключ", "отключ", "убер", "убр", "скрой",
          "спрячь", "выкл", "смен", "переключ", "хватит",
          // what is played and where
          "сери", "эпизод", "сезон", "заставк", "вступлен", "интро", "опенинг", "титр", "начал", "сначал",
          "минут", "секунд", "час", "полчас", "полминут", "полтор",
          "назад", "вперед", "дальше", "следующ", "предыдущ", "прошл", "главн", "домой", "выйд",
          "пауз", "стоп", "останов", "подожд", "замри", "продолж", "игра", "воспроизв", "плей", "запуст", "смотр",
          // track settings and their values
          "субтитр", "озвучк", "дорожк", "перевод", "качеств", "максим", "лучш", "высок", "авто", "ультра",
          "4к", "4k", "оригинал", "друг",
          "немного", "чуть",
      )

  /** Short words, matched whole: as stems "к" would take in "космос". */
  private val COMMAND_WORDS = setOf("к", "до", "со", "от", "без", "еще", "это", "эту", "этот", "по", "за")

  private val LANGUAGES =
      listOf(
          listOf("англ", "english", "инглиш") to "en",
          listOf("русск", "russian") to "ru",
          listOf("японск", "japanese") to "ja",
          listOf("корейск", "korean") to "ko",
          listOf("китайск", "chinese") to "zh",
          listOf("немецк", "german") to "de",
          listOf("французск", "french") to "fr",
          listOf("испанск", "spanish") to "es",
          listOf("итальянск", "italian") to "it",
          listOf("украинск", "ukrainian") to "uk",
      )

  private val SEARCH_VERBS = listOf("найд", "найт", "поищ", "поиск", "ищи", "покаж", "хочу")

  private val AUDIO_WORDS = listOf("озвучк", "дорожк", "перевод")

  private val POLITE = setOf("пожалуйста", "мне", "давай", "а", "ну", "слушай")

  private val FILLER =
      setOf(
          "мне", "пожалуйста", "сериал", "сериалы", "фильм", "фильмы", "кино", "про", "о", "об",
          "на", "включи", "поставь", "смени", "переключи", "давай", "какой", "какое", "нибудь",
          "что", "посмотреть", "смотреть", "в", "с", "и",
      )
}
