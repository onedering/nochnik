# История изменений

## [1.12.0-001](https://github.com/onedering/torsher-touch/releases/tag/v1.12.0-001) · 24 декабря 2026

### Русский

- **Torsher 1.12.0.** Оба приложения показывают раздел «Сейчас загружается», когда сервер возвращает активные загрузки для выбранного профиля.
- **Главное и «Что посмотреть» на ТВ.** Стрелками и кнопкой «ОК» переключайся между продолжением просмотра, подборками и рекомендациями. Повторное нажатие «ОК» на «Главном» обновляет три жанровые подборки. Полная витрина доступна в соседней вкладке.
- **Touch TV и HyperHDR.** На главной нажми «Меню» или «Назад», выбери HyperHDR, введи частный IPv4 и проверь связь. Включи отправку и сохрани настройки. Во время просмотра плеер передаёт уменьшенные кадры без звука. Пауза и выход останавливают передачу.
- **Локальная сеть.** Подсветка выключена по умолчанию. Настройка общая для всех аккаунтов на ТВ. Используй доверенную сеть с доступным JSON API на TCP 19444. Кадры передаются без шифрования. Приоритет 150 должен быть свободен.
- **Обновление.** Установи APK своей платформы поверх 1.11.0-002 или 1.11.0-003. Проверены протокол HyperHDR и захват тестового кадра на Android. Работу подсветки с конкретным телевизором и его декодером ещё нужно подтвердить.

### English

- **Torsher 1.12.0.** Both clients show a localized “Downloading now” row when the server returns active downloads for the current profile.
- **Home and What to watch on TV.** Use the remote to resume a title, browse three random genre collections, or get recommendations. Select Home again to shuffle the collections. The full server interface remains available in a separate tab.
- **Touch TV and HyperHDR.** Press Menu or Back on the home screen, choose HyperHDR, enter a private IPv4 address and test the connection. Enable sharing and save. The player sends downscaled video frames without audio during playback. Pausing or leaving the app stops sharing.
- **Local network.** Lighting is off by default. All accounts on the TV share this setting. Use a trusted network with the JSON API available on TCP 19444. Frames are unencrypted. Reserve priority 150 for Touch TV.
- **Update.** Install the matching APK over 1.11.0-002 or 1.11.0-003. Tests cover the HyperHDR protocol and synthetic frame capture on Android. Lighting on a physical TV still needs verification with its video decoder.

## [1.11.0-003](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-003) · 24 декабря 2026

### Русский

- **Android TV.** Отключили системную рамку фокуса вокруг прозрачной витрины на Android 8 и новее. Такая рамка могла оставаться поверх фильма после скрытия кнопок. Подсветка выбранной кнопки и навигация пультом сохранены.
- **Обновление.** Установи Torsher-Touch-TV поверх версии 002. Для телефона и планшета поведение не изменилось. Проверили обновление и навигацию на эмуляторе Android 15. Исчезновение линии на конкретном телевизоре ещё нужно подтвердить.

### English

- **Android TV.** Disabled the system focus outline around the transparent WebView on Android 8 and later. It could remain over the video after playback controls disappeared. Individual buttons still show focus when using the remote.
- **Update.** Install Torsher-Touch-TV over build 002. Phone and tablet behavior is unchanged. We tested the upgrade and remote navigation on an Android 15 emulator. The fix still needs confirmation on the affected TV.

## [1.11.0-002](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-002) · 21 декабря 2026

### Русский

- **Английский язык.** На телефоне и планшете открой «Профиль → Настройки → Язык», на Touch TV выбери «Меню → Язык». Настройка действует на этом устройстве. Обновлены каталог, подбор, списки, импорт оценок и меню ТВ.
- **Каталог.** При выборе English Touch запрашивает английские метаданные. В автоматическом режиме сохраняется язык профиля для каталога. У серверной витрины и админки свои настройки языка.
- **Трейлеры.** В английском интерфейсе при наличии личного ключа TMDB первым открывается официальный трейлер на английском в YouTube. Если ключа или ролика нет, откроется страница видео на TMDB. Штатный Torsher 1.11.0 менять не нужно.

