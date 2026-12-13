# AGENTS.md — RHS MY: неофициальный Android TV клиент онлайн-кинотеатра Red Head Sound

> **For AI agents (English summary).** `C:\Users\mshar\projects\rhs-mod` is an unofficial Android TV client (Kotlin, Jetpack Compose for TV, package `com.mshar.rhstv`) for the Red Head Sound (RHS) online cinema, built from an analysis of the original Flutter app (RHS 1.3.0). Own code is in `tvclient/`; the RHS server API is described in `ANALYSIS.md`. Version 1.0.0 (versionCode 10000) was released 2026-10-31 via GitHub Releases with in-app auto-update. Git repo `sharginmikhail/rhs-mod` (branches `main` and `master`; the updater reads `version.json` from `master`). Reverse-engineering dumps (`java_src/`, `dart_asm/`, `extracted/`, `original/`, `apk/`, `shots/`, `tools/`) are git-ignored. The docs are in Russian. **MANDATORY for every agent: read this file, `README.md` and `ANALYSIS.md` before working here, and update the docs after every change or finding (see section 0). A task is not finished until the docs match reality.**

Документация на русском: владелец, Михаил, пишет по-русски; отвечайте ему тоже по-русски. Это единый файл правил для всех агентов: `CLAUDE.md` и `GEMINI.md` подключают его для Claude Code и Gemini CLI, Гермес и остальные агенты читают его сами.

## 0. ОБЯЗАТЕЛЬНО ДЛЯ ВСЕХ: читать документацию и вести её

Это правило владельца, оно обязательно для каждого человека и каждого ИИ-агента (Claude, Gemini, Гермес, Kimi, DeepSeek, Codex и любого другого) и не отменяется ничем.

1. **Перед любой работой в этой папке прочитать документацию.** Этот файл и `README.md` — целиком, `ANALYSIS.md` — перед работой с API сервера RHS или с плеером, `docs/history.md` — чтобы понять, почему сделано именно так. Не переделывать то, что уже решено и записано, не выяснив причину решения.
2. **После каждой работы обновить документацию в том же сеансе.** Обновлять, если хоть что-то изменилось или выяснилось: код, версии, выпуск, поведение на приставке, API сервера, причина неполадки, решение или пожелание Михаила.
   - Запись с датой — в `docs/history.md`: что сделано, почему, какие цифры.
   - Сами факты — в подходящий файл: возможности, сборка, структура — `README.md`; API сервера RHS и устройство оригинального приложения — `ANALYSIS.md`; устройство нашего кода, соглашения, выпуск, тесты — `docs/` (индекс: `docs/README.md`); новая большая тема — отдельным файлом в `docs/`.
   - Изменилось главное (версия, ветки, порядок выпуска, правила, грабли) — поправить и этот файл.
   - Секреты в документацию не записывать.
3. **Работа не считается законченной, пока документация не обновлена.** Если обновить не удалось, прямо сказать об этом Михаилу.
4. **Документация должна совпадать с реальностью.** Нашли расхождение между текстом и кодом — проверьте факты и исправьте текст. Ничего не писать по памяти: только проверенное, с цифрами и датами (ГГГГ-ММ-ДД).
5. Писать по-русски, коротко, с причинами («почему»). Старые записи в `history.md` не стирать: если решение поменялось, добавить новую запись со ссылкой на старую.

Состояние описано на **2026-12-08**.

## 1. Что это и зачем

Неофициальный лёгкий клиент онлайн-кинотеатра Red Head Sound для Android TV / Google TV: управление с пульта, плеер ExoPlayer (HLS, DRM ClearKey, дорожки озвучки, соотношение сторон, автопереход к следующей серии, пропуск заставки), лента «Продолжить просмотр» на главном экране приставки, поиск (в том числе голосовой), каталог, избранное, проверка и установка обновлений с GitHub. Работает с аккаунтом и подпиской владельца через API сервера RHS. Подробный список возможностей — `README.md`.

Оригинальное приложение RHS 1.3.0 (`studio.readheadsound.rhs`, Flutter) разобрано, чтобы понять API: что внутри и какие запросы — `ANALYSIS.md`.

## 2. Состояние

- Версия **1.0.0** (`versionCode 10000`), выпущена 2026-10-31: `version.json`, APK на GitHub Releases (`v1.0.0`). Пакет `com.mshar.rhstv`; compileSdk и targetSdk 36, minSdk 26.
- Git: `main`, `master`, `origin/main` и `origin/master` — на одном коммите `8b477eb` (2026-10-31). Remote `origin` — GitHub `sharginmikhail/rhs-mod`.
- Не закоммичено (2026-10-31): правка `tvclient/app/src/main/AndroidManifest.xml` — баннер, значок и подпись у активности, `LAUNCHER` вынесен в отдельный intent-filter; в корне — неотслеживаемые снимки экрана (`after_reinstall.png`, `all_apps.png` и другие).
- Не закоммичена и документация от 2026-12-08: `AGENTS.md`, `CLAUDE.md`, `GEMINI.md`, `docs/`, правка `README.md`.

## 3. Карта папки

