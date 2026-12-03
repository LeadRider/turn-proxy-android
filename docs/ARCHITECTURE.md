# Архитектура VK Turn Proxy

## Слои

```
ui/ (Compose)  ->  viewmodel/  ->  domain/  ->  data/
                        |              |
                        +--> service/ (VpnService, foreground service)
```

- **`ui/`** — экраны, навигация, тема, переиспользуемые компоненты.
- **`viewmodel/`** — состояние экранов; не содержит сетевой/VPN-логики.
- **`domain/`** — сценарии: прокси-движок, SSH, установка сервера, шаринг, бэкапы, обновления.
- **`data/`** — модели и хранилища: DataStore, JSON серверов, конфиги клиента, share-ссылки.
- **`service/`** — `VpnService`, foreground-сервис, уведомления, плитка, виджет, внешнее управление.

## Ядро

Ядро поставляется как `app/libs/freeturn.aar` (gomobile-биндинг, пакет
`com.freeturn.core.mobile`). AAR и `install.sh` скачиваются Gradle-таской
`fetchFreeturnAar` из релизов [free-turn-proxy](https://github.com/LeadRider/free-turn-proxy) (форк upstream [hackdiaz-dev/free-turn-proxy](https://github.com/hackdiaz-dev/free-turn-proxy) с Hysteria2);
версия закреплена в `gradle.properties` (`freeturnAar=4.2.1`).

`ProxyEngine` — единственное место, которое вызывает `Mobile`:

1. `newSession()` выдаёт id заявки.
2. `start(id, configJson, tun, protector)`:
   - без `tun` — прокси-режим: ядро слушает локальный SOCKS/HTTP-порт;
   - с `tun` — VPN-режим: ядро поднимает WireGuard/AmneziaWG на дескрипторе,
     полученном от `VpnService`, а сокеты релея защищаются от рекурсии через
     `Protector`.
3. `stop(id)` гасит только свою сессию; вызовы сериализованы мьютексом и
   неотменяемы, чтобы гонка «сервис умер во время старта» не оставляла живое ядро.

События ядра (логи, капча, статистика) приходят через `EventSink` в `ProxyStore`/`ProxyLog`.

## VPN-сервис

`ProxyService` наследует `VpnService` и запускается как foreground service
(`specialUse`). Он:

- строит tun-интерфейс по `TunnelSetup` из WG-конфига (`ClientConfig.WG_MTU = 1280`);
- передаёт dup fd ядру;
- держит wake lock, публикует уведомление и состояние для плитки/виджета;
- переживает смену сети через `NetworkHandoverMonitor`.

## Серверная часть

`ServerSetupRepository` подключается по SSH (JSch, host key pinning) и выполняет
`install.sh`, скачанный вместе с ядром. Скрипт умеет:

- поставить/обновить серверные компоненты (Docker или systemd);
- настроить WireGuard/AmneziaWG;
- управлять клиентами и share-доступами;
- удалить компоненты приложения.

Параметры передаются argv-строками `ServerCommand`; чувствительные флаги
маскируются в логах (`CoreCommand.redact`).

## Хранение данных

- Настройки — `DataStore Preferences` (`AppPreferences`).
- Серверы — JSON-модель `Server`/`ServerOpts`/`ClientConfig`.
- Бэкапы — `BackupManager`: JSON, опционально AES-256-GCM с PBKDF2-SHA256.
  Магия `freeturn-backup` сохранена для совместимости со старыми бэкапами.

## Share-ссылки

`FreeturnLink` кодирует `vkturn://base64url(JSON)` (порядок ключей повторяет
Go `json.Marshal`). При импорте принимаются и старые `freeturn://`-ссылки.
Манифест регистрирует обе схемы.

## Что нельзя переименовывать без миграции

Это контракты с ядром/сервером, а не бренд:

- пакет `com.freeturn.core.*` и файл `freeturn.aar`;
- `install.sh` и имена серверных служб/каталогов;
- magic бэкапа `freeturn-backup`;
- wire-значения конфигов (`provider`, `transport`, `mode`, ключи share-JSON);
- имена extras/actions, если они понадобятся внешним автоматизаторам —
  сейчас действия `com.vkturn.proxy.START_PROXY`/`STOP_PROXY` используются только внутри приложения.
