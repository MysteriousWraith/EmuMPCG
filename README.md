# EmuMPCG v1.0 Bionic (Real PC Game Engine)

Полноценный автономный эмулятор ПК-игр для Android (оптимизировано под POCO F6 — Snapdragon 8s Gen 3 / Adreno 735 / 120 Гц), собранный на базе открытого движка **Winlator Bionic / Ludashi Plus** (`TripleJ160/Winlator-Ludashi-Plus`, ветка `ludashi-3.0`).

## Что внутри v1.0 Bionic
- **Реальный запуск Windows `.exe` игр** (x86_64 через **Box86/Box64** и Arm64EC через **FEXCore** + **Wine/Proton**).
- **Direct-Render (DAC) / Trojan-Blit / Native X11** с адаптивной синхронизацией **120 Гц** (~3 мс задержка).
- **Полный встроенный `imagefs`** (Wine/Proton, Box64, FEXCore, DXVK, VKD3D, Turnip, PulseAudio) — APK весит ~500 МБ и запускает реальные 3D-игры без Termux.
- **Устанавливается как `EmuMPCG` (`com.emumpcg.launcher`)** по твоей постоянной подписи `emumpcg.jks` — не конфликтует с установленным Winlator Ludashi.

## Благодарности (Open-Source Credits)
- Winlator by brunodev85
- Winlator Bionic by Pipetto-crypto
- Winlator CMod by CoffinColors
- Winlator Ludashi / Plus by StevenMXZ & TripleJ160
- Wine, Proton, Box64, FEXCore, Mesa Turnip, DXVK, VKD3D
