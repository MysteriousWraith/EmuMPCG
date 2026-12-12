# EmuMPCG v3.1 NeuralScale Lite

Лёгкая версия **EmuMPCG NeuralScale** (~35–50 МБ вместо ~815 МБ) для молниеносной сборки на GitHub Actions и быстрых обновлений на **POCO F6 (Snapdragon 8s Gen 3 / Adreno 735)**.

## Как работает Lite-режим
1. Во время сборки на GitHub Actions `imagefs.tar.zst` и `proton-11.0-7-arm64ec.tar.zst` **не упаковываются** в APK, а их официальные ссылки автоматически сохраняются в `emumpcg_runtime_urls.json`.
2. После установки APK открой **EmuMPCG Хаб** → вверху вкладки **«Профили»** нажми **«Скачать ядро (1 раз)»**.
3. Файлы ядра сохраняются в память приложения (`runtime/`) и автоматически подхватываются патченным загрузчиком `TarCompressorUtils` / `ImageFsInstaller` при запуске эмулятора — и **остаются на телефоне при всех будущих обновлениях EmuMPCG**.
