# Changelog

## 1.0.0 (2026-12-01)

Первая версия **VK Turn Proxy** — Android-клиента для подключения через TURN-инфраструктуру VK.

Основа проекта — FreeTurn 5.4.0 (hackdiaz-dev/turn-proxy-android, GPL-3.0):
многосерверность, быстрое развёртывание VPS, встроенный VPN (WireGuard/AmneziaWG),
режимы Relay/Direct, локальный прокси, импорт/экспорт конфигов и раздельное туннелирование.

### Изменения относительно основы

* Приложение переименовано в VK Turn Proxy (`com.vkturn.proxy`).
* Новый формат share-ссылок `vkturn://`; ссылки `freeturn://` продолжают читаться.
* Проверка обновлений переведена на релизы LeadRider/vk-turn-proxy.
