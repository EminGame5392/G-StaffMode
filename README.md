<!-- Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins -->
<!-- SPDX-License-Identifier: GPL-3.0-only -->
<!-- gortex | https://g-world.fun -->

# G-StaffMode

Локальные временные права персонала. Первый локальный срез GMCPlugins.

## Возможности

`/gstaff on`, `/gstaff off` и `/gstaff status` доступны с правом
`gstaffmode.activate`. Статус показывает оставшееся время в секундах.
`/gstaff force-stop <игрок>` завершает сессию игрока по точному нику,
в том числе из консоли. Требуется отдельное право `gstaffmode.force-stop`,
которое по умолчанию есть у операторов. Права выдаются через Bukkit
на текущую сессию и снимаются при истечении, выходе или отключении плагина.

## Сборка и установка

Цель среза — Paper/Purpur 1.16.5 и Java 8 bytecode. Нужен совместимый [G-Core](https://github.com/EminGame5392/G-Core) и Gradle под JDK 17. Для компиляции поместите исходники G-Core в соседний каталог `G-Core`.

```sh
sh gradlew :common:check :distributions:legacy:verifyLegacyJar
```

После загрузки зависимостей команду можно запустить с `--offline`. JAR находится в `distributions/legacy/build/libs/`. Для проверки на тестовом сервере установите G-Core и JAR плагина в каталог `plugins` до запуска.

## Настройки

Файл `plugins/G-StaffMode/config.yml` читается при запуске. `session-seconds` (300, диапазон 1–3600), `permissions` (до 64 точных узлов, по умолчанию пустой список), `messages`.

Перед выдачей плагин проверяет дочерние права в реестре Bukkit. Сессия
отклоняется, если временное право прямо или через вложенность даёт
`gstaffmode.*` либо wildcard, или если граф прав зациклен.

## Границы среза

Клиент 1.16.5 подтвердил выдачу и снятие права по команде и по таймеру.
Сетевые сессии, интеграция LuckPerms, подтверждение входа и постоянный журнал впереди.

## Лицензия

[GPL-3.0-only](LICENSE). Автор — gortex.

[Руководство проекта](docs/wiki/Home.md).
