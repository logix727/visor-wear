# visor-wear Roadmap

## Phase 1 — Companion App, Tile & Complication (Current)
- [x] `:shared` contract (`WearPaths`, `GlassesSnapshot`)
- [x] `:phone` VDK bridge (`VisorBridgeService` + `PhoneMainActivity` with `RequestScopes`)
- [x] `:wear` Wear Compose Material 3 app (`WearMainActivity`)
- [x] `:wear` Wear OS Tile (`VisorTileService`) with Photo / Video / Sync actions
- [x] `:wear` Watch face battery complication (`GlassesBatteryComplicationService`)
- [ ] Real-device validation on Pixel 11 Pro XL + Pixel Watch 4 + Ray-Ban Meta Gen 3

## Phase 1.5 — Live Wrist Viewfinder & Assistant Feed
- [ ] Stream throttled 1–2 fps JPEG previews from `visor.camera.live()` over Wear `ChannelClient` to the watch screen for framing shots.
- [ ] Mirror recent Gemini assistant Q&A snippets from `Scope.ASSISTANT` onto a watch card (`WearPaths.ASSISTANT_LAST`).
- [ ] Voice-speak trigger (`visor.voice.speak`) and custom wrist Gemini prompt input via Wear OS voice input.

## Phase 2 — Standalone LTE Watch Mode (Experimental)
- [ ] Extract Visor's Kotlin BLE/protocol/session/assistant modules (`core/protocol`, `core/transport`, `core/session`, `core/identity`, `core/assistant`) or depend on upstream exports.
- [ ] Import Visor's encrypted backup bundle onto the watch so the watch shares the glasses' existing owner identity keys (no re-pairing or Meta login required).
- [ ] Explicit **Watch Connect / Disconnect** toggle so the watch takes over the single BLE companion session over LTE only when the phone is left at home.
