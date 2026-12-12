# EmuMPCG v2.2 Bionic (Полный русский UI + Cyber-Neon + Конфиги игр)

## Что нового в v2.2 Bionic (`versionCode 22`)
- **Полный русский интерфейс (XML + Jetpack Compose):** бережное слияние всех существующих русских строк `values-ru/strings.xml` + перевод 150+ ключевых пунктов меню + безопасный перевод зашитых английских подписей прямо в Kotlin Compose (боковое меню: Игры, Контейнеры, Файловый менеджер, Менеджер сохранений, Настройки, Внешний вид, Управление, Компоненты, Магазины).
- **Расширенный Cyber-Neon в Compose:** перекрашены стандартные синие акценты (`#2563EB` / `#3B82F6` / `#2962FF` / `#1976D2`) в фирменный кибер-циан `#38BDF8` и глубокий обсидиан.
- **База конфигов под популярные игры (`emumpcg_game_configs.json`):** GTA V, The Witcher 3, Skyrim SE, Fallout 4, Resident Evil 2/4, Hollow Knight, Dark Souls III / Elden Ring под Adreno 735 (POCO F6).
- **Правила автодиагностики вылетов (`emumpcg_crash_rules.json`):** разбор типовых ошибок VC++, DirectX, Vulkan/Turnip, EMFILE, OOM.
- **Чистый workflow:** убрана лишняя докачка через GitHub API (сборка быстрее и без 403 rate limit), прямой `.apk` + `update.json` публикуются в GitHub Releases.
