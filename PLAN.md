# visor-wear Engineering Roadmap

Comprehensive implementation plan and milestone roadmap for **visor-wear** — a Wear OS companion app, Tile, watch face complication, and optional standalone LTE client for [Visor](https://github.com/macedonga/visor) (`macedonga/visor`) and Ray-Ban Meta smart glasses.

All APIs, protocol constraints, and gaps below are grounded directly in [`macedonga/visor-kit` (`0.1.3`)](https://github.com/macedonga/visor-kit) and [`macedonga/visor`](https://github.com/macedonga/visor).

---

## Overview & Feature Matrix

| Requested Capability | Target Phase | Current Status | Visor / VDK `0.1.3` API Status |
|---|---|---|---|
| **Glasses & case battery %, connection status** (`link`, worn, folded, charging, recording) | Phase 1 / 1.1A | **Built** (needs device test) | **Supported in VDK `0.1.3`:** `Scope.STATE` → `Methods.GLASSES_STATUS` & `Topics.GLASSES_STATUS` (`GlassesStatus`). |
| **Free storage on glasses** (`freeMb` / `totalMb`) | Phase 1.1A (`v0.2.0`) | **Blocked on upstream VDK** | **VDK gap:** Visor decodes `DeviceState.storage: Storage(freeMb, totalMb)` internally in `core/connection/Status.kt` (`svc28`), and `Topics.RAW_MESSAGES` is not exposed publicly on Android `Visor` in `visor-kit:0.1.3`. `GlassesSnapshot` + Tile/Watch UI already include `storageFreeMb`/`storageTotalMb` and await upstream VDK `GlassesStatus` support. |
| **Quick wrist triggers — Photo & Start/Stop Video** | Phase 1 / 1.1B | **Built** (needs hardware smoke test) | **Supported in VDK `0.1.3`:** `Scope.CAMERA` → `Methods.CAMERA_PHOTO`, `Methods.CAMERA_VIDEO_START`, `Methods.CAMERA_VIDEO_STOP`. |
| **Quick wrist trigger — Start/Stop Live AI** (no touching glasses or wake word) | Phase 1.1B (`v0.2.0`) | **Planned** | **VDK gap:** Not yet exposed in `visor-kit:0.1.3` (`Methods.kt`) or `DeveloperIntents.kt`. In Visor (`core/assistant/Assistant.kt` & `LiveAi.kt`), native Live AI is glasses-initiated (`ev289` `MODE_LIVE_AI` + `START_INTERACTION`). Planned with two tracks (see Phase 1.1B). |
| **Left-behind alerts & built-in "Find My Glasses"** (phone + watch) | Phase 1.1C (`v0.2.0`) | **Built** (needs hardware smoke test) | **Supported in VDK `0.1.3`:** `Scope.STATE` disconnect tracking + `play-services-location` last-seen GPS pin + `Scope.VOICE` `Methods.VOICE_SPEAK` ("Ring Glasses"). Note: native **Google Find Hub / Find My Device** network enrollment is not possible in software because Ray-Ban Meta firmware lacks Google Fast Pair / FMDN. |
| **Live wrist viewfinder & assistant history card** | Phase 1.5 (`v0.3.0`) | **Partial** (Gemini Q&A card **Built**) | **Supported in VDK `0.1.3`:** `Topics.ASSISTANT_TURNS` (`Scope.CONVERSATIONS`) **wired**; `Feeds.CAMERA_LIVE` (`Scope.CAMERA`), `Methods.VOICE_SPEAK` (`Scope.VOICE`), and `Scope.PAIRS` planned next. |
| **Optional Standalone Watch Mode (LTE watch, no phone nearby)** | Phase 2 (`v0.4.0`) | **Planned** | **Requires standalone module (`AGPL-3.0`) or clean-room client:** Import Visor's encrypted backup (`BackupCrypto.kt`) for zero-re-pairing owner keys + direct BLE/RFCOMM link + Gemini over Wear OS LTE. |

---

## Phased Milestones

### Phase 1 — Core Companion, Tile & Complication (`v0.1.0` — Built, Pending Hardware Smoke Test)

**Goal:** Establish the dual-app `:shared` / `:phone` / `:wear` Data Layer foundation and prove the build & Wear OS surfaces end-to-end.

#### Completed Deliverables
- `:shared` Data Layer contract:
  - `shared/src/main/kotlin/com/logix727/visorwear/shared/WearPaths.kt` (`STATE_DATA_ITEM`, `CMD_PHOTO`, `CMD_VIDEO_TOGGLE`, `CMD_VIDEO_START`, `CMD_VIDEO_STOP`, `CMD_SYNC`)
  - `shared/src/main/kotlin/com/logix727/visorwear/shared/GlassesSnapshot.kt`
- `:phone` VDK bridge:
  - `phone/src/main/kotlin/com/logix727/visorwear/phone/PhoneMainActivity.kt` (`RequestScopes` for `Scope.STATE`, `Scope.CAMERA`)
  - `phone/src/main/kotlin/com/logix727/visorwear/phone/VisorBridgeService.kt` (Wear `WearableListenerService` handling wrist commands + state sync)
  - `phone/src/main/kotlin/com/logix727/visorwear/phone/VisorStatePublisher.kt` (subscribes to `visor.glasses.status` and pushes `GlassesSnapshot` over DataClient)
- `:wear` Wear OS client:
  - `wear/src/main/kotlin/com/logix727/visorwear/wear/WearMainActivity.kt` (Material 3 Wear Compose UI)
  - `wear/src/main/kotlin/com/logix727/visorwear/wear/VisorTileService.kt` (`Material3TileService` with Photo, Video, Sync controls)
  - `wear/src/main/kotlin/com/logix727/visorwear/wear/GlassesBatteryComplicationService.kt` (`SHORT_TEXT` + `RANGED_VALUE` watch face complication)
  - `wear/src/main/kotlin/com/logix727/visorwear/wear/WearListenerService.kt`, `WearStateStore.kt`, `WearCommandSender.kt`
- Build & CI: `:phone:assembleDebug` and `:wear:assembleDebug` green locally and in `.github/workflows/build.yml`.

#### Verification Gate (Before Tagging `v0.1.0`)
- [ ] Sideload `:phone` (`phone-debug.apk`) on Pixel 11 Pro XL and `:wear` (`wear-debug.apk`) on Pixel Watch 4 (same `applicationId = "com.logix727.visorwear"` and debug signing key).
- [ ] Grant `Scope.STATE` + `Scope.CAMERA` in `PhoneMainActivity`.
- [ ] Verify Tile & Complication live-update when Ray-Ban Meta Gen 3 connect/disconnect or sit in the charging case.
- [ ] Trigger **Photo** and **Video Start/Stop** from the watch Tile and app without touching the glasses.

---

### Phase 1.1 — Complete Glanceable Tile & Quick Wrist Triggers (`v0.2.0` — Next)

**Goal:** Deliver every requested Tile readout (**glasses battery %**, **case battery %**, **connection status**, **free storage**) and all requested wrist triggers (**Photo**, **Start/Stop Video**, **Start/Stop Live AI**) without touching the glasses or speaking a wake word.

#### 1.1A — Glanceable Tile & Status Upgrade
- **Shared Model & Publisher (Built):**
  - `shared/.../GlassesSnapshot.kt` includes `storageFreeMb: Long? = null`, `storageTotalMb: Long? = null`, `lastSeenLat`, `lastSeenLon`, `lastSeenAtMs`, `lastPosture`, `lastAssistantQuestion`, `lastAssistantAnswer`.
  - `wear/.../VisorTileService.kt` displays device name + connection badge (`Connected` / `Connecting` / `Offline`), glasses battery %, case battery %, and free storage (when provided).
  - `wear/.../WearMainActivity.kt` displays the same metrics alongside worn/folded/recording badges.
- **Free Storage Data Path (`visor-kit:0.1.3` Finding):**
  - Verified against `macedonga/visor-kit:0.1.3`: `Topics.RAW_MESSAGES` / `Scope.RAW` are **not** exposed publicly on Android `Visor` (protocol/CLI/server only), so `:phone` cannot read `svc28` `DeviceState.storage` without upstream VDK exposure.
  - **Next:** Contribute/request optional `storageFreeMb: Long?` and `storageTotalMb: Long?` on `GlassesStatus` in `macedonga/visor-kit` (`protocol/.../Glasses.kt`) and `macedonga/visor` (`outside/KitRoutes.kt`, referencing [Discussion #168](https://github.com/macedonga/visor/discussions/168)), then populate them in `VisorStatePublisher.kt`.

#### 1.1B — Quick Wrist Triggers (Photo, Start/Stop Video, Start/Stop Live AI)
- **Shared Paths & Commands:**
  - Extend `shared/.../WearPaths.kt` with `CMD_LIVE_AI_TOGGLE`, `CMD_LIVE_AI_START`, and `CMD_LIVE_AI_STOP`.
  - Add command handlers in `phone/.../VisorBridgeService.kt` and sender methods in `wear/.../WearCommandSender.kt`.
  - Add a dedicated **Live AI** toggle control (with active highlight state and haptic confirmation) to `VisorTileService.kt` and `WearMainActivity.kt` alongside **Photo** and **Video**.
- **Live AI Trigger Implementation (Two Tracks):**
  - **Track A — Native Visor Live AI (Preferred):**
    - Investigate whether Ray-Ban Meta firmware accepts a phone-originated `svc28` `SNIntent` to enter/exit `MODE_LIVE_AI` (analogous to how `Shutter.kt` starts/stops video via `AGENTIC_START_RECORDING` / `CLOSE_APP_CAPTURE`), and propose/upstream `assistant.live.start`, `assistant.live.stop`, and `liveAiActive` in `macedonga/visor` + `macedonga/visor-kit`.
  - **Track B — VDK-Native Live AI Session (Works Today on VDK `0.1.3`):**
    - Implement a continuous hands-free vision + voice loop inside `:phone` using existing `visor-kit:0.1.3` primitives:
      1. Stream camera frames via `Feeds.CAMERA_LIVE` (`Scope.CAMERA`).
      2. Capture wearer utterances via `Topics.VOICE_TRANSCRIPTS` (`Scope.MICROPHONE`) or push-to-talk from the watch mic (`WearPaths`).
      3. Send frames + speech/audio to the user's Gemini Live / multimodal endpoint and speak responses back through the glasses via `Methods.VOICE_SPEAK` (`Scope.VOICE`) until stopped from the watch or phone.

#### 1.1C — Left-Behind Alerts & Built-In "Find My Glasses" (Built — Pending Device Test)
- **Shared Model & Paths (Built):**
  - `shared/.../GlassesSnapshot.kt` carries `lastSeenLat`, `lastSeenLon`, `lastSeenAtMs`, `lastPosture`, and `LeftBehindAlert`.
  - `shared/.../WearPaths.kt` defines `ALERT_LEFT_BEHIND = "/visor/alert/left_behind"` and `CMD_RING_GLASSES = "/visor/cmd/ring_glasses"`.
- **Smart Disconnect Detection (`:phone` — Built):**
  - `VisorMonitorService.kt` (`dataSync` foreground service) watches `GlassesStatus.link` (`connected` → `disconnected`) with a **30 s debounce**, captures GPS via `FusedLocationProviderClient` (`play-services-location`), saves posture (`in case` / `folded` / `worn` / `unfolded`), and checks optional **Home Safe Zone** (`LeftBehindPrefs.kt`).
- **Dual Phone + Watch Alert (Built):**
  - `PhoneNotifications.kt` posts a high-priority phone notification with **Open Map** action, and `VisorStatePublisher.sendLeftBehindAlert()` triggers `WearListenerService.kt` → `WearNotifications.kt` to fire a watch notification + distinct pulse vibration pattern.
  - Both alerts auto-clear when the glasses transition back to `connected`.
- **Find Nearby Tools (Phone + Watch — Built):**
  - **Last-Seen Map Pin:** One-tap `geo:<lat>,<lon>` Google Maps launch on both `PhoneMainActivity` and `WearMainActivity`.
  - **Ring Glasses:** Calls `visor.voice.speak(...)` (`Scope.VOICE`) from either the phone or watch (`CMD_RING_GLASSES`).
  - **BLE Hot/Cold Proximity Radar (Planned):** Optional `BluetoothLeScanner` RSSI meter when returning to awake glasses near the last-seen pin.
- **Note on Google Find My Device (Find Hub):**
  - Ray-Ban Meta glasses firmware does not implement Google Fast Pair (GFPS) or Find My Device Network (FMDN Eddystone-EID) provisioning, so no third-party app (nor Meta's own app) can enroll the glasses directly in Google's Find Hub network.
  - For crowdsourced offline tracking while the glasses are inside a closed case, attach or slip a slim Find Hub tracker card/tag (e.g., Pebblebee Card Universal, Chipolo CARD Point, Moto Tag) with the charging case.

#### Acceptance Criteria (`v0.2.0`)
- Swiping to the Visor Tile shows **connection status**, **glasses battery %**, **case battery %**, and **free storage** (with graceful fallback when Developer Mode / `Scope.RAW` is disabled).
- Tapping **Photo**, **Video**, or **Live AI** on the Tile or Watch App executes cleanly without touching the glasses or speaking a wake word, updating button state and haptics within ~1–2 s.
- Walking out of Bluetooth range triggers a debounced **left-behind alert** on both Pixel 11 Pro XL and Pixel Watch 4 (while respecting Safe Zone suppression when configured), and **Last-Seen Map Pin** + **Ring Glasses** work as expected.

---

### Phase 1.5 — Enhanced Companion (`v0.3.0`)

**Goal:** Richer wrist feedback and multi-device convenience while paired through the phone.

- **Throttled Live Wrist Viewfinder:** Stream downscaled 1–2 fps JPEG previews from `visor.camera.live()` (`Feeds.CAMERA_LIVE`) over Wear `ChannelClient` into `WearMainActivity` to frame shots before tapping Photo/Video.
- **Recent Assistant Q&A Card (Built — `VisorMonitorService` + `WearMainActivity`):** Subscribes to `visor.assistant.turns` (`Scope.CONVERSATIONS`) and renders the latest Gemini Q&A snippet on a watch card.
- **Wrist Voice Prompt & TTS Announcement:** Add a Wear OS voice-input action that sends text straight to Gemini / `Methods.VOICE_SPEAK` (`Scope.VOICE`).
- **Multi-Pair Switcher:** Allow switching active glasses from the watch using `Methods.GLASSES_PAIRS` and `Methods.GLASSES_SELECT` (`Scope.PAIRS`).

---

### Phase 2 — Optional Standalone Watch Mode for LTE Watches (`v0.4.0`)

**Goal:** A lightweight, optional Wear OS mode/build that lets an LTE watch (e.g. Pixel Watch 4 LTE) connect directly to the glasses over BLE when the user leaves their phone behind (runs, walks, quick errands), routing voice queries and vision frames directly to the configured AI provider over watch LTE — **without** re-pairing or signing into Meta.

#### 2.1 Architecture & Licensing Boundary
- Keep the existing VDK companion modules (`:shared`, `:phone`, `:wear`) licensed under **Apache-2.0**.
- Because `macedonga/visor`'s core protocol/transport/session/identity/assistant modules are licensed under **AGPL-3.0**, house Standalone Watch Mode in either:
  - A clearly separated **AGPL-3.0** Gradle module/product flavor (`:wear-standalone`) if reusing `core/protocol`, `core/transport`, `core/session`, `core/identity`, `core/connection`, and a trimmed `core/assistant`, **or**
  - A clean-room implementation built against Visor's published protocol documentation (`visor.macedonga.com/protocol/`).
- Keep the standalone client strictly lightweight: **omit** Wi-Fi Direct media gallery imports, RTMP live streaming, local Whisper speech models, and Meta Display / Neural Band orchestration to fit Wear OS RAM and battery budgets.

#### 2.2 Visor Encrypted Backup Importer (Zero Re-Pairing)
Visor exports encrypted backups (`app/src/main/kotlin/com/macedonga/visor/settings/Backup.kt` & `BackupCrypto.kt`) carrying both glasses pairing identities and AI provider credentials.
- **Decryption Compatibility (`BackupCrypto` v1):**
  - Validate envelope fields: `visor = 1`, `encrypted = true`, `kdf = "PBKDF2WithHmacSHA256"`, `cipher = "AES/GCM/NoPadding"`, `iterations` (`600_000` default), 16-byte `salt`, 12-byte `iv`, 128-bit GCM tag, and AAD `"visor-backup:1:<kdf>:<iterations>:<saltB64>"`.
  - Decrypt with the user-entered backup passphrase on the phone (staging only needed fields) or directly on the watch.
- **Imported Payload Fields:**
  - `credentials.identities[]`: `private_key_pem`, `glasses_address` (classic/BLE MAC), `serial`, `device_public_key`, `provenance`, `state`, plus `credentials.currentSerial`.
  - `assistant`: `provider`, `model`, `linesModel`, `liveProvider`, `liveModel`, `apiKey`, `liveApiKey`, `vision`, `webSearch`, `instructions`.
- **Transfer & Secure Storage:**
  - Transfer encrypted `.json` via `:phone` → Wear `ChannelClient` (or `adb push` during development).
  - Store decrypted owner keys and API keys exclusively in Android Keystore-backed `EncryptedSharedPreferences` / Keystore keys on the watch; zero plaintext keys in logs or backup caches.

#### 2.3 Direct BLE/RFCOMM Session & Manual Handoff
Ray-Ban Meta glasses maintain a **single** active phone/companion link at a time. Silent background auto-connect from the watch would steal the link from the user's phone.
- **Explicit Manual Control:** Standalone mode defaults to **Disconnected**. The user manually taps **Connect Standalone** on the watch when leaving the phone at home and **Disconnect** when returning.
- **Phone-Proximity Guard (Optional):** Before connecting (or periodically while connected), query Wear `NodeClient.getConnectedNodes()` — if the phone node is nearby over Bluetooth, prompt before taking over the glasses link or auto-release on return.
- **Android / Wear OS Lifecycle:**
  - Permissions: `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
  - Run the active glasses link inside a `connectedDevice` Foreground Service so Wear OS Doze does not tear down the L2CAP/RFCOMM channel mid-walk.

#### 2.4 Watch LTE Voice + Vision Pipeline
- **Explicit LTE Network Binding:** On Wear OS, Bluetooth-tethered proxy networking drops when the phone disconnects. Request an active cellular network via `ConnectivityManager.requestNetwork` (`NET_CAPABILITY_INTERNET`, `TRANSPORT_CELLULAR` preference fallback) before opening Gemini API / Live WebSocket requests.
- **Assistant & Audio Loop:**
  - Reuse the glasses' existing voice wake/transcript flow (`audio_input = false` default when using on-glasses ASR transcripts, or watch/headset mic audio when needed) plus on-demand `LiveAiCamera` / single-frame vision capture (`vision = true`).
  - Route completions to the imported provider/model (e.g., Gemini REST or Gemini Live) over watch LTE and play TTS/audio answers over Bluetooth HFP/A2DP to the glasses' speakers.

#### 2.5 Field Verification Gate (`v0.4.0`)
- [ ] Export encrypted Visor backup from Pixel 11 Pro XL and import onto Pixel Watch 4 LTE; confirm watch stores matching `serial` and `glasses_address` without re-pairing the glasses.
- [ ] Put Pixel 11 Pro XL in airplane mode (or leave at home) with watch on LTE.
- [ ] Tap **Connect Standalone** on Pixel Watch 4 → verify BLE connection, battery/storage readout, voice query (`"What's the weather?"`), and vision query (`"What am I looking at?"`).
- [ ] Tap **Disconnect** on Pixel Watch 4 and bring phone back online → verify Pixel Visor reclaims the glasses link automatically with zero pairing prompts.

---

## Technical Risks, Upstream Dependencies & Mitigations

| Risk / Gap | Impact | Mitigation |
|---|---|---|
| **Single-link BLE contention** | Glasses drop phone Visor if watch auto-connects nearby. | Standalone mode connects **only** on manual tap, checks Wear `NodeClient` proximity, and provides one-tap Disconnect. |
| **Free storage not in `visor-kit:0.1.3`** | Tile cannot display `freeMb` via `Scope.STATE` alone today. | Use opt-in `Scope.RAW` (`svc28`) immediate fallback + submit upstream VDK feature/PR on [`macedonga/visor`](https://github.com/macedonga/visor/discussions/168). |
| **Start/Stop Live AI not in `visor-kit:0.1.3`** | Cannot invoke Visor's internal `LiveAi` state machine via VDK `0.1.3` yet. | Ship Track B (`CAMERA_LIVE` + `VOICE_TRANSCRIPTS` + `VOICE_SPEAK` Gemini session) immediately; migrate to Track A native trigger once upstream VDK/Visor supports it. |
| **Wear OS battery & thermal budget on LTE** | Continuous LTE + BLE + camera decode drains small watch cells quickly. | Run BLE/LTE only during explicit standalone sessions, keep camera capture on-demand (single frames / low-fps), and omit heavy phone features (gallery sync, RTMP). |
| **License boundary (`Apache-2.0` vs `AGPL-3.0`)** | Directly linking Visor's `core/*` code subjects the linked binary to AGPL-3.0. | Keep VDK companion modules Apache-2.0; isolate any direct Visor `core/*` reuse into a separate AGPL-3.0 standalone module/flavor or clean-room implementation. |
