# EmuMPCG v2.1 Bionic (Cyber-Neon + POCO F6 + FrameGen + Auto-Update)

## What's New in v2.1 Bionic (`versionCode 21`)
- **In-App Auto-Updater**: Repoints built-in updater to `MysteriousWraith/EmuMPCG` GitHub Releases and auto-publishes `update.json` + direct `EmuMPCG-v2.1-Bionic.apk` (no ZIP needed!).
- **Deep Cyber-Neon Compose UI**: Patches Kotlin Jetpack Compose `Theme`/`Color` files + XML to Deep Obsidian (`#060912` / `#0F172A`), Cyber Cyan (`#38BDF8`), and Neon Purple (`#8B5CF6`).
- **POCO F6 (Snapdragon 8s Gen 3 / Adreno 735) Presets**: Bundles `emumpcg_presets_pocof6.json` including **Cold FrameGen (45 -> 90 FPS via Win-FG 2x)**, **Max FPS 120 Hz**, **Heavy DX11/DX12 + NeuralScale**, and **Classic DX9**.
- **EmuMPCG Driver & WCP Hub Manifest**: Bundles curated sources (`Kimchi`, `Mr. Purple`, `Weab-Chan`, `Winlator-Contents`).
- **All v2.0 CI Fixes Included**: Builds `bannerin` Rust native lib (`aarch64-linux-android`), skips duplicate `values-ru/*.xml` keys (`strings_neuralscale.xml`), disables PNG crunching, and signs permanently with `emumpcg.jks`.
