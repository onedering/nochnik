<div align="center">
  <img src="app/src/main/res/mipmap-xxhdpi/ic_launcher.png" width="88" height="88" alt="">
  <h1>Torsher Touch</h1>
  <p>Неофициальный клиент <a href="https://github.com/torsher-app/torsher/">Torsher</a> для Android со встроенным плеером и панелью управления.</p>
  <p>
    <a href="https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.2"><img alt="1.11.0 Preview 2" src="https://img.shields.io/badge/1.11.0-Preview%202-E8B84A"></a>
    <img alt="Android 7.0 и новее" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84">
    <a href="LICENSE"><img alt="AGPL-3.0" src="https://img.shields.io/badge/License-AGPL--3.0-576CBC"></a>
  </p>
  <p>
    <strong><a href="https://github.com/onedering/torsher-touch/releases/download/v1.11.0-preview.2/Torsher-Touch-1.11.0-preview2.apk">Скачать APK · 8,7 МиБ</a></strong> ·
    <a href="https://github.com/onedering/torsher-touch/releases/download/v1.11.0-preview.2/SHA256SUMS.txt">SHA-256</a> ·
    <a href="https://github.com/onedering/torsher-touch/releases">Все версии</a>
  </p>
</div>

> [!NOTE]
> Preview 2 подписана тестовым ключом. Автоматические тесты прошли. Проверка на реальных телефонах и планшетах пока не завершена.

## Первый запуск

Понадобятся работающий [сервер Torsher](https://github.com/torsher-app/torsher/), Android 7.0 или новее и актуальный Android System WebView. Клиент рассчитан на сервер версии 1.11.0. При обновлении с Preview 1 установи новый APK поверх предыдущего.

1. Установи APK. Приложение появится под именем **Torsher Touch** и может работать рядом с клиентом для Android TV.
2. Введи адрес сервера, например `https://media.example`, и нажми **Подключиться**. Адрес сохранится на устройстве.
3. Если на экране появился код, запомни его и открой **Ещё → Панель управления** на том же устройстве. Войди как администратор и привяжи устройство по коду.
4. Нажми **К витрине**. Открой **Поиск**, найди фильм или сериал и выбери источник.

## Управление

Витрина работает в вертикальной и горизонтальной ориентации. Внизу находятся **Главная**, **Что посмотреть**, **Поиск**, **Моё** и **Ещё**. Во время воспроизведения панель вкладок скрывается, а меню плеера открывается кнопкой **•••**.

### Что посмотреть

Выбери формат, жанр, десятилетие и минимальную оценку TMDB. Нажми **Подобрать случайно**. Приложение выбирает карточку из первых 20 страниц выдачи по популярности с заданными фильтрами. **Подобрать ещё** даёт новый выбор, **Открыть в Torsher** ведёт к карточке. Наличие источников проверяется отдельно. Подбор не учитывает историю просмотров и не запускает загрузку.

| Где | Что доступно |
| --- | --- |
| Витрина | Главная, поиск, библиотека, «Моё» и смена сервера |
| Плеер | Воспроизведение, пауза, перемотка и возврат к карточке |
| Панель управления | Настройки сервера, источники, хранилище и выбор файла с устройства |

Витрина и панель загружаются с сервера в отдельных WebView. Видео воспроизводит Android Media3. Поиск источников, загрузки и кэш остаются на сервере. В панели пока недоступны переходы на внешние сайты и скачивание файлов.

> [!IMPORTANT]
> Без указания схемы клиент использует HTTP. Для передачи пароля выбирай HTTPS. На общем устройстве выходи из панели после настройки. Смена сервера сохраняет сеанс предыдущего адреса.

## Обратная связь

- [Сообщить об ошибке](https://github.com/onedering/torsher-touch/issues/new?template=bug_report.md) или [предложить функцию](https://github.com/onedering/torsher-touch/issues/new?template=feature_request.md)
- [Собрать приложение и запустить тесты](CONTRIBUTING.md)
- [Сообщить об уязвимости](SECURITY.md)
- [История изменений](CHANGELOG.md)

## Происхождение и лицензия

Torsher Touch основан на клиенте Android TV из [проекта Torsher](https://github.com/torsher-app/torsher/) версии 1.11.0. Адаптация от 20 декабря 2026 года включает отдельный Gradle-проект, экран подключения, сенсорное управление, панель и тесты.

Мобильные стили адаптированы из форков [konkentrate](https://github.com/konkentrate/torsher/blob/15b86f2d22fd2bf282e9e4b80e11f7958bb064be/apps/tv/src/styles/phone.css) и [Odessei](https://github.com/Odessei/torsher/blob/93774950d43745525e821771a517e3d1d50325b2/apps/tv/src/styles/phone.css) под AGPL-3.0. Серверные изменения для их использования не требуются.

Код распространяется по [GNU AGPL v3](LICENSE). При распространении APK предоставляй соответствующие исходники. [Лицензии сторонних компонентов](app/src/main/assets/licenses) входят в проект.
