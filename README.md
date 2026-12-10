# visor-wear

**Wear OS companion app, Tile, and watch face complication for [Visor](https://github.com/macedonga/visor) (Ray-Ban Meta smart glasses).**

Built on the [Visor Development Kit (VDK)](https://github.com/macedonga/visor-kit) (`com.macedonga.visor:kit:0.1.3`) and the Wear OS Data Layer.

## Features (Phase 1)
- **Watch App (Material 3 Wear Compose):**
  - Live glasses & charging-case battery levels, link status (`connected` / `connecting` / `disconnected`), worn/recording badges.
  - One-tap **Snap Photo**, **Record / Stop Video**, and **Sync** controls with haptic feedback.
- **Wear OS Tile:**
  - Swipe once from your watch face for quick glasses status, **Photo**, **Video**, and **Refresh** buttons.
- **Watch Face Complication:**
  - Displays live glasses battery percentage (`SHORT_TEXT` & `RANGED_VALUE` 0–100) directly on any Wear OS watch face.
- **Phone Bridge (`:phone`):**
  - Lightweight companion running on your Android phone that connects to Visor (`Scope.STATE`, `Scope.CAMERA`) and syncs status/commands with your watch.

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
See [PLAN.md](PLAN.md) for Phase 1.5 (live wrist viewfinder) and Phase 2 (experimental standalone LTE watch mode).

## License
Apache License 2.0 — see [LICENSE](LICENSE).
