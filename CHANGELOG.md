# Changelog

All notable user-facing changes are documented here.

## 1.3.0

### Playback and screen lighting

- Synchronize video with the OpenAL playback cursor, preserve film cadence and reduce FFmpeg
  transfer resolution before dropping frames. Distance changes no longer restart the decoder.
- Added opt-in navigation to Bilibili Live through WEB. Improved Chromium frame pacing, tab
  switching, and Modern UI compatibility. Blank pages and fully transparent backgrounds emit no light.
- Powered screens use sampled brightness for vanilla block light. This affects spawning; set
  `powered_screen_light = false` to disable it. Client-side reflections and video colour spill
  are controlled separately by `screen_optics` and disabled when an Iris shader pack is active.

### LCD configuration

- Added built-in JR East cabin and platform layouts, transfer badges, platform numbers and
  improved handling of long routes and skipped stops. Updated the external template and simulator.

- Edit routes and preview built-in LCD styles on one page. Apply keeps the panel open.
  Switching between independent ceiling faces preserves both drafts.
- Added Express, Route diagram, Metro, Night service and Airport layouts. Updated Classic,
  bounded departure rows on short boards and separated clocks from long station names.
- Drop a JSON, RMP, PNG or TXT file into the LCD editor. In the station mapping wizard,
  Enter moves to the next unmapped stop.

- Added four Melbourne platform layouts and three cabin layouts to the LCD picker.
  Retained the train configurator, directional service names, station scan radius,
  per-platform colors and optional station suffix hiding.
- Multiplayer protocol revision 16 combines train profile and display updates with
  WEB peer control and screen state removal. Update both clients and servers together.

### Screen controls

- Aim at a powered screen and press the rebindable G key to open an expanded view.
  Click the WEB or writable VNC preview to type, drag and scroll. Esc releases input.
- Added a live preview, Apply without closing, MP4 file drop, seek and volume sliders,
  video hotkeys and an explicit new-tab button. VNC passwords are masked in both consoles.
- Preserved address drafts across focus changes and panel rebuilds. Fixed mouse movement
  and held-button release in the host preview and dragging in external Chromium.

### WEB synchronization and security

- With an empty multiplayer WEB allowlist, public web addresses are accepted subject to HTTP
  settings; private and local targets remain restricted. A nonempty list limits allowed domains.
- Documented default URL/state pseudo-sync separately from opt-in peer frame distribution.
- Routed peer navigation and input through server distance, URL, access-control, and rate-limit
  checks, including actions originating on the elected render root.
- Replaced plaintext peer records with an HMAC-authenticated, AES-GCM-encrypted protocol; bounded
  listener concurrency, relay fan-out, latest-frame queues, action payloads, and reconnect attempts.
- Prevented cross-dimension UUID directory collisions and unsafe/short texture readback; multi-pane
  sessions now fall back to pseudo-sync instead of distributing an invalid partial frame.
- Preserved static frames across joins/reconnects and synchronized bounded Pointer Lock state while
  keeping Escape as an unconditional local input-release path.
- Added explicit stale-state removal and safe topology refresh without deleting screens at an
  unloaded chunk boundary.

### Reliability and build coverage

- Added atomic profile/VNC persistence with backup recovery; VNC credentials are session-only by
  default and persisted with owner-only POSIX permissions only when explicitly enabled.
- Restricted server traffic-template uploads to operators by default and added request limits for
  expensive or broadcast-producing endpoints.
- Added JUnit 5 hardening tests, Linux verification/client smoke CI, an executable Unix wrapper,
  pinned Gradle distribution checksum, and aligned NeoForge/MCEF dependency ranges.

## 1.2.1

### Secure on-demand media runtime

- Removed bundled JavaCPP/FFmpeg binaries from the universal mod JAR. VIDEO now downloads only the
  matching Windows, Linux, macOS, or Android ARM64 FFmpeg package on demand, with normal PKIX TLS
  and hostname checks, public-address DNS enforcement, exact size and pinned SHA-256 validation.
- Added a combined MCEF/FFmpeg startup progress screen, trusted-source retry, exact canonical manual
  URL, verified package import, and an explicit warning against invalid certificates/unknown sites.
- Starts verified FFmpeg preparation after Minecraft reaches its main menu, matching MCEF's
  startup-download lifecycle instead of waiting until the first VIDEO screen is configured.
- Added Pojav, FCL and ZL2 classification plus conservative Android defaults (854px, 15 FPS near,
  5 FPS far). Desktop MCEF remains disabled on Android; core displays and pure-Java VNC remain.