### English

- **English is now available.** Open Profile → Settings → Language on phones and tablets, or Menu → Language on Touch TV. The setting is local to this device. The catalog, picks, lists, ratings import and TV menu now follow your selection.
- **Catalog language.** Select English to request English metadata. Use device language keeps your profile’s metadata preference. The server interface and control panel have separate language controls.
- **Trailers.** With a personal TMDB key, English mode looks for official English trailers on YouTube first. Without a key or a matching trailer, Touch opens the title’s videos on TMDB. No changes to Torsher 1.11.0 are required.

## [1.11.0-001](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-001) · 21 декабря 2026

### Русский

- **Аккаунты на телефоне, планшете и ТВ.** При запуске можно выбрать сохранённый вход или назначить его по умолчанию. Смена доступна в профиле телефона и в меню Touch на ТВ. Каждому дополнительному аккаунту нужен отдельный вход и WebView с поддержкой нескольких профилей. На общем устройстве любой пользователь может выбрать сохранённый аккаунт.
- **Восстановление соединения.** После сна или возвращения сети главная проверяет текущий профиль. При кратком обрыве загруженная лента остаётся на экране. Если доступ действительно истёк, входом управляет Torsher.
- **Обложки и карточки.** Размер изображения выбирается под экран. Повторное открытие использует кэш. Для готовой карточки убрана обязательная пауза перед следующей проверкой.
- **Плеер.** Уменьшен целевой объём предварительного чтения на устройствах с небольшой памятью. При ошибке инициализации Media3 может выбрать запасной декодер. На эмуляторе HEVC 4K с глубиной 10 бит пропускал кадры, прямое воспроизведение MKV завершилось ошибкой декодера. Проверка 4K на физическом устройстве остаётся открытой.
- **Обновление с 1.11.0.** На телефоне открой «Профиль → О программе → Все выпуски». Старый клиент пропускает новый формат тегов. Установи нужный APK поверх текущего. Подпись GitHub сохранена, `001` обозначает номер сборки Touch для базы Torsher 1.11.0.

### English

- **Accounts on phones, tablets and TV.** Choose an account at startup or set a default. Switch in Profile on mobile or the Touch menu on TV. Each additional account needs a separate sign-in and multi-profile WebView support. Anyone with access to a shared device can select a saved account.
- **Connection recovery.** Home checks the active profile on resume and when the network returns. Brief outages keep the loaded feed visible. Torsher handles sign-in when a session has expired.
- **Artwork and details.** The app requests an image sized for its destination, reuses cached artwork and checks for ready title pages sooner.
- **Playback.** Devices with small heaps have a lower read-ahead target. Media3 can try an alternative decoder if initialization fails. The emulator dropped frames with 10-bit HEVC 4K and its decoder failed on direct MKV playback. Physical 4K playback still needs testing.
- **Updating from 1.11.0.** Open Profile → About → All releases on mobile. The old update checker skips numbered tags. Install the matching APK over the existing app. The GitHub signing certificate is unchanged. `001` is the Touch build number for Torsher 1.11.0.

## [1.11.0](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0) · 21 декабря 2026

### Русский

