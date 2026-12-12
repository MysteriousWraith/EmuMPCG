# EmuMPCG v0.6

Android PC Game Emulator Frontend & NDK Runtime Launcher, оптимизированный под POCO F6 (Snapdragon 8s Gen 3 / Adreno 735 / Vulkan 1.3).

## Что нового в v0.6
- **C++17 NDK Core**: чтение температуры чипа/батареи (`thermal_zone`), тест кастомных Turnip `.so` драйверов (`dlopen` + `vk_icdGetInstanceProcAddr`) и подсчёт расширений Vulkan.
- **Термо-HUD + виброотдача**: реальные FPS, температура °C, свободная ОЗУ и тактильный отклик (Haptic Feedback) на сенсорных кнопках.
- **Умный редактор управления**: выбор любой клавиши при добавлении кнопки, режим Toggle (переключатель без удержания) и копирование раскладки между играми.
- **Проводник «Диска C:» + редактор `.ini`**: навигация по `drive_c`, импорт модов/русификаторов/сейвов и встроенный редактор `.ini`/`.cfg`/`.txt`.
- **Бэкап сохранений и кэш шейдеров**: архивация сейвов в `Download/EmuMPCG_Saves` в 1 тап и менеджер DXVK/Vulkan Shader Cache.
- **Глубокий тюнинг графики**: `DXVK_ASYNC`, `MESA_VK_WSI_PRESENT_MODE`, `BOX64_DYNAREC_CALLRET`, пресеты под движки и расширенный каталог WCP (Wine/Proton + Box64/FEX).