| Путь | В git | Что |
|---|---|---|
| `tvclient/` | да | исходный код приложения (Gradle-проект); пакеты и файлы — раздел «Структура репозитория» в `README.md` |
| `tvclient/app/src/test/` | да | юнит-тесты: `RetryTest`, `SearchIndexTest`, `SmartTest`, `VoiceParserTest` |
| `README.md` | да | возможности, сборка, тесты, установка, структура |
| `ANALYSIS.md` | да | разбор оригинального RHS 1.3.0: состав, сервер и его API, модель `Video`, воспроизведение, экраны |
| `version.json` | да | манифест последней версии для автообновления: `versionCode`, `versionName`, `releaseDate`, `changelog`, `apkUrl`, `size` |
| `AGENTS.md`, `CLAUDE.md`, `GEMINI.md` | да | правила для агентов и подключение к Claude Code / Gemini CLI |
| `docs/` | да | документация: `README.md` (индекс), `architecture.md`, `api.md`, `build-and-debug.md`, `release.md`, `conventions.md`, `known-issues.md`, `testing.md`, `history.md` (журнал) |
| `apk/` | нет | старые сборки `RHS-MY-0.1` … `0.8.1` (2026-10-21) |
| `original/rhs.apk` | нет | оригинальное приложение RHS (73 МБ) |
| `extracted/` | нет | распакованные ресурсы оригинала (логотип, иконки, шрифты, звуки) |
| `java_src/` | нет | Java-часть оригинала после jadx |
| `dart_asm/`, `dart_files.txt` | нет | Dart-часть оригинала, восстановленная blutter (ассемблер ARM64 с именами) |
| `shots/` | нет | 135 снимков экрана оригинала (2026-10-21) |
| `tools/` | нет | jadx и вспомогательные скрипты (`run_blutter.sh`, `tv.sh`, `adbkey-fp.sh` и др.) |
| `jadx.log`, `*.png` в корне | нет | лог jadx и снимки экрана |

Отдельно лежит `C:\Users\mshar\projects\rhs` (не git, 2026-10-21) — ещё один разбор оригинального `rhs.apk`: `apktool/`, `blutter/`, `jadx/`, `notes/` (дампы строк и списки файлов).

## 4. Сборка, тесты, установка

```bash
cd tvclient
./gradlew assembleDebug    # tvclient/app/build/outputs/apk/debug/app-debug.apk
./gradlew test             # юнит-тесты
```

Нужны JDK 17+ и Android SDK. Установка на приставку — `adb connect <IP>:5555`, затем `adb install -r …` (раздел «Сборка и установка» в `README.md`).

## 5. Выпуск версии и автообновление

`Updater.kt` (`GITHUB_REPO = "sharginmikhail/rhs-mod"`) читает `version.json` по адресу `https://raw.githubusercontent.com/sharginmikhail/rhs-mod/master/version.json` и использует API последнего релиза GitHub; APK берётся по `apkUrl`. Для 1.0.0: `versionCode` в `tvclient/app/build.gradle.kts` и в `version.json` совпадают (10000) — это исправлено коммитом `273a3fb` вместе с ошибкой 404 обновлятора.

## 6. Правила для агентов

1. **Отвечать Михаилу по-русски.**
2. **Секреты:** URL git-remote на компьютере Михаила содержит токен GitHub — при выводе `git remote -v` маскировать. `local.properties`, `keystore.properties`, `*.jks`, `*.keystore` в `.gitignore` — не коммитить и не выводить.
3. **Артефакты разбора оригинала в git не класть** (`apk/`, `original/`, `extracted/`, `java_src/`, `dart_asm/`, `shots/`, `tools/` — в `.gitignore`).
4. **На приставку ничего не ставить без явного разрешения Михаила** — его общее правило для телевизора (так же записано в документации Lumera TV).
5. **Не откатывать чужие незакоммиченные правки** (сейчас — `AndroidManifest.xml`), пока Михаил не скажет.

## 7. Главные грабли

- **Обновлятор смотрит в ветку `master`**, а работа идёт в `main`. Новый `version.json`, не попавший в `master` на GitHub, приставки не увидят.
- **`versionCode` в `build.gradle.kts` и в `version.json` должны совпадать**, иначе обновлятор неверно сравнивает версии (исправлялось коммитом `273a3fb`).
- **`launchMode="singleTask"` и `onNewIntent`** в `MainActivity` нужны, чтобы задача не «замерзала» (коммит `8b477eb`).
- **Без токена сервер RHS на всё отвечает 401** `{"message":"Unauthenticated"}`; заголовки и вход — в `ANALYSIS.md`.
- **403 — это DDoS-Guard, а не приложение и не РКН.** Ответ приходит HTML-страницей (`geoblocked.css`), а не JSON: сервер блокирует IP, с которого идёт запрос. На домашнем роутере домен выведен из VPN исключением `$splitDirect redheadsound.studio` (2026-12-13); проверка — `curl` к `api/video/main` напрямую и через туннель, подробности в `README.md` и `docs/history.md`.
- **Dart-часть оригинала обратно в исходники не собирается**: AOT-код можно только читать.

## 8. Где подробности

| Файл | О чём |
|---|---|
| `README.md` | возможности, сборка, тесты, установка, структура кода |
| `ANALYSIS.md` | API сервера RHS и устройство оригинального приложения |
| `docs/README.md` | индекс документации и порядок чтения |
| `docs/architecture.md` | слои, навигация, потоки данных, кэш, плеер |
| `docs/api.md` | эндпоинты, вход, модель `Video`, ошибки, кэш |
| `docs/build-and-debug.md` | сборка, adb, логи, debug-каналы, поломки |
| `docs/release.md` | выпуск версии, `version.json`, ветка `master`, откат |
| `docs/conventions.md` | стиль кода, сеть, логи, UI для ТВ, git |
| `docs/known-issues.md` | грабли и открытые долги |
| `docs/testing.md` | тесты: что покрыто и как проверять |
| `docs/history.md` | журнал работ с датами |
