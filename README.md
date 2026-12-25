# Ночник · Nightlight

[Скачать APK для Android](https://github.com/onedering/nochnik/releases/download/v0.1.0-alpha03/Nochnik-0.1.0-alpha03.apk) · [SHA-256](https://github.com/onedering/nochnik/releases/download/v0.1.0-alpha03/Nochnik-0.1.0-alpha03.sha256) · [Что изменилось](CHANGELOG.md) · [Сообщить об ошибке](https://github.com/onedering/nochnik/issues/new/choose)

«Ночник» ищет и воспроизводит видео на самом Android-устройстве. Для просмотра можно также подключить домашний сервер Torsher.

Standalone Android player built on [Torsher Touch](https://github.com/onedering/torsher-touch). Open a torrent or magnet link locally, set up TMDB and RuTracker for discovery, or connect to a Torsher server. [Download the alpha](https://github.com/onedering/nochnik/releases/tag/v0.1.0-alpha03).

**Перед установкой.** Это тестовая версия с тестовой подписью. Оставь место под выбранный файл целиком и ещё 512 МиБ. Позиция просмотра сохраняется для видео из каталога. Сам файл удаляется при закрытии сеанса. Для проверки на физическом телефоне начни с короткого ролика.

- **На телефоне.** Введи ключ или токен TMDB и нажми «Сохранить только TMDB». Для поиска раздач в приложении добавь данные входа RuTracker.org. Найди фильм или сериал в каталоге, открой карточку, выбери раздачу и видео. Можно также открыть файл `.torrent` или magnet-ссылку без настройки каталога.
- **На сервере.** В профиле нажми «Подключить Torsher» и введи адрес. Серверный клиент использует собственные профили и источники. Личные ключи автономного режима для него не нужны.

**Если RuTracker запросил проверку**, нажми «Войти в RuTracker в браузере», пройди проверку в браузере и скачай файл раздачи. Вернись в приложение и нажми «Открыть .torrent». Вход в браузере действует только там. При отдельном сохранении TMDB уже сохранённые настройки трекера не изменятся.

При прямом обмене участники видят IP-адрес, телефон принимает и отдаёт фрагменты. Используй материалы, на распространение которых есть разрешение.

**0.1.0-alpha03** · Android 8+ · ARM64, ARMv7, x86-64 · Русский и английский · Графит и OLED

<p>
  <img src="docs/screens/graphite.png" width="246" alt="Главная в графитовой теме">
  <img src="docs/screens/oled.png" width="246" alt="Главная в теме OLED">
</p>

| Вкладка | Действия на телефоне |
|---|---|
| Главное | Фильмы, сериалы, библиотека, каталог и продолжение просмотра |
| Подбор | Настроить формат, жанр, год и рейтинг, листать карточки в обе стороны и смотреть рекомендации по истории |
| Плеер | Открыть локальный файл .torrent или вставить magnet-ссылку |
| Поиск | Найти тайтл в TMDB и посмотреть доступные раздачи RuTracker |
| Профиль | Открыть списки и статистику, выбрать язык, тему и жесты, подключить сервер |

Чтобы продолжить просмотр, открой карточку, выбери ту же раздачу и тот же файл. Позиция хранится для последнего файла тайтла. Для файлов и magnet-ссылок, открытых вручную, привязки к карточке нет. Двойное касание края видео перематывает на 10 секунд. В профиле можно включить вертикальные жесты громкости слева и яркости справа.

Это самостоятельный форк [Torsher Touch](https://github.com/onedering/torsher-touch/tree/3fc47e0d61088338e8fb2ff475715d4915ccea12). Модуль `:nochnik` устанавливается рядом с Touch. Библиотека `:touchclient` использует код и ресурсы исходного мобильного модуля `:app`. Автономный интерфейс использует Compose, Media3, libtorrent4j, jsoup и шрифт Onest.

This product uses the TMDB API but is not endorsed or certified by TMDB.

[Архитектура и ограничения](docs/nochnik.md) · [Приватность](PRIVACY.md) · [Лицензия AGPL-3.0](LICENSE) · [Сторонние компоненты](nochnik/src/main/assets/licenses/)

## Сборка

Для сборки нужны JDK 21, Android SDK 37.2 и Build Tools 37.0.0.

```sh
./gradlew :nochnik:testDebugUnitTest :nochnik:lintDebug :nochnik:assembleDebug
./gradlew :nochnik:connectedDebugAndroidTest
```

Вторая команда требует подключённый эмулятор или тестовое устройство. Тест использует двух локальных участников обмена на одном устройстве. APK находится в `nochnik/build/outputs/apk/debug/nochnik-debug.apk`.

## Происхождение и лицензия

Torsher Touch основан на клиенте Android TV из [проекта Torsher](https://github.com/torsher-app/torsher/) версии 1.11.0. Адаптация от 20 и 21 декабря 2026 года включает отдельный Gradle-проект, экран подключения, сенсорное управление, панель и тесты.

Мобильные стили адаптированы из форков [konkentrate](https://github.com/konkentrate/torsher/blob/15b86f2d22fd2bf282e9e4b80e11f7958bb064be/apps/tv/src/styles/phone.css) и [Odessei](https://github.com/Odessei/torsher/blob/93774950d43745525e821771a517e3d1d50325b2/apps/tv/src/styles/phone.css) под AGPL-3.0. Серверные изменения для их использования не требуются.

Код распространяется по [GNU AGPL v3](LICENSE). При распространении APK предоставляй соответствующие исходники. [Лицензии сторонних компонентов](app/src/main/assets/licenses) входят в проект.
