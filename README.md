# visor-wear

**Wear OS companion app, Tile, and watch face complication for [Visor](https://github.com/macedonga/visor) (Ray-Ban Meta smart glasses).**

Built on the [Visor Development Kit (VDK)](https://github.com/macedonga/visor-kit) (`com.macedonga.visor:kit:0.1.3`) and the Wear OS Data Layer.

## Features (Phase 1 — Built)
- **Watch App (Material 3 Wear Compose):**
  - Live glasses & charging-case battery levels, link status (`connected` / `connecting` / `disconnected`), worn/folded/charging/recording badges.
  - One-tap **Snap Photo**, **Record / Stop Video**, and **Sync** controls with haptic feedback.
- **Wear OS Tile:**
  - Swipe once from your watch face for quick glasses & case battery status, **Photo**, **Video**, and **Refresh** buttons.
- **Watch Face Complication:**
  - Displays live glasses battery percentage (`SHORT_TEXT` & `RANGED_VALUE` 0–100) directly on any Wear OS watch face.
- **Phone Bridge (`:phone`):**
  - Lightweight companion running on your Android phone that connects to Visor (`Scope.STATE`, `Scope.CAMERA`) and syncs status/commands with your watch.

## Planned Capabilities
- **Complete Glanceable Tile (`v0.2.0`):** Add glasses **free storage** alongside glasses & case battery % and connection status on the watch Tile.
- **Quick Wrist Triggers (`v0.2.0`):** Add one-tap **Start / Stop Live AI** alongside **Photo** and **Start / Stop Video** without touching the glasses or speaking a wake word.
- **Left-Behind Alerts & Find My Glasses (`v0.2.0`):** Debounced disconnect alerts on both phone and watch (with Safe Zones), last-seen GPS map pin, and one-tap **Ring Glasses** chime.
- **Enhanced Companion (`v0.3.0`):** Live wrist camera viewfinder, recent Gemini Q&A card, wrist voice prompts, and multi-pair switching.
- **Optional Standalone Watch Mode (`v0.4.0`):** A lightweight LTE watch mode that imports an exported Visor encrypted backup (sharing existing glasses owner keys without re-pairing) and connects manually over BLE to route voice + vision to your AI provider over watch LTE when leaving the phone behind.

## Architecture
- `:shared` — Shared Data Layer paths (`WearPaths`) and JSON-serialized `GlassesSnapshot`.
- `:phone` — Android VDK bridge (`VisorBridgeService`, `PhoneMainActivity`).
- `:wear` — Wear OS app (`WearMainActivity`), `VisorTileService`, `GlassesBatteryComplicationService`, `WearListenerService`.

> **Important:** Both `:phone` and `:wear` use the exact same `applicationId` (`com.logix727.visorwear`) and must be signed with the same key so Wear OS Data Layer pairs them automatically.

## Prerequisites
- **Phone:** Android 12+ with [Visor](https://github.com/macedonga/visor/releases/latest) installed and paired to your Meta glasses.
- **Watch:** Wear OS 3.0+ (tested target: Pixel Watch 4).
- **Build:** JDK 21 and Android SDK (platform 37).

## Build
```powershell
.\gradlew.bat :phone:assembleDebug :wear:assembleDebug
```
Outputs:
- `phone/build/outputs/apk/debug/phone-debug.apk`
- `wear/build/outputs/apk/debug/wear-debug.apk`

## Sideload via ADB
1. Install the phone bridge on your Pixel:
   ```powershell
   adb install -r phone\build\outputs\apk\debug\phone-debug.apk
   ```
2. Open **Visor Wear** on your phone and tap **Grant Visor Access** (`State` + `Camera`).
3. Enable Wireless Debugging on your watch, connect via `adb connect <watch-ip>:<port>`, and install the watch APK:
   ```powershell
   adb -s <watch-ip>:<port> install -r wear\build\outputs\apk\debug\wear-debug.apk
   ```
4. Add the **Visor** Tile or **Glasses Battery** complication on your watch.

## Roadmap
See [PLAN.md](PLAN.md) for the full milestone-by-milestone engineering roadmap covering Phase 1.1 (free storage readout + Start/Stop Live AI wrist trigger), Phase 1.5 (live wrist viewfinder + assistant feed), and Phase 2 (optional standalone LTE watch mode with encrypted backup import).

## License
Apache License 2.0 — see [LICENSE](LICENSE).
