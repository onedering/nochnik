# Участие в разработке

Для ошибок и предложений используй [шаблоны Issues](https://github.com/onedering/torsher-touch/issues/new/choose). Перед публикацией убери адрес сервера, учётные данные, коды привязки и личную информацию. Для уязвимостей действуют [отдельные рекомендации](SECURITY.md).

## Сборка

Нужны JDK 21, Android SDK Platform 37.2, Build Tools 37.0.0 и Platform Tools. Задай путь к SDK через `ANDROID_HOME` или `sdk.dir` в локальном файле `local.properties`. В проект входит Gradle Wrapper.

```sh
git clone https://github.com/onedering/torsher-touch.git
cd torsher-touch
./gradlew :app:check :app:lintTvPreview :app:assemblePreview :app:assembleTvPreview
```

В Windows используй `gradlew.bat`. Мобильный APK находится в `app/build/outputs/apk/preview/app-preview.apk`, телевизионный в `app/build/outputs/apk/tvPreview/app-tvPreview.apk`. Отладка в Preview отключена. Для обновления поверх установленного приложения требуется та же подпись. Локальная сборка использует тестовый ключ среды сборки.

Для подписанной сборки `:app:assembleRelease` задай переменные `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` и `ANDROID_KEY_PASSWORD`. Храни ключ и значения переменных за пределами репозитория.

## Локальные проверки

При первом запуске Robolectric загружает среду Android 15 (API 35). Команды для целевых тестов, Chromium и контрольных замеров приведены в [AGENTS.md](AGENTS.md). Перед выпуском добавь запись в CHANGELOG.md, оба подписанных APK в downloads и две строки в конец downloads/SHA256SUMS.txt. Сначала укажи мобильный APK, затем телевизионный той же версии. Выполни `python3 tests/preview.py`. После обновления main GitHub Actions повторяет проверки и создаёт общий предварительный выпуск.

## Проверка на устройстве

Проверь сценарии, которых касается изменение.

- Привязка по коду и возврат из панели к витрине.
- Поиск кириллицей, свайпы по карточкам и вертикальная прокрутка.
- Запуск серии, звук, субтитры, пауза, перемотка и возврат после сворачивания.
- Поворот экрана, системная клавиатура и выбор файла в панели.
- Повторный запуск и смена адреса сервера.

## Pull request

Опиши проблему, изменения и результат проверки. Укажи версии Android, WebView и Torsher для проверенных устройств. Если запускались только автоматические тесты, отметь это. Для изменений интерфейса пригодится снимок экрана без личных данных.

Проект распространяется по [AGPL-3.0](LICENSE). Сохраняй сведения об авторах и лицензиях сторонних компонентов.
