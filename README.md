# EmuMPCG — Android PC Game Emulator Launcher (v0.2)

Модульный Android-лаунчер на Kotlin + Jetpack Compose для запуска ПК-игр поверх open-source компонентов (Wine, Box64/FEX, DXVK, Turnip, X11).

## Что нового в v0.2
- Новое имя и пакет приложения: **EmuMPCG** (`com.emumpcg.launcher`).
- Выбор `.exe` файлов через системный проводник Android (SAF).
- Полноценный редактор пресетов (разрешение, Turnip/VirGL/Zink, DXVK, Box64, FPS 30–120, HUD).
- Реальный загрузчик и распаковщик `.zip`-пакетов с прогресс-баром + поддержка кастомной ссылки.
- Полноэкранный Immersive-режим, переключение оверлея, перехват физических геймпадов/клавиатур.
- Поддержка постоянной подписи APK через GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
