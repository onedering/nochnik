# Участие в разработке

Для ошибок и предложений используй [шаблоны Issues](https://github.com/onedering/nochnik/issues/new/choose). Перед публикацией убери адрес сервера, учётные данные, коды привязки и личную информацию. Для уязвимостей действуют [отдельные рекомендации](SECURITY.md).

## Сборка

Установи JDK 21, Android SDK 37.2 и Build Tools 37.0.0. Задай ANDROID_HOME или sdk.dir в локальном файле local.properties.

```sh
git clone https://github.com/onedering/nochnik.git
cd nochnik
./gradlew :nochnik:testDebugUnitTest :nochnik:lintDebug :nochnik:assembleDebug
```

Для проверок воспроизведения запусти Android Emulator и выполни `./gradlew :nochnik:connectedDebugAndroidTest`. Тесты используют локальную раздачу. В отчёте отделяй проверки на эмуляторе от наблюдений на реальном телефоне.

## Устройство проекта

- В `:nochnik` находятся автономный интерфейс, поиск, подключение источников и плеер.
- В `:touchclient` подключены ресурсы и исходники `:app` из Torsher Touch для режима с сервером.
- [Архитектура и ограничения](docs/nochnik.md) описывают работу с файлами и кэшем.

Сопровождай изменения тестом. Перед публикацией снимков экрана убери личные данные и адреса серверов. Ключи подписи храни вне репозитория.