- **Обновление с Preview 10.** Установи APK своего устройства поверх предыдущей версии. Для телефона и планшета выбери Torsher-Touch, для Android TV выбери Torsher-Touch-TV. У обоих пакетов сохранены прежние тестовые сертификаты. Это первый обычный выпуск Touch для GitHub. Проверка обновлений в нём предлагает только стабильные версии.
- **Главная на телефоне и планшете.** Нажми «Главное» внизу, повторно коснись активной вкладки вверху или потяни ленту вниз от начала. Верхняя карточка сменится. К основным рядам добавляются до трёх жанровых подборок без повторов из этих рядов. В библиотеке перемешиваются доступные тайтлы, в каталоге появился выбор жанра.
- **Подбор.** Свайп вправо возвращает назад, влево ведёт вперёд по последним 15 карточкам. Новый вариант появляется в конце истории. Пока он загружается, предыдущая карточка остаётся на экране. Уменьшили мерцание при появлении обложки.
- **Плеер на телефоне и планшете.** В меню «•••» выбери «Вписать», «Заполнить» с обрезкой краёв или «Растянуть» на весь экран. «Статистика» показывает буфер, первый кадр, остановки, разрешение и пропуски кадров. Техническую сводку можно скопировать без названия видео и адреса сервера.
- **Восстановление.** Кнопка «Повторить» заново загружает главную с проверкой профиля. При истёкшей сессии владельца приложение пробует обновить её через Torsher. При возврате в приложение раздел с ошибкой повторяет запрос. Обновили адаптивный значок для одноцветных тем Android.

### English

- **Updating from Preview 10.** Install Torsher-Touch on phones and tablets or Torsher-Touch-TV on Android TV over the previous version. Both packages retain their existing test certificates. This is the first stable GitHub release of Touch. Its update checker offers stable releases only.
- **Home on mobile.** Tap Home in the bottom bar, tap the active top tab again or pull down at the top of the feed. The featured title changes and up to three genre collections complement the server rows without repeating their titles. Library shuffles available titles and Catalog now has genre filters.
- **Discover.** Swipe right to go back and left to move forward through the last 15 cards. New picks appear at the end of the history. The current card stays visible until its replacement arrives, with less flicker as artwork loads.
- **Mobile player.** Open the three-dot menu to fit, fill with cropping or stretch to the full screen. Stats shows buffer depth, first frame time, stalls, resolution and dropped frames. Copy a technical summary without the video title or server address.
- **Recovery.** Retry fetches fresh Home rows and verifies the profile. Touch attempts to renew expired owner sessions through Torsher. Returning to a failed Home section retries the request. The adaptive launcher icon now preserves the play symbol in Android themed icons.

## [1.11.0 Preview 10](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.10) · 21 декабря 2026

### Русский

- **Телефон и планшет.** Верхние вкладки теперь перелистываются за пальцем. При коротком движении страница возвращается на место. Нажатие на вкладку плавно переносит к выбранному разделу. В «Подборе» смахни карточку влево для нового варианта, вправо для возврата к предыдущему. Приложение готовит до двух вариантов заранее. Во время ожидания заглушка сохраняет размер карточки.
- **Управление видео.** В полноэкранном плеере скрывается нижняя системная полоска. Исправили положение кнопок при исчезновении панели и выровняли метку перемотки. Касание фона после меню переключает видимость управления. При уходе на домашний экран играющее видео переходит в «Картинку в картинке», если Android разрешает этот режим.
- **Жесты по желанию.** В разделе «Профиль → Настройки → Плеер» включи свайпы вверх и вниз. Слева меняется громкость мультимедиа, справа яркость окна плеера. По умолчанию жесты выключены.
- **Плеер на Android и Android TV.** При временных сетевых ошибках плеер повторяет загрузку видео и сегментов HLS в текущем сеансе. В диагностике отдельно видно, сколько занял переход к нужному кадру после перемотки.
- **Обновление.** Установи мобильный APK или APK с пометкой TV поверх предыдущей Preview той же платформы. Подпись сохранена. Нужен сервер Torsher 1.11.0.
- **Проверки.** На эмуляторе проверили восстановление после четырёх ответов HTTP 503, переход в мини-окно при воспроизведении и обычное сворачивание на паузе. Воспроизведение 4K с сервера, обрыв Wi-Fi и режим «Картинка в картинке» на физических устройствах ещё предстоит проверить.

### English

