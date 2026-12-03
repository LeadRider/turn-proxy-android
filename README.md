# VK Turn Proxy

<div align="center">

[![Core](https://img.shields.io/badge/Core-free--turn--proxy-blue?style=for-the-badge&logo=github&logoColor=white)](https://github.com/LeadRider/free-turn-proxy)
![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Material 3](https://img.shields.io/badge/Material-3-757575?style=for-the-badge&logo=materialdesign&logoColor=white)
![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)

<br>

![VK Turn Proxy: подключение, серверы, раздельное туннелирование и настройка](banner.png)

</div>

> **Disclaimer:** Проект предназначен **исключительно для образовательных и исследовательских целей**.

---

## Возможности

### Управление серверами и конфигами
* **Мультисерверность** - добавление и управление несколькими серверами.
* **Клонирование конфигураций** - быстрое дублирование настроек существующих серверов.
* **Быстрое развертывание** - удобная установка на собственный VPS.
* **Импорт и экспорт** - обмен конфигурациями, импорт по ссылке или QR-коду, а также резервное копирование (бэкапы).

### Сеть и туннелирование
* **Встроенный VPN** - поддержка протоколов `WireGuard`, `AmneziaWG` и `Hysteria2` без установки сторонних клиентов.
* **Режимы Relay / Direct** - гибкое подключение через TURN-сервер или напрямую.
* **Локальный прокси** - работа в связке с внешними клиентами.
* **Раздельное туннелирование** - выбор приложений, трафик которых пойдет через туннель.

---

## Требования

| Параметр | Значение |
| :--- | :--- |
| **ОС** | Android 7.0+ (API 24) |
| **Архитектура** | `arm64-v8a` или `armeabi-v7a` |
| **Сервер** | Собственный VPS |
| **Дополнительно** | Ссылка на звонок *(только для режима Relay; для Direct не требуется)* |

---

## Сборка

Ядро подключено как git submodule `core/` ([LeadRider/free-turn-proxy](https://github.com/LeadRider/free-turn-proxy), ветка `master`) и собирается из исходников через `gomobile`.

```bash
git clone --recurse-submodules https://github.com/LeadRider/turn-proxy-android.git
cd turn-proxy-android

# Нужны Android SDK 37, NDK 27.2.12479018 и Go (GOTOOLCHAIN=auto)
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20260821190718-4776eadac327
gomobile init

./gradlew :app:assembleDebug
```

Если репозиторий уже склонирован без submodule:

```bash
git submodule update --init core
```

Для release-сборки нужен `keystore.properties` с параметрами подписи (в git не входит).

---

## Благодарность

* **[hackdiaz-dev](https://github.com/hackdiaz-dev/turn-proxy-android)** - оригинальный проект `turn-proxy-android`
* **[amurcanov](https://github.com/amurcanov/csqtt)** - проект `csqtt`
* **[SpaceNeuroX](https://github.com/SpaceNeuroX/proxy-turn-vk-android)** - проект `proxy-turn-vk-android`
* **[cacggghp](https://github.com/cacggghp/vk-turn-proxy)** - проект `vk-turn-proxy`
