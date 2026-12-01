# VK Turn Proxy

[![Core](https://img.shields.io/badge/Core-free--turn--proxy-blue?style=for-the-badge&logo=github&logoColor=white)](https://github.com/hackdiaz-dev/free-turn-proxy)
![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Material 3](https://img.shields.io/badge/Material-3-757575?style=for-the-badge&logo=materialdesign&logoColor=white)
![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)

Android-клиент для подключения к собственному VPS через TURN-инфраструктуру VK.
Приложение создаёт системный VPN-туннель, передаёт трафик через TURN и выпускает его
в интернет через ваш сервер. Для сети соединение выглядит как медиатрафик WebRTC-звонка.

> **Disclaimer:** Проект предназначен **исключительно для образовательных и исследовательских целей**.

---

## Возможности

### Управление серверами и конфигами

- **Мультисерверность** — добавление и управление несколькими серверами.
- **Клонирование конфигураций** — быстрое дублирование настроек существующих серверов.
- **Быстрое развёртывание** — установка серверной части на собственный VPS по SSH.
- **Импорт и экспорт** — обмен конфигурациями по ссылке или QR-коду, резервные копии.

### Сеть и туннелирование

- **Встроенный VPN** — `WireGuard` и `AmneziaWG` без сторонних клиентов.
- **Режимы Relay / Direct** — подключение через TURN-сервер или напрямую.
- **Локальный прокси** — работа в связке с внешними клиентами.
- **Раздельное туннелирование** — выбор приложений, трафик которых идёт через туннель.

### Интерфейс

- Kotlin + Jetpack Compose + Material 3, тёмная/светлая тема и динамические цвета.
- Плитка Quick Settings, виджет, ярлыки запуска и внешнее управление.
- Импорт подключения по `vkturn://`-ссылке и QR-коду.

---

## Требования

| Параметр | Значение |
| --- | --- |
| **ОС** | Android 7.0+ (API 24) |
| **Архитектура** | `arm64-v8a` или `armeabi-v7a` |
| **Сервер** | Собственный VPS |
| **Дополнительно** | Ссылка на звонок *(только для режима Relay; для Direct не требуется)* |

---

## Сборка

Нужны JDK 17+ и Android SDK с `compileSdk 37`.

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew :app:assembleDebug
```

Готовые APK (split по ABI): `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`
и `app-armeabi-v7a-debug.apk`.

Перед сборкой Gradle сам скачивает `freeturn.aar` (ядро + gomobile-биндинг) и
`install.sh` из релизов [free-turn-proxy](https://github.com/hackdiaz-dev/free-turn-proxy).

Полезные команды:

```bash
./gradlew :app:test          # unit-тесты
./gradlew :app:assembleRelease
./gradlew :app:assembleDebug -PfreeturnAar=local   # своё ядро из app/libs
```

Для подписи release скопируйте `keystore.properties.example` в `keystore.properties`
и заполните параметры хранилища.

### Релизы

Тег вида `v1.2.3` запускает GitHub Actions: сборку split-APK (`arm64-v8a`,
`armeabi-v7a`), публикацию в Releases и проверку обновлений в приложении.
Для workflow нужны секреты `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`; для анонса в Telegram — `TELEGRAM_BOT_TOKEN` и `TELEGRAM_CHAT_ID`.

---

## Структура проекта

```
app/src/main/java/com/vkturn/proxy/
├── data/          # конфиги, модели серверов, share-ссылки, бэкапы
├── domain/        # прокси-движок, SSH, установка сервера, обновления
├── service/       # VPN-сервис, уведомления, плитка, виджет
├── ui/            # Compose-экраны, навигация, тема
└── viewmodel/     # состояние экранов
```

Ядро подключается как `com.freeturn.core` из `freeturn.aar`; серверная установка
выполняется скриптом `install.sh` по SSH.

---

## Share-ссылки

Новый формат — `vkturn://base64url(JSON)`. Ссылки старого формата `freeturn://`
по-прежнему принимаются при импорте, чтобы не ломать совместимость.

---

## Происхождение и благодарности

Проект основан на **FreeTurn 5.4.0** ([hackdiaz-dev/turn-proxy-android](https://github.com/hackdiaz-dev/turn-proxy-android), GPL-3.0).
Исходный код, дизайн и значительная часть логики — работа авторов и участников FreeTurn.

- **[hackdiaz-dev](https://github.com/hackdiaz-dev/turn-proxy-android)** — оригинальный Android-клиент `turn-proxy-android` и ядро `free-turn-proxy`.
- **[amurcanov](https://github.com/amurcanov/csqtt)** — проект `csqtt`.
- **[SpaceNeuroX](https://github.com/SpaceNeuroX/proxy-turn-vk-android)** — проект `proxy-turn-vk-android`.
- **[cacggghp](https://github.com/cacggghp/vk-turn-proxy)** — оригинальное ядро `vk-turn-proxy`.

Изменения VK Turn Proxy относительно основы перечислены в [CHANGELOG.md](CHANGELOG.md).

## Лицензия

[GPL-3.0](LICENSE). При распространении производных сборок сохраняйте уведомления
об авторстве и открытый исходный код.
