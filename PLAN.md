# visor-wear Engineering Roadmap

Wear OS companion, Tile, complications and an optional standalone LTE client for [Visor](https://github.com/macedonga/visor) (`macedonga/visor`) and Ray-Ban Meta glasses. Everything here is checked against [`visor-kit` `0.1.3`](https://github.com/macedonga/visor-kit) (VDK) and the Visor sources.

_Last updated: 2026-12-10. Code for v0.1 – v0.5 is built (`:shared:test`, debug and release builds, and lint all green). It installs on the Pixel 11 Pro XL and Pixel Watch 4 LTE. Each version is tagged only after its hardware gate below passes._

---

## Status at a glance

| Version | Scope | Code | Hardware gate |
|---|---|---|---|
| **v0.1.0** | Data Layer bridge, Tile, battery complication, Photo/Video from the wrist | Built | Pending |
| **v0.2.0** | Full Tile (status, glasses + case %), **Live AI** wrist trigger, left-behind alerts, Find My Glasses | Built (free storage blocked upstream) | Pending |
| **v0.3.0** | Wrist viewfinder, wrist voice prompt (+ "ask about view"), assistant card, multi-pair switcher | Built | Pending |
| **v0.4.0** | Standalone LTE mode | **Partial.** Backup import, encrypted profile on the watch, and AI questions over LTE are built. **The direct BLE link to the glasses is not started.** | Pending |
| **v0.5.0** | Release pipeline, more complications, BLE hot/cold radar, unit tests, monitor hardening | Built | Pending |
| **v0.5.1** | One-button setup, plain-language hints, Material 3 Expressive + Material You, themed icons, security pass | Built | Pending |
| **v0.7.0** | Watch radar (no phone needed), "Live AI on / recording" chip on the watch face, Expressive connected buttons, phone title-bar and connect-error fixes | Built, on devices | Pending |
| **v0.7.1** | Fixes from the hardware test: ring via one connection + max volume, live-stream viewfinder, auto LTE Ask, smarter radar, Find tile, activity log | Built | Pending |
| **v0.7.2** | Glasses and case battery as the tile headline | Built | Pending |
| **v0.8.7** | Alarm fixes: it rang at home because the background monitor had no location (a watch-started service dropped location access) and the no-location fallback rang anyway. Now location access stays, the app asks for "Allow all the time", there is never an alarm without a fix, and it's faster (starts at disconnect, checks every 10 s, 50 m) | Built, installed | Pending |
| **v0.8.6** | **AI fixed** (Gemini now uses Google's native API, as Visor does; a leftover OpenAI address from the Visor backup was sending your Google key to OpenAI → 401), **Ask listens on the glasses**, Ring adds an instant glasses chime, Glasses light really switches off and Photo ends it first, Live AI back on the tile, edge button opens the watch app; removed: watch Gemini chat, phone-light toggles, watch viewfinder, Find tile | Built, AI verified on phone | Pending |
| **v0.8.4** | **One adaptive tile** (awake: Photo/Video/Ask/Light/Ring; asleep: Radar/Phone light/Ask/Retry; alarm: Silence), **Glasses light** (LED via a 30 s clip), Find tile removed, edge button opens the phone app, watch screen flashlight removed | Built, installed | Pending |
| **v0.8.3** | **Flashlight** (watch screen light, phone torch from app + watch), **new 2×2 tile** (Photo, Video, Ask, Light), Ask opens voice instantly, faster watch taps, Ring speaks immediately and ignores repeat taps, Live AI starts listening at once and stops waiting on a broken camera | Built, installed | Pending |
| **v0.8.1** | Left-behind **alarm** (walk-away detection, finder chirp at full alarm volume, full-screen Silence on phone + watch, silencing syncs), Ring explains closed glasses, no more reconnect spam to the watch | Built, alarm untested | Pending |
| **v0.8.0** | Watch talks to the glasses directly (Visor's AGPL core via submodule) + smart Auto / Phone only / Watch only switching; project relicensed AGPL-3.0 | Built, not yet tried on hardware | Pending |

### Review fixes applied to Antigravity's v0.2 work
- CI failed on every push because `gradlew` was committed without its executable bit. Fixed with `git update-index --chmod=+x`.
- The monitor used the `dataSync` foreground-service type, which Android 15+ caps at **6 h/day**, so all-day monitoring would have stopped. It now uses `connectedDevice`, plus `location` when allowed, and handles `onTimeout`.
- The last-seen location was read with `lastLocation` *after* the 30 s debounce, when the phone had already moved. It is now captured with `getCurrentLocation` at the moment of disconnect.
- The monitor didn't come back after a reboot or app update. Added `BootReceiver`, gated on a persisted "monitor enabled" flag.
- "Set Safe Zone" reused the monitor's permission launcher, so granting location also started the monitor. It now has its own launcher.
- Posture was reported as "in case" whenever `caseBattery` was present. It now relies on `charging`.

---

## v0.1.0 — Core companion (built)
`:shared` (`WearPaths`, `GlassesSnapshot`), the `:phone` VDK bridge (`VisorBridgeService`, `VisorStatePublisher`), and `:wear` (`WearMainActivity`, `VisorTileService`, `GlassesBatteryComplicationService`, `WearListenerService`, `WearStateStore`, `WearCommandSender`).

**Gate**
- [ ] Phone + watch APKs installed with the same signing key, and the Data Layer connects
- [ ] Grant scopes in the phone app (State, Camera, Voice, Conversations, Microphone, Pairs)
- [ ] Tile and complication update when the glasses connect, disconnect, or go into the case
- [ ] Photo and Video start/stop work from the Tile and from the app

## v0.2.0 — Full Tile, Live AI, left-behind (built)
- **Tile:** title shows the name and link state (switches to `REC` / `Live AI • listening`); the label shows `G %` / `C %` (plus storage when available); buttons are **Photo / Video / AI** and **Sync**.
- **Live AI, Track B (works today):** `LiveAiSession` in `:phone`.
  - Final `voice.transcripts()` (`Scope.MICROPHONE`) plus `camera.takeLivePhoto()` (`Scope.CAMERA`) go to the AI provider, and the answer comes back through `voice.speak()` (`Scope.VOICE`).
  - It keeps a short memory of the last 4 exchanges.
  - It doesn't listen while it is speaking, so it won't answer itself.
  - Say "stop" to end it; it also ends after 10 minutes idle.
  - Toggle it from the Tile, the watch app or the phone (`CMD_LIVE_AI_TOGGLE/START/STOP`).
- **Live AI, Track A (native Visor Live AI):** still blocked. VDK 0.1.3 can't start Visor's own `LiveAi` mode. Propose `assistant.live.start/stop` + `liveAiActive` upstream.
- **AI providers:** `AiClient` covers OpenAI-compatible `/chat/completions` (Gemini via `generativelanguage…/v1beta/openai`, OpenAI, Groq, OpenRouter, Grok, custom) and Anthropic `/messages` (Claude). Provider names and default URLs mirror Visor's `core/assistant/Providers.kt`. The key is stored with Android Keystore AES-GCM (`KeystoreBox`).
- **Left-behind and Find My Glasses:** see the review fixes above. Includes the 30 s debounce, Home Safe Zone, alerts on phone and watch, Ring Glasses, and Last Seen Map.
- **Free storage:** **blocked upstream.** VDK 0.1.3 doesn't expose `svc28` `DeviceState.storage`, and `Scope.RAW` isn't available on Android. The UI already renders `storageFreeMb` when it's present. Next: request `storageFreeMb/storageTotalMb` on `GlassesStatus` ([visor discussion #168](https://github.com/macedonga/visor/discussions/168)).

**Gate**
- [ ] Live AI from the Tile: speak a question, hear the answer on the glasses within about 5 s; "stop" ends it; the Tile button state follows
- [ ] Walking out of range alerts the phone and watch after about 30 s, with the correct map pin; no alert inside the Safe Zone
- [ ] Monitor still running after 8+ hours and after a reboot

## v0.3.0 — Enhanced companion (built)
- **Wrist viewfinder** (`ViewfinderActivity`): the phone grabs `takeLivePhoto` frames about every 0.7 s, downsizes them to 320 px JPEG and sends them as Wear messages. It stops when the screen closes, or after 90 s. Tapping the image takes a full photo.
- **Wrist voice prompt:** dictate on the watch with `RecognizerIntent` → `CMD_ASK` / `CMD_ASK_VISION` (with a camera frame) → AI on the phone → spoken on the glasses and shown on the watch's "Last Gemini Reply" card.
- **Assistant card:** the latest `assistant.turns` (`Scope.CONVERSATIONS`) and Live AI / wrist answers.
- **Multi-pair switcher:** `glasses.pairs` (`Scope.PAIRS`) is mirrored in the snapshot; tapping a pair on the watch calls `glasses.select(serial)`.

**Gate**
- [ ] Viewfinder shows frames at about 1 fps; tapping it takes a photo; closing it stops streaming (check the phone's battery and thermals)
- [ ] "Ask about view" describes what the glasses see
- [ ] Switching pairs works (needs two pairs of glasses)

## v0.4.0 — Standalone LTE watch mode (partial)
**Built**
- **Visor backup importer** (`shared/VisorBackup`). It matches Visor's `BackupCrypto` v1 exactly: `visor=1`, PBKDF2WithHmacSHA256 (10k–5M iterations; Visor uses 600k), AES-256-GCM with a 12-byte IV and 128-bit tag, and AAD `visor-backup:1:<kdf>:<iterations>:<saltB64>`.
  - It reads `assistant.{provider,model,baseUrl,apiKey,instructions}` and `credentials.{currentSerial,identities[].{serial,glasses_address,private_key_pem,device_public_key}}`.
  - It is covered by round-trip tests that mirror Visor's own encrypt function.
- **Phone → watch transfer:** "Send to Watch" sends the `StandaloneProfile` over the Wear message channel. The watch stores it with Keystore AES-GCM (`StandaloneStore`). "Forget Profile" wipes it.
- **AI over watch LTE** (`StandaloneActivity`): `ConnectivityManager.requestNetwork(TRANSPORT_CELLULAR)`, with sockets bound to that network. The watch asks by voice and reads the answer aloud with its own TTS.

**Remaining (moved to v0.6.0): direct glasses link**
- Talking to the glasses directly needs Visor's `core/protocol`, `transport`, `session` and `identity` code, which is AGPL-3.0, or a clean-room client written from `visor.macedonga.com/protocol/`.
- **Decision needed:** AGPL `:wear-standalone` module vs clean-room. Everything else stays Apache-2.0.
- The glasses keep a **single** companion link. The watch must connect only when you tap **Connect** (Disconnect is one tap). Check `NodeClient` first: if the phone is nearby, ask before taking over. Run it in a `connectedDevice` foreground service.
- Audio: on-glasses ASR transcripts, and answers played through the glasses speakers over HFP/A2DP.

**Gate**
- [x] Backup decrypts and maps correctly (unit tests)
- [ ] Import a real Visor backup (exported with keys) → Send to Watch → the profile shows the correct serial and provider
- [ ] Phone in airplane mode → watch on LTE → "Ask (voice)" answers aloud
- [ ] (v0.6) Connect Standalone → battery readout, voice and vision queries → Disconnect → phone Visor gets the link back with no pairing prompt

## v0.5.0 — Hardening & distribution (built)
- **Release pipeline:** `release.yml` runs on a `v*` tag. It runs tests, builds `assembleRelease` for phone and watch, signs both with the same key (`VISOR_WEAR_KEYSTORE_B64` + password/alias secrets, falling back to the debug key), and publishes a GitHub Release with SHA-256 sums. `build.yml` now runs `:shared:test`.
- **Complications:** glasses battery, **case battery** (ranged or short), and a **status word** (`AI` / `REC` / `ON` / `CASE` / `OFF` / `IDLE`). All three refresh on every snapshot.
- **BLE hot/cold radar** (phone): matches the glasses by Visor name, bonded address, or Ray-Ban/Oakley/Meta names, and shows RSSI with a Hot/Warm/Cool/Cold label. It only sees the glasses while they're awake and disconnected, which is when you need it.
- **Unit tests** (`:shared`): snapshot round-trip and forward compatibility, backup decryption, wrong passphrase, plain backups, provider URLs, request bodies, and answer parsing.
- **Watch haptics:** a double tick when Live AI toggles or a profile arrives.
- Version is `0.5.0` (`versionCode 5`) in both apps.

**Gate**
- [ ] Push tag `v0.5.0` → release has both APKs; they install over the debug builds only if signed with the same key, otherwise uninstall first
- [ ] All three complications appear on a watch face and update

## v0.5.1 — Easy setup, Pixel look, security pass (built)
- **One-button setup on the phone:** a checklist (Visor app → allow in Visor → background connection → AI → watch app) with a single **Set up** button that does the next missing step. The background connection starts by itself once Visor access is granted, and survives reboots. "Pause" lives under More.
- **AI picker:** Gemini (free), ChatGPT, Claude, Groq or OpenRouter chips, with the right model filled in and a "Get a key" link. Saving also copies the AI settings to the watch, so there's no separate "Send to Watch" step.
- **Watch:** four big buttons (Live AI, Photo, Video, Ask), with everything else under **More**. The status line says in plain words what's wrong ("Finish setup on your phone", "Glasses are in the case", "Add an AI key on your phone"). The Tile shows the same hint, and its edge button turns into **Fix**, which opens the app.
- **Pixel look:**
  - Phone: Material 3 Expressive (`MaterialExpressiveTheme`, Compose Material3 1.5.0), Material You colours from the wallpaper, follows light/dark, edge-to-edge.
  - Watch: Wear Material 3 with the watch's dynamic colours.
  - Adaptive icons with a monochrome layer, so Pixel **Themed icons** recolour them.
- **`install.ps1`:** one command installs the latest release (or `-Local` for your own build) on phone and watch, including guided watch pairing.
- **Security review results:**

  | Finding | Severity | Status |
  |---|---|---|
  | Glasses owner private keys from the backup were stored on the phone and sent to the watch, but nothing uses them yet | Medium | **Fixed.** Both copies are stripped; only serial/address are kept until v0.6 needs the keys |
  | A custom AI base URL could be plain `http://`, sending the API key unencrypted | Medium | **Fixed.** Only HTTPS counts as configured (unit-tested); Android also blocks cleartext |
  | Watch-supplied payloads (question text, pair serial) were unbounded | Low | **Fixed.** Capped at 2,000 and 64 characters |
  | Backup file read had no size limit | Low | **Fixed.** 8 MB cap, streamed |
  | Live AI sends everything the glasses hear and see while it's on | Privacy | **Disclosed** next to the button; 10 min idle auto-off; spoken "Live AI on/off" |
  | Exported components | — | Only the launcher, the Wear listener services (Play services only delivers messages from the same package and signing key), Tiles and complications (system-permission guarded) |
  | Secrets at rest | — | AI key and profile in Android Keystore AES-GCM on phone and watch; `allowBackup=false`; no logging anywhere in the app |
  | **Release signing falls back to a per-run debug key on CI** | Medium (updates) | **Open.** Each CI release would get a different key, so updates fail and need a reinstall. Fix: generate one release keystore and add the four `VISOR_WEAR_*` secrets |

## v0.7.0 — Built
- **Watch radar** (More → *Find nearby (radar)*): the watch scans for the glasses itself and buzzes faster as you get closer. Works with the phone left at home.
- **Ongoing activity chip:** while Live AI is listening or the glasses are recording, a chip shows on the watch face and in recents; tap it to return.
- **Expressive buttons on the phone:** the Live AI button and the Ring / Map / Radar connected group change shape when pressed (Material 3 Expressive).
- **Fixes from on-device testing:** the old system title bar showed above the app (double "Visor Wear"); a harmless reconnect was shown as "Can't reach Visor: The coroutine scope left the composition".
- **Moved to v0.8:** the direct watch-to-glasses Bluetooth session. Visor's connection stack is ~11,700 lines across `core:protocol`, `transport`, `session`, `identity` and `connection` (AGPL-3.0). Reusing it makes the watch app AGPL; writing a clean-room client is a much bigger job. That's your call.

## v0.7.1 — Fixes from your first hardware test (built)
What you reported, what was actually wrong, and what changed:

| You saw | Cause | Fix |
|---|---|---|
| "Ask" button made no sense | Live AI and Ask looked the same | Watch buttons now say **Live AI — talk hands-free** and **Quick question — say one question** |
| Viewfinder didn't work | It took a full "live photo" per frame. On hardware, both that and the real stream (`camera.live()`) fail with `join_failed` / "The Live is not running": Visor's **Live** session can't get its Wi-Fi Direct link to the glasses | Now uses the real live video stream (fast, saves nothing), with snapshots as a fallback, and says exactly what failed. **Still blocked on the Live link:** first check that Live works inside the Visor app itself (glasses out of the case, worn, phone Wi-Fi on) |
| Ring didn't work | The watch's Ring opened a second, separate Visor connection while the background one held the glasses | Ring, Photo, Video and Sync now go through the one background connection (tested: the command reaches the glasses). Ring also turns every glasses volume setting to **maximum**, rings 3×, then **restores your volume** (needs the new Settings permission: tap **Set up** once more) |
| LTE "no phone" should be automatic | It was a separate screen | **Quick question** checks whether the phone is reachable. If not, it asks the AI straight from the watch over LTE and reads the answer aloud. "Chat without phone" stays under More |
| Find glasses (radar) didn't work | Glasses connected to the phone don't broadcast at all, and the radar only matched by name | Radar recognises Meta glasses by their Bluetooth company IDs and service ID too. When the glasses are connected to the phone it says so and offers **Ring** |
| No app in the launcher | (You found it) | — |
| Tiles | One tile only | New **Find Glasses** tile (Ring / Radar / Open) next to the controls tile |
| Hard to debug | The app logged nothing | New activity log, tag `VisorWear` in logcat, with no secrets, questions or answers |

## v0.8.1 — Forgotten-glasses alarm (built)
- **Walk-away detection:** when the glasses disconnect, the phone saves where it is, then checks its location (every 30 s for 30 min, then every 2 min, for up to 3 h). It alarms once it's more than about 80 m away twice in a row (more if GPS is fuzzy). Glasses folded on your desk never trigger it. The old "I'm home" safe zone is gone: distance does that job, and leaving the glasses at home still alarms once you walk off.
- **The alarm:** a generated *finder chirp* (three fast 2 → 4.5 kHz sweeps per second, where hearing is most sensitive; sweeps with hard onsets are the easiest sound to locate). Plays on the alarm stream at max volume (restored afterwards), even on silent / DND, with continuous vibration and a full-screen **Silence** screen on the phone and the watch. Silencing either side silences both; the glasses reconnecting silences it too; 10 min safety cap.
- Phone → Find my glasses → **Test alarm (phone + watch)**. On Android 14+, allow "full-screen alerts" once (the app offers the button).
- **Ring** now says "Glasses are closed or asleep — can't ring" instead of failing. Closed glasses go into deep sleep and stop broadcasting, so ring and radar can't reach them. That's the glasses' firmware; the alarm is what covers it.
- Visor retries the connection every ~13 s while the glasses are folded. The phone no longer forwards each retry to the watch, which was waking the watch, tile and complications 5× a minute.

## v0.8.3 — Your v0.8 feedback (built)
- **Why it was slow:**
  - **Ring** listed and set every volume setting before it spoke, and every extra tap queued three more phrases. It now speaks immediately and raises volume once per connection (left at max, as you asked). Repeat taps say "Already ringing".
  - **Live AI on/off** waited for the glasses to finish saying "Live AI on" before it listened. Each answer also waited up to 8 s for a camera frame that always fails while Visor's Live won't start. Now it listens at once and skips the camera after the first failure.
  - **Watch taps** looked up the phone on every tap. The phone's ID is now cached, and the tile says "Taking photo…" right away.
- **Tile:** a 2 × 2 grid with Photo, Video/Stop, Ask and Light, and More (or End Live AI) on the edge button. "AI" was Live AI, a hands-free conversation; Ask now opens straight into voice for one question.
- **Flashlight:**
  - Watch: Light (white, tap for red), from the tile or the app.
  - Phone: a switch in the app.
  - The watch can switch the phone's torch on to find the phone.
  - The glasses' LED is a privacy light that apps can't control.

## v0.8.4 — One tile, glasses light (built)
- **Only one tile now.** It changes with the glasses' state, so finding tools appear when they're asleep or away, and the Find tile is gone.
- **Glasses light:** the LED lights only during capture (privacy rule, no LED command in the protocol), so Light records a clip of up to 30 s. It works through the phone or the watch's direct link.
- **Ring** shows only while the glasses are awake: closed glasses can't hear it.
- **Phone app** button on the tile edge opens the phone app via `RemoteActivityHelper` (`visorwear://open`).

## v0.8.7 — Alarm: no false alarms at home, faster when you leave (built)
- **What went wrong (17:40 test):** the glasses disconnected and the monitor had no location. The monitor runs in the background, so it needs location "Allow all the time"; also, each watch command restarted it without the location type. With no fix it fell back to alerting, and that fallback set off the watch's full alarm while you were at home.
- **Fix:**
  - the service keeps the location type once it has it
  - Find my glasses has an "Allow location all the time" button
  - with no fix there is only a silent note, never an alarm
- **Faster:**
  - watching starts at the disconnect (no 30 s wait)
  - location is checked every 10 s for the first 10 min
  - the alarm goes off at 50 m: two readings in a row, with the bar raised when GPS is fuzzy indoors

  Expect the alarm about 20 s after you pass 50 m.

## v0.8.6 — Fixes from testing v0.8.4 (built)
- **AI never worked:**
  - **Cause:** the imported setting said Gemini, but its address was OpenAI's (left over in the Visor backup), so OpenAI refused the Google key (401). Everything then answered "couldn't reach the assistant".
  - **Fix:** visor-wear now ignores another provider's leftover address and calls Gemini's native `generateContent`, like Visor.
  - **Checked:** "Test AI" on the phone answered OK.
  - **Easier to debug:** errors are spoken and logged in plain words, keys masked. adb check: `su -c am broadcast -n com.logix727.visorwear/.phone.AiCheckReceiver`.
- **Ask** listens on the glasses' mic (one question, 15 s), not the watch: the watch's speech screen opened Gemini.
- **Ring:**
  - glasses notification chimes start at once (needs the new Notify scope: tap Set up in the phone app once)
  - the spoken beeps follow; glasses speech takes a few seconds to start.
- **Glasses light:** the off command is confirmed from the glasses' status and retried. Photo ends the light or recording first, then takes the photo. The LED blink pattern comes from the glasses' firmware.
- **Removed:**
  - watch "Chat without phone" (Gemini on the watch)
  - the phone-light toggles: the OS has them
  - the watch viewfinder: it needs Visor's Live, which fails with `join_failed` on this phone. It comes back when Live works.

## Next up (to do)
1. **Live AI reliability:** measure the glasses' TTS delay. Use the phone's own speech recogniser if Visor's transcripts lag, and add a first-run explainer on the watch.
2. **Viewfinder / camera for AI:** blocked on Visor's Live Wi-Fi Direct join (`join_failed`). Test Live inside Visor itself.
3. **Alarm:** test on hardware (Find my glasses → Test alarm), and add an optional torch strobe while it rings.
4. **Direct link:** send the key (phone → More → Watch without phone) and run the v0.8 checklist.
5. **Tile icons** and a battery arc.
6. **Release signing key** (needs your OK to create GitHub secrets).

## v0.8 — Watch talks to the glasses itself + smart switching (built, needs hardware test)

**What was built**
- `external/visor` submodule (logix727/visor, `main`) included as a composite build; the watch links `core:connection`, `core:identity` and `core:transport`. Watch minSdk is now 31.
- Watch `direct/`: `DirectLink` (GlassesConnection + Shutter, state → snapshot with `route = "direct"`), `DirectLinkService` (foreground `connectedDevice`, 20 s grace in Auto, checks every 15 s and hands back when the phone returns), `LinkSwitcher`, `LinkMode`.
- The phone advertises the `visor_wear_phone` Wear capability. The watch gets `onCapabilityChanged` the moment the phone leaves or returns, so switching needs no polling while the phone is around.
- Phone → More → **Watch without phone**: pick a Visor backup and enter its passphrase. The current owner identity goes straight to the watch, is never stored on the phone, and is sealed in the watch Keystore (alias `visorwear.identity`).
- Watch → More → **Connection: Auto / Phone only / Watch only**, with "Now: via phone / direct from watch". The status line and tile show "direct".
- In direct mode, Photo and Video run on the watch (Visor's `Shutter`). Live AI, Ask-through-glasses, Ring and the viewfinder still need the phone; the watch's own LTE AI covers Ask.
- Licence: LICENSE is AGPL-3.0; README explains; CI checks out submodules; `install.ps1 -Local` initialises the submodule.

**Known unknowns (only the glasses can answer)**
- Whether the glasses accept a second Bluetooth host (the watch) with the same owner key without re-bonding. If they demand a bond, add a "Pair glasses to watch" step that uses Visor's setup bonding.
- Visor on the phone keeps reconnecting while it's in range. Auto avoids the fight by only taking over when the phone is gone; "Watch only" with the phone nearby needs the phone's Bluetooth off.

### Original plan
**Decision: reuse Visor's AGPL code.** That's the proper route: it's proven on these glasses and keeps us in step with upstream.

*Licence consequence:* visor-wear moves from Apache-2.0 to **AGPL-3.0** (allowed: Apache-2.0 code can go into an AGPL project, and you own this repo). The source must stay public, which it already is. Keep Visor's copyright headers on copied files.

**How (in order)**
1. Add Visor's `core:protocol`, `core:transport`, `core:session`, `core:identity` and `core:connection` (~11.7k lines) as a Git submodule pointing at `logix727/visor`, built as Gradle included builds. No copy-paste, so upstream fixes flow in.
2. Check that they build for Wear OS (minSdk 31 for the watch module; the Pixel Watch 4 runs Wear OS 6 / API 36), then trim Android-phone-only bits behind an interface.
3. Watch pairing: the glasses' owner key moves **only by your explicit action** (phone → watch, Keystore-encrypted, never in backups). This is the one place the private key is ever used.
4. **Smart switching** (your request): one `GlassesLink` interface with two routes, *Phone* (today) and *Direct* (watch Bluetooth).
   - **Auto (default):** use Phone while the phone is reachable and holds the glasses. Fall back to Direct when the phone is gone for more than about 20 s (left at home, airplane mode, out of range). Hand back when the phone returns.
   - **Manual:** a toggle on the watch (Auto / Phone only / Watch only), also on the controls tile.
   - **Only one owner at a time:** before Direct connects, the phone is told to let go (and vice versa), so the glasses never get two hosts fighting.
   - The status line always shows the route: "via phone", "direct", or "LTE AI".
5. Battery guard: Direct mode keeps Bluetooth active and costs watch battery. Show an estimate and drop back to Phone automatically when it's available.

**Test checklist for v0.8:** phone in pocket → controls go via phone · phone in airplane mode → watch takes over in under 30 s, photo and ring work · phone back → hands back with no double connection · manual "Watch only" holds.

## Roadmap after v0.5

**Next up (small, high value)**
1. **Release key:** create the keystore and repository secrets, then tag `v0.5.0`.
2. **Hardware fixes:** whatever breaks in the test pass (logs go to `C:\dev\pixel11\visor-wear-logs`).
3. **Live AI on the Tile, start to finish:** confirm the `takeLivePhoto` payload format on real hardware and tune the mute window.

**v0.6 — "no phone" for real**
4. **Direct BLE glasses session on the watch** (the remaining part of v0.4). Needs the licence decision: AGPL module or clean-room client.
5. **Watch-side radar** in standalone mode.
6. **Native Live AI (Track A)** and **free storage**: upstream requests or PRs to `macedonga/visor` / `visor-kit`.

**v0.7 — polish**
7. Expressive components: button groups and shape-morphing buttons on the phone; an Expressive edge-hugging button on the watch.
8. Wear **ongoing activity** chip while Live AI or recording is running (shows on the watch face).
9. Lint clean-up (KTX `edit {}` / `toUri()`, `WearRecents` flags).
10. Optional Play internal-testing track, so the watch app installs itself from the phone.

**Separate project — Pixel-themed Visor fork** (`C:\dev\visor-fork`, `logix727/visor`, AGPL-3.0, `upstream` = macedonga/visor)
11. Material 3 Expressive theme with Material You dynamic colour (Visor has no dynamic colour today), a themed monochrome icon, and edge-to-edge screens.
12. Keep the fork rebased on upstream; offer the theming upstream as an opt-in setting so the fork doesn't drift.

---

## Google Find Hub ("Find My Device")
The glasses **cannot** be added to Find Hub by any app. Find Hub only enrols accessories whose firmware implements Google Fast Pair with the Find Hub Network (FMDN) extension. These devices go through Google's partner NDA and third-party lab certification, and Google offers no SDK or API for other devices. Ray-Ban Meta firmware implements neither, so neither Meta nor any third-party app can enrol them.

Ways around it:
- Use visor-wear's left-behind alerts, last-seen pin, Ring, and the BLE radar.
- For offline, crowd-sourced tracking, keep a Find Hub tag (Pebblebee/Chipolo card, Moto Tag) in the charging case.

Sources: [Find Hub partner guide](https://developers.google.com/nearby/fast-pair/landing-page-find-hub), [Find Hub Network accessory spec](https://developers.google.com/nearby/fast-pair/specifications/extensions/fmdn).

## Risks & mitigations

| Risk | Mitigation |
|---|---|
| Glasses allow only one companion link at a time | The standalone link connects only on a manual tap, with a phone-proximity check and one-tap Disconnect |
| Live AI answering its own speech | No listening for the length of the TTS plus 1.5 s; only final transcripts with 2+ words count |
| Viewfinder/Live AI cost (thermals, battery, data) | Frames on demand only; 90 s viewfinder cap; 10 min Live AI idle stop; `throttling` shown in the phone UI |
| API key exposure | Keystore AES-GCM on phone and watch; never logged; backup passphrase cleared after use |
| AGPL boundary | Companion stays Apache-2.0; any reuse of Visor `core/*` goes into a separate AGPL module |
| VDK `takeLivePhoto` payload format not yet verified on hardware | `FrameGrabber` accepts base64 `data` or a content `uri` |