- Added positional audio to the external FFmpeg process backend and keeps VIDEO sessions in a
  loading state while their verified runtime is being prepared.

## 1.2.0

### Emergency compatibility layer

- Made MCEF an optional client dependency and isolated both MCEF and JavaCPP FFmpeg behind lazy,
  failure-caching backend factories. A missing or incompatible native backend no longer prevents
  MineScreen's core display features from starting.
- Added normalized detection for desktop, Win7, Pojav/Android, iOS, HarmonyOS, LoongArch and
  unknown runtimes. Unsupported environments avoid optional native initialization.
- Added an emergency installed-Chromium WEB backend with isolated profiles, loopback-only control,
  request-policy interception, resolved-address verification, tabs, input, screencasting and a
  rate-limited screenshot fallback for older Chromium builds.
- Added an emergency system `ffmpeg`/`ffprobe` video backend that reuses the bounded three-slot
  frame ring and persistent Minecraft texture. External compatibility video is intentionally
  muted when the native audio path is unavailable.
- Added pure-Java VNC lossless fallback when the JPEG/Tight decoder is unavailable.

### Player guidance and packaging

- Added `minescreen-client.toml` and an in-game Compatibility & Backends page for status, repeated
  detection, selecting existing executables and copying diagnostics.
- Added graceful loading/error textures and retained WEB thumbnails instead of leaving an
  unavailable client with a black screen.
- Added a no-MCEF first-frame client smoke target, platform-classification tests and optional-MCEF
  release-integrity validation.
- Updated the platform matrix and documented that MineScreen cannot bypass a launcher, Java 21,
  LWJGL or base Minecraft incompatibility. No browser or FFmpeg fallback is downloaded.

## 1.1.0

### Highlights

- Added a universal desktop build with FFmpeg natives for Windows x64, Linux x64/ARM64, and
  macOS x64/ARM64.
- Added responsive layouts to the screen, computer, text display, traffic display, ceiling
  display, and station-alias editors.
- Added traffic displays, carriage information displays, text/electric displays, door LCDs,
  ceiling displays, and the Create train light test panel.
- Expanded Create carriage support for moving displays, carriage-local interaction, schedule
  data, station binding, and moving positional audio.

### LCD Studio and traffic templates

- Added optional dynamic UTF-8 TXT notice overlays. They render over the existing traffic,
  RMP, station, or carriage layout without replacing its template or live train data.
- Added synchronized notice pages, duration/alignment controls, top/center/bottom placement, and
  fade, slide, typewriter, blink, or static transitions.
- Fixed `manifest.json` imports losing line widths, explicit `null` values, and custom style
  metadata.
- Separated text-size validation from line-width validation. Compatibility `size` values on line
  elements now retain widths up to 64 instead of being clamped to 4.
- Wrapped manifests now preserve unknown sibling fields instead of copying a fixed allow-list.
- Added forward-compatible, namespaced extension fields. Optional future primitives can declare
  `"optional": true` so older clients skip them safely.
- Added structural round-trip and multiplayer synchronization regression tests using real
  `script_scene_v1` manifests.
- Added safer template catalog/download throttling, bounded uploads, hash validation, and stale
  transfer cleanup.

### Media, web, and networking

- Verified real 1280×720 MP4 decoding with the packaged FFmpeg runtime.
- Fixed unrestricted private single-player HTTP navigation being rejected by the integrated
  server. LAN and dedicated-server defaults remain protected.
- Hardened payload list decoding and template transfer rate limits.
- Added a real client smoke run that requires MCEF/CEF initialization and a rendered Minecraft
  frame before passing.
- Removed the missing dynamic-audio resource warning while preserving runtime PCM streaming.

### Quality and packaging

- Added release-integrity, security-policy, template-sync, ETA, Tight-decoder, FFmpeg, LCD Studio,
  client, and dedicated-server verification gates.
- Added third-party notices and packaged license checks.
- Kept MCEF as an external client dependency; CEF native binaries are not bundled into MineScreen.

### Compatibility notes

- Multiplayer protocol is now revision 13. MineScreen clients and MineScreen servers must update
  together; media frames and local paths are still not relayed.
- Minecraft Java Edition 1.21.1, NeoForge 21.1.219, and Java 21 are required.
- MCEF NeoForge 2.1.6-1.21.1 is required on clients using MineScreen.
- Create remains optional. Create-specific features activate only when a compatible Create build
  is installed.
