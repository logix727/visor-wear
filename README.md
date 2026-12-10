# visor-wear

**Wear OS companion app, Tile, and watch face complication for [Visor](https://github.com/macedonga/visor) (Ray-Ban Meta smart glasses).**

Built on the [Visor Development Kit (VDK)](https://github.com/macedonga/visor-kit) (`com.macedonga.visor:kit:0.1.3`) and the Wear OS Data Layer.

## Features (Built — Pending Device Validation)
- **Watch App (Material 3 Wear Compose):**
  - Live glasses & charging-case battery levels, link status (`connected` / `connecting` / `disconnected`), worn/folded/charging/recording badges.
  - One-tap **Snap Photo**, **Record / Stop Video**, **Ring Glasses** (via `Scope.VOICE`), **Last Seen Map**, and **Refresh Status** controls with haptic feedback.
  - Displays the latest Gemini assistant Q&A card synced via `Scope.CONVERSATIONS`.
- **Wear OS Tile & Complication:**
  - Swipe once from your watch face for connection status, glasses & case battery %, **Photo**, **Video**, and **Sync** buttons, plus a watch-face battery complication.
- **Phone Monitor & Left-Behind Alerts (`:phone`):**
  - Foreground monitor service (`VisorMonitorService`) that syncs status to Wear OS, records last-seen GPS (`FusedLocationProviderClient`) + posture on disconnect, supports a Home Safe Zone, and alerts both your **phone and watch** (high-priority notification + distinct watch vibration) if left behind.

## Planned Capabilities
- **Free Storage Readout & Live AI Trigger (`v0.2.0`):** Add free storage readout (awaiting upstream `GlassesStatus` support in `visor-kit`) and one-tap **Start / Stop Live AI** wrist trigger without touching the glasses or speaking a wake word.
- **Enhanced Companion (`v0.3.0`):** Live wrist camera viewfinder, wrist voice prompts, BLE hot/cold radar, and multi-pair switching.
- **Optional Standalone Watch Mode (`v0.4.0`):** A lightweight LTE watch mode that imports an exported Visor encrypted backup (sharing existing glasses owner keys without re-pairing) and connects manually over BLE to route voice + vision to your AI provider over watch LTE when leaving the phone behind.

## Architecture
- `:shared` — Shared Data Layer paths (`WearPaths`) and JSON-serialized `GlassesSnapshot`.
- `:phone` — Android VDK bridge & monitor (`VisorBridgeService`, `VisorMonitorService`, `PhoneMainActivity`).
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
2. Open **Visor Wear** on your phone, tap **Grant Visor Access** (`State`, `Camera`, `Voice`, `Conversations`), and tap **Start Monitor** for background sync & left-behind alerts.
3. Enable Wireless Debugging on your watch, connect via `adb connect <watch-ip>:<port>`, and install the watch APK:
   ```powershell
   adb -s <watch-ip>:<port> install -r wear\build\outputs\apk\debug\wear-debug.apk
   ```
4. Add the **Visor** Tile or **Glasses Battery** complication on your watch.

## Roadmap
See [PLAN.md](PLAN.md) for the full milestone-by-milestone engineering roadmap covering Phase 1.1 (free storage readout + Start/Stop Live AI wrist trigger), Phase 1.5 (live wrist viewfinder + assistant feed), and Phase 2 (optional standalone LTE watch mode with encrypted backup import).

## License
Apache License 2.0 — see [LICENSE](LICENSE).