- **Phones and tablets.** Swipe between the top tabs to move the page with your finger. A short drag snaps back. Tapping a tab smoothly slides to the selected section. In Picks, swipe left for a new suggestion and right to revisit the previous one. Touch prepares up to two suggestions ahead and reserves the card area while loading.
- **Mobile video controls.** Full-screen video hides the navigation bar. Transport buttons stay centered while fading out and the seek handle lines up with progress. Tapping the background after closing a menu toggles controls. Going Home during playback enters picture-in-picture when allowed by Android.
- **Optional gestures.** Enable vertical swipes under Profile → Settings → Player. Swipe on the left to change media volume or on the right to adjust brightness for this player window. Gestures are off by default.
- **Android and Android TV playback.** The player retries video and HLS segment downloads in the current session after temporary network failures. Diagnostics now report how long it takes to reach the requested frame after a seek.
- **Updating.** Install the mobile APK or the APK marked TV over the previous Preview for the same platform. The signing certificate is unchanged. Requires Torsher server 1.11.0.
- **Testing.** Emulator tests confirmed recovery after four consecutive HTTP 503 responses, automatic picture-in-picture during playback and normal backgrounding when paused. Streaming 4K from the server, Wi-Fi interruptions and picture-in-picture still need testing on physical devices.

## [1.11.0 Preview 9](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.9) · 21 декабря 2026

- **Телефон и планшет** · установи `Torsher-Touch-1.11.0-preview9.apk` поверх предыдущей мобильной Preview. В «Подборе» свайп вправо по большой карточке даёт новый вариант, влево возвращает предыдущий. Остальные рекомендации и похожие тайтлы можно листать вниз плитками.
- Подсказки для кнопки OK скрыты на мобильных устройствах, в том числе в списке «Все серии». Тема, витрина сервера, трейлеры и импорт оценок теперь в разделе **Профиль → Настройки**.
- **Android TV** · `Torsher-Touch-TV-1.11.0-preview9.apk` обновляет Touch TV отдельно от официального клиента. Подсказки для пульта сохранены.
- Политика конфиденциальности открывается без сети из раздела «О программе» и меню Touch TV. Ограничен доступ WebView к локальным файлам. Для диагностики плеера добавлены локальные замеры времени запуска и буферизации.
- Обе сборки используют прежнюю тестовую подпись Preview и рассчитаны на Torsher 1.11.0. Интерфейс проверен на эмуляторах. Воспроизведение 4K с сервера и управление физическим пультом ещё предстоит проверить.

## [1.11.0 Preview 8](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.8) · 21 декабря 2026

