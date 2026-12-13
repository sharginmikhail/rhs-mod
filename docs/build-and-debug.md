# Сборка и отладка

Состояние на 2026-12-13.

## Что нужно

- **JDK 17** — путь прописан в `tvclient/gradle.properties` (`org.gradle.java.home=C:/Program Files/Microsoft/jdk-17.0.20.101-hotspot`). Другая машина — поправьте строку или переопределите `JAVA_HOME`.
- **Android SDK** с `compileSdk 36` (обычно `C:\Users\mshar\android-sdk`).
- Gradle-обёртка 8.14.1, AGP 8.11.1, Kotlin 2.2.21 — всё уже в репозитории, ставить Gradle отдельно не нужно.

## Команды

```bash
cd tvclient
./gradlew assembleDebug      # tvclient/app/build/outputs/apk/debug/app-debug.apk
./gradlew test               # 22 юнит-теста, JVM
./gradlew assembleRelease    # подписанный APK, если есть keystore.properties и rhsmy.jks
```

Подпись и ключ Gemini лежат вне git и без них сборка всё равно проходит:

- `tvclient/keystore.properties` + `tvclient/rhsmy.jks` — личный ключ. Он же подставляет подпись в **debug**, поэтому отладочная сборка ставится поверх релизной и сохраняет логин.
- `tvclient/local.properties` → `gemini_api_key=...` → `BuildConfig.GEMINI_KEY`. Пустой ключ выключает разбор свободных фраз (`Assistant.enabled == false`), остальное работает.

## Приставка

```bash
ADB=~/android-sdk/platform-tools/adb.exe      # adb не в PATH на этой машине
$ADB connect <IP>:5555                         # адрес по DHCP, меняется
$ADB devices -l                                # model:Google_TV_Streamer — это она
$ADB install -r tvclient/app/build/outputs/apk/debug/app-debug.apk
$ADB shell monkey -p com.mshar.rhstv -c android.intent.category.LEANBACK_LAUNCHER 1
```

- Адрес приставки берётся по DHCP и уже менялся (был `192.168.89.234`, `192.168.89.249`, на 2026-12-13 — `192.168.89.229`). Если `connect` даёт 10060 — ищите заново сканом подсети по порту 5555, а не верьте старому адресу.
- `adb exec-out screencap -p > ~/temp/shot.png` — только в домашний каталог, не в `/tmp`.
- **Скриншот чёрный, если играет DRM-видео**: `feature-secure-playback=1`, `c2.mtk.avc.decoder.secure` — защищённая поверхность не попадает в снимок. Это не зависание.
- Пульт: `input keyevent 19/20/21/22` (вверх/вниз/влево/вправо), `23` — OK, `4` — назад. `input tap` на этой приставке бесполезен: тачскрина нет.

## Логи

Тег `RhsApi` пишет **каждый** запрос: код, миллисекунды, путь и тело ответа (до 4000 символов; поля `token`, `email`, `phone` и подобные заменяются на `…`, тело `login` не пишется вовсе).

```bash
$ADB logcat -d -t 400 -b main RhsApi:D | tail -30     # узкий срез, без -t буфер может читаться минутами
$ADB logcat -d -t 400 RhsRec:D                        # уровень микрофона
```

Теги: `RhsApi`, `RhsTvChannels`, `RhsUpdater`, `RhsRec`, `RhsPlayer`.

## Отладка без пульта (debug-сборка)

```bash
$ADB shell am broadcast -a com.mshar.rhstv.DEBUG_VOICE --es text "пауза"
$ADB shell am broadcast -a com.mshar.rhstv.DEBUG_REC --ei ms 5000        # cache/rec.wav + rms в лог
$ADB shell am broadcast -a com.mshar.rhstv.DEBUG_PLAY --el id 1681      # открыть плеер
$ADB shell am broadcast -a com.mshar.rhstv.DEBUG_QUIET --ez on true     # не отправлять прогресс
```

## Типовые поломки

| Симптом | Причина и что делать |
|---|---|
| `The daemon has terminated unexpectedly on startup attempt #1` | Gradle взял не тот JDK. Проверьте `org.gradle.java.home` и `JAVA_HOME` (нужен 17) |
| `adb: command not found` | adb не в PATH; полный путь `~/android-sdk/platform-tools/adb.exe` |
| `adb pull ~/...` пишет «1 file pulled», а файла нет | MSYS-путь не переводится для нативного adb; передавайте `C:/Users/...` |
| Изменение не видно на приставке | Сборка старше правки или APK не переустановлен. Сверьте mtime APK и переустановите; проверьте, что строка попала в dex: `python -c "import zipfile;z=zipfile.ZipFile('app/build/outputs/apk/debug/app-debug.apk');print(any('СТРОКА'.encode() in z.read(n) for n in z.namelist() if n.endswith('.dex')))"` |
| Установка поверх падает с `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Подпись не совпала (нет `keystore.properties`). Удалять приложение — крайняя мера, потеряется логин |
| `Ошибка сервера 403` на всех экранах | Заблокирован IP (DDoS-Guard), а не сборка — см. «Диагностика» в `../README.md` |
| Главная пустая, строк нет | Смотрите `RhsApi` в логе: 401 → разлогин, таймауты → сеть, 403 → блокировка IP |

## CI (GitHub Actions)

`.github/workflows/android.yml` — на push в `main`/`master` и на pull request: JDK 17 (temurin), установка `platforms;android-36` и `build-tools;36.0.0`, затем `./gradlew test assembleDebug`; APK выгружается артефактом `app-debug`. Проверено: прогон `49156523032` на коммите `ca3daac` — все шаги успешны.

Грабли, на которых CI уже падал:

- **`android-actions/setup-android@v3` на текущем `ubuntu-latest`** падает: в образе sdkmanager новее ожидаемого, действие вызывает `sdkmanager tools` → `Failed to find package 'tools'` и завершает шаг с кодом 1. Пакеты ставятся напрямую через `sdkmanager` (он уже в PATH).
- **`gradle.properties` с Windows-путём** `org.gradle.java.home=C:/Program Files/...` ломает сборку на Linux. В CI он переопределяется флагом `-Dorg.gradle.java.home="$JAVA_HOME"`.
- **`concurrency: cancel-in-progress`** отменяет предыдущий прогон, если запушить дважды подряд; отменённый прогон в интерфейсе выглядит как неудача, хотя это не сборка.
- Release-подписи в CI нет (`keystore.properties` не коммитится), поэтому собирается только debug APK.

## Эмулятор

AVD `gtv34` (`system-images;android-34;google-tv;x86`) запускается, приложение ставится и рисует UI, но **интернета внутри нет** (нет default route, adbd без root, Wi-Fi-команды запрещены uid 2000). Для проверки вёрстки годится, для сети и плеера — нет. Образ `google-tv` только x86, а приложение ставится с `arm64-v8a`/`armeabi-v7a` — запуск идёт через ARM-трансляцию, медленно.
