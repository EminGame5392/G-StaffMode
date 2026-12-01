<!-- Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins -->
<!-- SPDX-License-Identifier: GPL-3.0-only -->
<!-- gortex | https://g-world.fun -->

# G-StaffMode

Сессии персонала.

## Возможности проверенной сборки

Временные права, управление сессиями сотрудников и журнал действий.

## Требования и состояние

Для работы требуется G-Core. Сценарии перехода между серверами и владение сетевой сессией требуют согласования.

На Paper/Purpur 1.16.5 команды `/gstaff on`, `/gstaff off` и
`/gstaff status` доступны с правом `gstaffmode.activate`. Для
`/gstaff force-stop <игрок>` нужно отдельное право `gstaffmode.force-stop`.
Временные права снимаются при завершении сессии, выходе или отключении плагина.
Вложенные служебные права G-StaffMode, wildcard и циклы в графе прав
блокируют выдачу временного набора.

`session-seconds` (300, диапазон 1–3600), `permissions` (до 64 точных узлов, по умолчанию пустой список), `messages`.

Сетевые сессии, интеграция LuckPerms, подтверждение входа и постоянный журнал впереди. Выполнена проверка на локальном Purpur 1.16.5.

[Репозиторий и README](https://github.com/EminGame5392/G-StaffMode) · [G-Core](https://github.com/EminGame5392/G-Core)

Инструкции по сборке находятся в README. Статус сборки — SNAPSHOT.