- **Телефон и планшет** · `Torsher-Touch-1.11.0-preview8.apk` устанавливается поверх прежней мобильной Preview. Нужен сервер Torsher 1.11.0.
- **Android TV** · `Torsher-Touch-TV-1.11.0-preview8.apk` работает рядом с официальным клиентом. На главной нажми «Меню» или «Назад» для подбора. В карточке кнопка «Меню» открывает трейлер.
- Подбор сразу предлагает тайтл. Рекомендации учитывают оценки, восемь последних тайтлов и историю профиля. Добавлены светлая тема, списки из профиля и дисковый кэш обложек.
- Касание изображения в карточке открывает ролики на TMDB. Для перехода к трейлеру на YouTube можно добавить личный ключ TMDB на устройстве.
- Исправлено открытие первой карточки после запуска. Обновлены переподключение к серверу, меню плеера и обработка смены видео. Встроенные субтитры по умолчанию отключены.
- Владелец сервера может [перенести оценки из CSV Кинопоиска](https://github.com/onedering/torsher-touch/tree/v1.11.0-preview.8#перенос-оценок). Перед записью есть сверка. Прежние оценки сохраняются. Torsher помечает оценённые фильмы просмотренными и убирает их из «Буду смотреть».
- Обе сборки предварительные. Проверены на эмуляторах Android 15. Реальный пульт, воспроизведение 4K с сервера и импорт личной истории ещё требуют проверки.

## [1.11.0 Preview 6](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.6) · 21 декабря 2026

- Плеер в обеих ориентациях. Касание видео показывает или скрывает управление. Двойное касание слева и справа перематывает на 10 секунд. Пауза включается кнопкой.
- При новом запуске Touch запрашивает воспроизведение без субтитров. Дорожку можно включить вручную. Решение о прямом воспроизведении принимает Torsher с учётом возможностей устройства.
- Из нативного каталога сразу открывается полная карточка сервера. Описание развёрнуто. Улучшены экраны раздач, настроек плеера и подключения сервера.
- «Назад» возвращает к предыдущей вкладке. Добавлены уменьшенные обложки, плавное обновление изображений и ограниченные повторы чтения профиля после обрыва связи.
- Нужен Torsher 1.11.0. Сборка для проверки на телефоне и планшете. Устанавливается поверх Preview 5.

## [1.11.0 Preview 5](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.5) · 21 декабря 2026

- Первые нативные экраны каталога на Jetpack Compose. Главная, поиск, карточка, подбор, «Продолжить» и список на будущее обращаются к API сервера.
- Сохранение позиции списков, кэш рядов главной и обложек в памяти, переход к полному интерфейсу сервера для дополнительных действий.
- Встроенная панель получила строку с адресом сервера и возвратом в профиль. Привязка, источники и управление воспроизведением ещё используют веб-клиент Torsher.

## [1.11.0 Preview 4](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.4) · 21 декабря 2026

- Сохранённые серверы, раздел «О программе» и ручная проверка версий через GitHub Releases.
- В меню плеера добавлен режим Android «Картинка в картинке». Плавающая кнопка заменена кнопкой в верхней панели плеера.
- Меню действий с фильмом открывается снизу. В нём появились значки, подсветка выбранного и кнопка закрытия.
- В портретном плеере появились кнопки паузы и перемотки на 10 секунд. Системная навигация доступна и при просмотре.
- Верхние разделы переключаются свайпом. В поиске клавиатура открывается по касанию поля.
- Строка состояния в каталоге, однотипные подписи вкладок и короткое название «Подбор».
- Управление сервером встроено в профиль. Добавлены счётчик просмотренного и оценка времени по дневнику.
- Верхние разделы реагируют на касания без синей подсветки. При запуске запоминается последний выбранный раздел.
- Повтор запроса профиля при временном сбое сети и запасной переход на главную из карточки.
- Результат подбора появляется без прокрутки. Список жанров хранится в памяти пять минут.

## [1.11.0 Preview 3](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.3) · 21 декабря 2026

- Пять равных вкладок и отдельный профиль с именем зрителя, библиотекой и панелью управления.
- Полноэкранный режим, чёрный фон, шрифт Onest и золотые акценты Torsher.
- Подборка по истории под случайным выбором. Вкладка «Плеер» открывает «Продолжить».
- Исправлены возврат из поиска, переключение разделов «Моё» и перенос метаданных в портретном режиме.
- Добавлены предварительное декодирование и повторная загрузка постеров с сервера при сбоях.

## [1.11.0 Preview 2](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.2) · 20 декабря 2026

- Поворот экрана без принудительного перехода в альбомный режим и пересчёт размера видео.
- Нижние вкладки, мобильный поиск, крупные карточки, прокрутка рядов и фильтров.
- «Что посмотреть» с подбором по формату, жанру, десятилетию и рейтингу TMDB.
- Панель управления и выбор профиля в разделе «Ещё».

## [1.11.0 Preview 1](https://github.com/onedering/torsher-touch/releases/tag/v1.11.0-preview.1) · 20 декабря 2026

Первая тестовая сборка Torsher Touch на базе Torsher 1.11.0.

- Подключение к серверу с сохранением адреса.
- Перетаскиваемое меню для навигации и управления воспроизведением.
- Горизонтальные свайпы по рядам карточек.
- Воспроизведение через Media3.
- Встроенная панель управления с выбором одного файла через Android.

Сборка подписана тестовым ключом. Перед обновлением проверь совместимость подписей. Внешние ссылки и скачивание файлов из панели пока недоступны.
