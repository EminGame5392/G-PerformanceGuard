<!-- Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins -->
<!-- SPDX-License-Identifier: GPL-3.0-only -->
<!-- gortex | https://g-world.fun -->

# G-PerformanceGuard

Наблюдение за нагрузкой сервера. Первый локальный срез GMCPlugins.

## Возможности

`/gperf status`, право `gperf.status`. Показывает TPS за минуту и MSPT из Paper API, отдельно средний промежуток между тиками, а также счётчики редстоуна, поршней, мобов, взрывов и перемещений предметов. Опциональный режим временно отменяет новые перемещения, инициированные воронками в выбранных мирах.

## Сборка и установка

Цель среза — Paper/Purpur 1.16.5 и Java 8 bytecode. Нужен совместимый [G-Core](https://github.com/EminGame5392/G-Core) и Gradle под JDK 17. Для компиляции поместите исходники G-Core в соседний каталог `G-Core`.

```sh
sh gradlew :common:check :distributions:legacy:verifyLegacyJar
```

После загрузки зависимостей команду можно запустить с `--offline`. JAR находится в `distributions/legacy/build/libs/`. Для проверки на тестовом сервере установите G-Core и JAR плагина в каталог `plugins` до запуска.

## Настройки

Файл `plugins/G-PerformanceGuard/config.yml` читается при запуске. `window-ticks` (200, диапазон 20–1200) и `messages`. `hopper-throttle.enabled` по умолчанию выключен. Для включения задайте `worlds`. Порог включения `enter-ms` по умолчанию 75 мс, снятия `release-ms` — 55 мс. Требуется `50 <= release-ms < enter-ms`.

## Границы среза

Промежуток между тиками не является MSPT. Стартовая проверка на Purpur 1.16.5
подтвердила вывод обеих величин и TPS. Профили по чанкам, остальные виды
ограничений и измерение эффекта под нагрузкой впереди.

Переопределённый `messages.status` поддерживает `{tps}` и `{mspt}`.

## Лицензия

[GPL-3.0-only](LICENSE). Автор — gortex.

[Руководство проекта](docs/wiki/Home.md).
