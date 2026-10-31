package com.mshar.rhstv

import com.mshar.rhstv.VoiceCommand.Audio
import com.mshar.rhstv.VoiceCommand.Episode
import com.mshar.rhstv.VoiceCommand.Quality
import com.mshar.rhstv.VoiceCommand.Search
import com.mshar.rhstv.VoiceCommand.SeekBy
import com.mshar.rhstv.VoiceCommand.SeekTo
import com.mshar.rhstv.VoiceCommand.Subtitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceParserTest {
  private fun p(phrase: String) = VoiceParser.parse(phrase)

  @Test
  fun playback() {
    assertEquals(VoiceCommand.Pause, p("Пауза"))
    assertEquals(VoiceCommand.Pause, p("поставь на паузу"))
    assertEquals(VoiceCommand.Pause, p("стоп"))
    assertEquals(VoiceCommand.Resume, p("продолжи"))
    assertEquals(VoiceCommand.Resume, p("дальше"))
    assertEquals(VoiceCommand.Resume, p("играй"))
  }

  @Test
  fun seeking() {
    assertEquals(SeekBy(-60), p("назад на минуту"))
    assertEquals(SeekBy(300), p("вперёд на 5 минут"))
    assertEquals(SeekBy(300), p("перемотай на пять минут вперед"))
    assertEquals(SeekBy(-30), p("отмотай на 30 секунд"))
    assertEquals(SeekBy(-10), p("перемотай назад"))
    assertEquals(SeekBy(90), p("вперед на полторы минуты"))
    assertEquals(SeekBy(90), p("вперед на минуту и тридцать секунд"))
    assertEquals(SeekBy(1500), p("перемотай вперед на двадцать пять минут"))
    assertEquals(SeekTo(0), p("с начала"))
    assertEquals(SeekTo(0), p("перемотай на начало"))
    assertEquals(SeekTo(0), p("отмотай в начало"))
    assertEquals(SeekTo(0), p("включи сначала"))
    assertEquals(SeekTo(1200), p("перейди на 20 минуту"))
    assertEquals(SeekTo(2700), p("включи с сорок пятой минуты"))
  }

  @Test
  fun episodes() {
    assertEquals(VoiceCommand.NextEpisode, p("следующая серия"))
    assertEquals(VoiceCommand.NextEpisode, p("пропусти титры"))
    assertEquals(VoiceCommand.PreviousEpisode, p("предыдущая серия"))
    assertEquals(Episode(2, 5), p("сезон 2 серия 5"))
    assertEquals(Episode(2, 5), p("2 сезон 5 серия"))
    assertEquals(Episode(3, 2), p("вторая серия третьего сезона"))
    assertEquals(Episode(2, 5), p("включи второй сезон пятую серию"))
    assertEquals(Episode(null, 3), p("включи третью серию"))
    assertEquals(Episode(null, 12), p("серия 12"))
    assertEquals(Episode(1, 21), p("первый сезон двадцать первая серия"))
  }

  @Test
  fun tracks() {
    assertEquals(VoiceCommand.SkipIntro, p("пропусти заставку"))
    assertEquals(VoiceCommand.SkipIntro, p("пропусти начало"))
    assertEquals(VoiceCommand.SkipIntro, p("промотай начало"))
    assertEquals(VoiceCommand.SkipIntro, p("перемотай заставку"))
    assertEquals(Subtitles(true), p("включи субтитры"))
    assertEquals(Subtitles(true, "en"), p("включи английские субтитры"))
    assertEquals(Subtitles(true, "ru"), p("субтитры на русском"))
    assertEquals(Subtitles(false), p("выключи субтитры"))
    assertEquals(Subtitles(false), p("без субтитров"))
    assertEquals(Audio("original"), p("озвучка оригинал"))
    assertEquals(Audio("рхс"), p("переключи озвучку на рхс"))
    assertEquals(Audio(null), p("другая озвучка"))
    assertEquals(Quality(1080), p("качество 1080"))
    assertEquals(Quality(2160), p("качество 4к"))
    assertEquals(Quality(null), p("качество авто"))
    assertEquals(Quality(Int.MAX_VALUE), p("максимальное качество"))
  }

  /** Every command the player knows, in the ways people say it. */
  @Test
  fun everyCommand() {
    val table =
        listOf(
            "пауза" to VoiceCommand.Pause,
            "поставь на паузу" to VoiceCommand.Pause,
            "останови" to VoiceCommand.Pause,
            "подожди" to VoiceCommand.Pause,
            "продолжи" to VoiceCommand.Resume,
            "продолжай" to VoiceCommand.Resume,
            "играй" to VoiceCommand.Resume,
            "воспроизведи" to VoiceCommand.Resume,
            "вперёд" to SeekBy(10),
            "назад на 15 секунд" to SeekBy(-15),
            "перемотай вперёд на минуту" to SeekBy(60),
            "отмотай назад на две минуты" to SeekBy(-120),
            "вперед на полчаса" to SeekBy(1800),
            "перемотай на 10 минуту" to SeekTo(600),
            "перемотай на десятую минуту" to SeekTo(600),
            "включи 25 минуту" to SeekTo(1500),
            "перемотай на 10 минут" to SeekBy(600),
            "назад на 21 минуту" to SeekBy(-1260),
            "включи с начала" to SeekTo(0),
            "на начало" to SeekTo(0),
            "следующая серия" to VoiceCommand.NextEpisode,
            "включи следующую серию" to VoiceCommand.NextEpisode,
            "предыдущая серия" to VoiceCommand.PreviousEpisode,
            "прошлая серия" to VoiceCommand.PreviousEpisode,
            "пятая серия" to Episode(null, 5),
            "серия 3 сезон 2" to Episode(2, 3),
            "второй сезон первая серия" to Episode(2, 1),
            "пропусти заставку" to VoiceCommand.SkipIntro,
            "пропусти начало" to VoiceCommand.SkipIntro,
            "пропусти вступление" to VoiceCommand.SkipIntro,
            "пропусти титры" to VoiceCommand.NextEpisode,
            "включи субтитры" to Subtitles(true),
            "включи английские субтитры" to Subtitles(true, "en"),
            "русские субтитры" to Subtitles(true, "ru"),
            "убери субтитры" to Subtitles(false),
            "без субтитров" to Subtitles(false),
            "другая озвучка" to Audio(null),
            "озвучка рхс" to Audio("рхс"),
            "переключи озвучку на оригинал" to Audio("original"),
            "английская дорожка" to Audio("английская"),
            "качество 720" to Quality(720),
            "максимальное качество" to Quality(Int.MAX_VALUE),
            "качество авто" to Quality(null),
            "на главную" to VoiceCommand.Home,
            "домой" to VoiceCommand.Home,
            "назад" to VoiceCommand.Back,
            "выйди" to VoiceCommand.Back,
        )
    val wrong = table.filter { (phrase, expected) -> p(phrase) != expected }.map { (phrase, expected) -> "$phrase: ${p(phrase)} вместо $expected" }
    assertEquals(emptyList<String>(), wrong)
  }

  /** Titles and free phrases that merely contain a command word are not commands. */
  @Test
  fun titlesAreNotCommands() {
    val phrases =
        listOf(
            "звёздные войны эпизод 8", "назад в будущее", "включи час расплаты", "игра престолов",
            "трудности перевода", "я прослушал что он сказал", "дом дракона второй сезон",
            "следующий день", "космос", "чумовая пятница", "стоп камера",
        )
    assertEquals(emptyList<String>(), phrases.filter { p(it) != null }.map { "$it: ${p(it)}" })
  }

  @Test
  fun searchAndNavigation() {
    assertEquals(Search("драконов"), p("найди сериал про драконов"))
    assertEquals(Search("комедии"), p("покажи комедии"))
    assertEquals(Search("следующий день"), p("найди фильм следующий день"))
    assertEquals(VoiceCommand.Home, p("на главную"))
    assertEquals(VoiceCommand.Back, p("назад"))
    assertNull(p("тихая гавань"))
    assertEquals("космос", VoiceParser.searchQuery("что-нибудь про космос"))
    assertEquals("тихая гавань", VoiceParser.searchQuery("Тихая гавань"))
  }
}
