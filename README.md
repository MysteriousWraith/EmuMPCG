# EmuMPCG — Android PC Game Emulator Launcher (v0.4)

Геймерский Android-лаунчер на Kotlin + Jetpack Compose + C++ NDK для запуска ПК-игр поверх open-source компонентов (Wine/Proton, Box64/FEX, DXVK, VKD3D-Proton, Mesa Turnip).

## Что нового в v0.4
- **Нативное C++17 NDK ядро (`libemumpcg_core.so`, arm64-v8a -O3):** аппаратное определение GPU и версии Vulkan через `libvulkan.so`, анализ частот ядер CPU, нативная привязка потоков (`sched_setaffinity`) и нативный мост `ANativeWindow`.
- **Мульти-разработческий каталог драйверов (7 репозиториев):** Mr. Purple (`MrPurple666/purple-turnip`), StevenMXZ (`StevenMXZ/Adreno-Tools-Drivers`), K11MCH1 (`K11MCH1/AdrenoToolsDrivers`), Weab-chan (`Weab-chan/freedreno_turnip-CI`), Winlator WCP Hub (`Arihany/WinlatorWCPHub` — DXVK-GPLAsync, DXVK-Sarek, FEXCore, Wine/Proton), Official DXVK и VKD3D-Proton.
- **Универсальный распаковщик архивов (`ArchiveExtractor`):** полноценная распаковка `.zip`, `.adpkg.zip`, `.tar.gz`, `.tar.xz`, `.tar.zst` и `.wcp` (Winlator Content Packages) с автоматическим парсингом `meta.json` / `profile.json` и импортом локальных файлов с телефона.
- **Реальная привязка установленных драйверов к профилям:** выбор конкретного скачанного Turnip / DXVK / VKD3D прямо в пресете игры с автоподстановкой путей `.so` в `VK_ICD_FILENAMES` / `ADRENOTOOLS_DRIVER_PATH`.
- **Улучшения UX и сенсорного управления:** редактирование карточек игр, исправлена позиция кнопки `RUN` (не перекрывает лог), быстрые пресеты раскладок (Шутер / RPG / Минимум), кнопка сброса раскладки и верхняя плашка телеметрии GPU/RAM.
