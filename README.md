# visor-wear

**Wear OS companion app, Tile, and watch face complications for [Visor](https://github.com/macedonga/visor) (Ray-Ban Meta smart glasses).**

Built on the [Visor Development Kit (VDK)](https://github.com/macedonga/visor-kit) (`com.macedonga.visor:kit:0.1.3`) and the Wear OS Data Layer.

> **Status:** `v0.5.0` code is built and installs on Pixel 11 Pro XL + Pixel Watch 4 LTE. Every feature still needs a hands-on pass with the glasses before a release is tagged. See the gates in [PLAN.md](PLAN.md).

## Features
- **One tile** that adapts. Glasses and case battery are on top, and the buttons follow the situation:
  - **Glasses awake:** Photo · Video (Stop while recording) · Light / Ask · AI (Live AI on/off) · Ring
  - **Asleep or away:** Radar / Ask · Retry
  - **Alarm ringing:** one big **Silence**

  The edge button opens the watch app (**Fix** when setup needs you).
- **Ask:** listens for one question on the **glasses' mic** and answers on the glasses. **Ask about what I see** adds a camera frame when Visor's Live is running.
- **Glasses light:** the glasses have no flashlight and no LED command; their white LED lights only while the camera records. **Light** starts a short clip to switch the LED on, as a small light or a beacon to spot them in the dark. It goes off on the next tap or after 30 s, and each use leaves a short clip on the glasses.
- **Watch face complications:** glasses battery, case battery, and a one-word status (`AI` / `REC` / `ON` / `CASE` / `OFF`).
- **Watch app:**
  - Photo / Video / Ring Glasses
  - **Glasses 💡**: the glasses' LED as a light.
  - **Start/Stop Live AI**
  - **Ask (voice)**: questions you dictate on the watch are answered on the glasses.
  - **Ask About View**: same, but includes a frame from the glasses camera.
  - **Viewfinder**: about 1 fps preview from the glasses camera; tap it to take a photo.
  - Switching between multiple pairs of glasses, last Gemini reply, Last Seen Map, Standalone (LTE).
- **Live AI (hands-free, works on VDK 0.1.3):** each sentence the wearer finishes, plus a fresh camera frame, goes to your AI provider. The answer is spoken through the glasses. Say "stop" to end it, or let it time out after 10 minutes of silence.
- **AI providers:** Gemini, OpenAI, Claude, Groq, OpenRouter, Grok, or any OpenAI-compatible endpoint. The key is stored with Android Keystore encryption, or imported from a Visor backup.
- **Forgotten-glasses alarm:** an all-day background monitor on the phone (`connectedDevice` foreground service that restarts after a reboot) saves a GPS fix the moment the glasses disconnect. If you then walk about 50 m away (checked every 10 s), **phone and watch ring a full alarm** until you tap Silence on either one; silencing one silences both. The alarm is a 2–4.5 kHz "finder chirp" at full alarm volume, even on silent. Glasses folded on your desk never set it off; without a location fix it never rings, it only leaves a quiet note. It needs location **"Allow all the time"** (button in Find my glasses). Test it from Find my glasses → **Test alarm**.
- **Finding the glasses:** Ring Glasses (sets the glasses' volume to max and leaves it there), Last Seen Map, and a hot/cold **Bluetooth radar** on phone and watch. Closed glasses go into deep sleep and stop broadcasting, so Ring and radar only reach them when they're open; the alarm covers the closed case.
- **Watch without the phone (v0.8):** the watch can talk to the glasses itself, using Visor's AGPL core, and switches between phone and watch automatically (Auto / Phone only / Watch only).
- **Standalone (LTE) groundwork:** import an encrypted Visor backup on the phone, then send the profile to the watch. With the phone at home, the watch asks your AI over its own cellular link and reads the answer aloud. The direct BLE link from watch to glasses is the remaining v0.4 milestone.

### Can it show up in Google Find Hub / Find My Device?
No. Find Hub only enrols accessories whose firmware implements Google Fast Pair with the Find Hub Network (FMDN) extension. Google certifies these devices and offers no SDK or API for adding other devices ([partner guide](https://developers.google.com/nearby/fast-pair/landing-page-find-hub), [accessory spec](https://developers.google.com/nearby/fast-pair/specifications/extensions/fmdn)). Ray-Ban Meta firmware has neither, so no app can add the glasses. visor-wear provides last-seen GPS, left-behind alerts, Ring, and the BLE radar instead. For offline crowd-sourced tracking, keep a Find Hub tag (Pebblebee/Chipolo card, Moto Tag) in the charging case.

## Architecture
- `:shared` contains the pure JVM code, with unit tests:
  - `WearPaths`, `GlassesSnapshot`: the Data Layer contract
  - `AiClient` / `AiConfig`: OpenAI-compatible and Anthropic chat, with optional image input
  - `VisorBackup`: Visor backup envelope v1 (PBKDF2-SHA256 + AES-256-GCM), producing a `StandaloneProfile`
- `:phone` contains:
  - `VisorMonitorService`: holds the one Visor connection; runs Live AI, viewfinder, wrist questions, pair switching and alerts
  - `VisorBridgeService`: one-shot commands from the watch
  - `LiveAiSession`, `FrameGrabber`, `BleRadar`, `KeystoreBox`
- `:wear` contains:
  - `WearMainActivity`, `ViewfinderActivity`, `StandaloneActivity`
  - `VisorTileService`, plus three complication services
  - `WearListenerService`

> **Important:** `:phone` and `:wear` use the same `applicationId` (`com.logix727.visorwear`) and must be signed with the same key, or the Wear OS Data Layer will not connect them.

## Prerequisites
- **Phone:** Android 12+ with [Visor](https://github.com/macedonga/visor/releases/latest) installed and paired to your Meta glasses.
- **Watch:** Wear OS 3.0+ (tested target: Pixel Watch 4 / 4 LTE).
- **Build:** JDK 21 and Android SDK (platform 37).

## Build & test
```powershell
.\gradlew.bat :shared:test :phone:assembleDebug :wear:assembleDebug
```

## Install (easiest)
Plug in the phone (USB debugging on), then run:
```powershell
.\install.ps1
```
It installs the latest release on the phone and the watch, and walks you through watch pairing the first time. Use `.\install.ps1 -Local` to install your own build. Then open **Visor Wear** on the phone and tap **Set up**.

## Sideload via ADB (manual)
1. Install the phone app:
   ```powershell
   adb install -r phone\build\outputs\apk\debug\phone-debug.apk
   ```
2. Open **Visor Wear** on the phone and tap **Grant Visor Access** (State, Camera, Voice, Conversations, Microphone, Pairs). Then tap **Start Monitor**. Enter an AI key, or import a Visor backup exported with keys.
3. On the watch, turn on **Wireless debugging** (Settings → Developer options). Then pair and install:
   ```powershell
   adb pair <watch-ip>:<pair-port>
   ```
   ```powershell
   adb connect <watch-ip>:<port>
   ```
   ```powershell
   adb -s <watch-ip>:<port> install -r wear\build\outputs\apk\debug\wear-debug.apk
   ```
4. Add the **Visor Glasses** Tile and any of the three complications.

## Releases
Pushing a `v*` tag runs `.github/workflows/release.yml`, which tests, builds signed release APKs for phone and watch, and publishes them as a GitHub Release. To use a stable release key, set these repository secrets: `VISOR_WEAR_KEYSTORE_B64`, `VISOR_WEAR_KEYSTORE_PASSWORD`, `VISOR_WEAR_KEY_ALIAS`, `VISOR_WEAR_KEY_PASSWORD`. Without them, the debug key is used.

## Roadmap
See [PLAN.md](PLAN.md).

## License
**AGPL-3.0** — see [LICENSE](LICENSE). Since v0.8 the watch app links Visor's glasses connection stack
([macedonga/visor](https://github.com/macedonga/visor), AGPL-3.0, via the `external/visor` submodule), so the
whole project is AGPL-3.0. Code before v0.8 was released under Apache-2.0, which is compatible.

Clone with `git clone --recursive`, or run `git submodule update --init` after cloning.
