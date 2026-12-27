<p align="center">
  <img src="src/main/resources/minescreen.png" alt="MineScreen Canvas logo" width="192">
</p>

# MineScreen Canvas

[简体中文](README_ZH_CN.md)

MineScreen Canvas is a client-first display mod for Minecraft Java 1.21.1 and NeoForge. It lets
you build screens in the world and use them for web pages, local video, VNC desktops, or a clear
IDLE test pattern. Adjacent screens can form one canvas, while cable-linked screens can be arranged
as independent panes or as one panoramic display.

> [!NOTE]
> This project was written with assistance from AI coding tools. All code, dependencies, media
> behavior, and security settings still require human review. Please report reproducible issues
> with your Minecraft version, NeoForge version, mode, and client log.

> [!WARNING]
> WEB, VIDEO, and VNC sources are normally opened by each player's client. The optional WEB peer
> mode sends encrypted JPEG frames directly between nearby clients; the Minecraft server never
> carries those frames. Local file paths, passwords, cookies, and browser storage are not included
> in synchronized state.

## Install

1. Install Minecraft Java 1.21.1 with NeoForge 21.1.219.
2. Put `minescreen-1.3.0.jar` in the client `mods` folder.
3. For full WEB support, install the official MCEF NeoForge mod `2.1.6-1.21.1` on the client.
4. Start the game once, then configure MineScreen from `Mods -> MineScreen -> Config`.

MCEF is now an optional, recommended client backend. Without it, MineScreen still starts and keeps
IDLE, text, traffic, electric-light and pure-Java VNC features. MineScreen can use an already
installed Chromium-family browser as a muted emergency WEB backend. FFmpeg is no longer embedded
in the mod JAR. After the normal Minecraft main menu appears, MineScreen downloads only the matching platform package from a
small HTTPS allow-list, rejects private-address DNS results, validates the certificate/hostname,
size and release-pinned SHA-256, then runs the extracted `ffmpeg` + `ffprobe` without a shell. It
never downloads a browser. An existing system FFmpeg pair can still be selected manually.

## First screen

1. Place a Screen block and connect its cable network to a powered redstone source or lever.
2. Place adjacent Screen blocks with the same facing to form a canvas automatically. Missing tiles
   remain empty instead of producing fake black geometry.
3. Look at a powered screen, then hold Shift and right-click, or use the Screen Configurator item.
4. Choose IDLE, VIDEO, WEB, or VNC and press Apply to preview or Save & close to return.
5. A connected Computer opens the larger control panel. Its preview remains visible when the GUI
   is closed.

The screen is black while unpowered and cannot be configured from the screen itself until power is
restored. The Computer panel can still be opened and will explain the power state.

## Modes

### IDLE

IDLE is the safe starting mode. It draws color bars, orientation lines, a centered `IDLE` label,
and—when supplied—your transparent artwork in the lower gray test area. It opens no network
connection and is useful for checking facing, rotation, joins, and empty spaces.

### VIDEO

VIDEO plays a local MP4 through FFmpeg. It supports play/pause, seeking, looping, a configurable
resolution, positional audio, and a maximum of 30 FPS. Opening or seeking while paused shows a still
frame, and playback can restart after reaching the end. The file path and downloaded runtime stay on
the client and are never sent to a server.

Large video screens default to a preset near or below 1080p in pixel count to reduce FFmpeg frame
transfers and texture uploads. Choose 100% in the editor or computer for full canvas resolution.
Video follows the OpenAL playback cursor, not FFmpeg startup time. Silent playback uses a local
clock. The GPU enlarges low-resolution video instead of piping upscaled frames through FFmpeg.
If local playback persistently falls behind, MineScreen reduces transfer resolution before reducing
frame rate for that session. Screen aspect, audio speed and saved settings are unchanged.

24/25 FPS video keeps its native cadence. Switching distance changes presentation frequency without
restarting FFmpeg. Small screens beyond half render distance use `video_far_fps` (5–30, default
15 for new configurations). Existing values are preserved.

**Screen optics without shader packs:** nearby stationary panels approximate a view-dependent glass
reflection using environment colours. VIDEO adds soft edges, highlight bloom and colour spill onto
nearby solid block faces, with collision-shape occlusion checks. This is not a mirror or full-scene
ray tracing. Moving contraptions, legacy oversized anchors and multi-screen panoramas are excluded.
An active Iris shader pack disables the effect; set `screen_optics = false` in `minescreen-client.toml`
to disable it manually.

Powered screens now emit **content-dependent vanilla block light**: VIDEO samples perceptual luma
from the current frame and reports only a 0–15 level; black emits 0, white reaches 15, and red, green
and blue map to different levels by luminance. VNC, MCEF and external Chromium also sample frames.
`about:blank` (also accepted as `about://blank` in the address field) emits no light. Transparent
web backgrounds composite over black, while explicit white stays white. On older OpenGL without
texture swizzle, MCEF retains its opaque browser background. The IDLE test pattern emits level 5.
Light reports contain only the scalar level, not pixels, colours, media paths or credentials.
Dynamic block light affects spawning; set `powered_screen_light = false` in the server or single-player
`minescreen-common.toml` to disable it. Vanilla's LightEngine is monochrome; coloured illumination
is produced by the client optics layer.

### WEB

WEB prefers MCEF's off-screen Chromium renderer. Its emergency backend controls an already-installed,
isolated Chromium process through a loopback-only internal interface. Both support HTTPS/HTTP according to configuration,
navigation, pop-up links as MineScreen tabs, tab switching, scrolling, clicking, keyboard focus,
and browser Pointer Lock when a page requests relative mouse movement. Press Escape to leave input
capture. See **Multiplayer behavior** for the distinction between state pseudo-sync and optional
peer frame distribution.

Large WEB screens without a manual resolution override use a preset at or below roughly 1080p in
pixel count to reduce browser painting and texture uploads. Select 100% in the editor or computer
for full resolution. VNC is unaffected.

MCEF can show the main page after its first contentful paint, without waiting for slow subresources.
The muted external Chromium fallback starts in the background. New client configurations target
up to 30 FPS; existing `external_web_max_fps` values in `config/minescreen-client.toml` are preserved.
For smoother scrolling try 30; use 15 to reduce CPU usage. This is a time-based cap, not a frame
skipping ratio. It does not control MCEF or a separate desktop Chrome/Edge session.

**Bilibili Live (experimental)**: In the screen editor or the computer's Content tab, choose
**Web → Bilibili Live**. Enter a room number, paste a `live.bilibili.com` room link or choose
**New Year’s Eve · 1231** (room `21738461`, not a replay). **Player only** opens Bilibili's
activity player with the selected comment setting. Use **Open full room** for other short IDs
or sign-in, and the ordinary address bar for event pages. This uses normal WEB policies and
does not extract streams. Playback depends on availability, account access, site restrictions
and browser codecs. Click Play in the preview if autoplay is blocked.

### VNC

VNC connects from the client to an RFB server. Tight-style rectangle decoding and configurable
refresh limits are used to reduce bandwidth. Credentials are session-only by default and are never
sent through MineScreen's multiplayer state. Enabling `remember_vnc_credentials` stores them in a
client-local plaintext file with owner-only POSIX permissions where supported; use a TLS tunnel for
untrusted networks. Upgrades retain but ignore an existing credential file while the option is
disabled; delete `config/minescreen-vnc-credentials.json` and its `.bak` file to erase it.
Also remove the legacy `config/webdisplays-vnc-credentials.json` if present.

### Synchronized text boards

The Synchronized Text Board and Animated Text Board are lightweight public-information devices.
Right-click one to edit up to 512 characters, text/background colors, font size, animation and
speed. Same-facing, adjacent boards of the same kind automatically join into one logical canvas;
the deterministic master renders the complete text once and the other tiles do not duplicate it.
The server synchronizes those parameters and one start game time; each client renders static
wrapping, marquee, pulse, or warning-flash animation locally, so no text-frame video stream is sent.

Text Boards and Traffic Displays are the two flat display families that support two readable sides.
Their back can be disabled, mirror the front content, or use independently edited content. Ordinary
VIDEO/WEB/VNC Screen blocks remain intentionally single-sided.

Traffic Displays provide structured transit fields (service, destination, current/next stop, ETA,
status and a template ID). `Station_Next` resolves a nearby or LCD-Studio-bound Create station,
filters train types and displays Create's live departure predictions. `Station_Map` renders an RMP
or declarative route map and highlights the current station and next destination. Boards associated
with one Create station share a cached timetable snapshot instead of scanning per tile or frame.

The traffic editor puts the route fields and built-in LCD galleries on one page. Try sample
fills the manual fields and Undo sample restores the original values. Apply or Ctrl + S keeps
the editor open. Independent ceiling faces retain their drafts when switching sides and save
together. Manual previews use your current text. Live tables and maps show examples. Apply
custom templates to see them in the world. In the station wizard, Enter skips to the next
unmapped stop.

Choose **Standard LCD** for the six general layouts or **Melbourne** for four platform
and three cabin designs. Selecting a Melbourne platform design opens the live departures
page. Use the scan radius button to switch between 32, 64, 128, 256 and 512 blocks.
The line field accepts `@line`, `@train` and `@dest`. Enter multiple platform colors in
order, separated by commas. The advanced suffix option hides the last underscore and
following text on screen while preserving the full Create station name.

Choose **JR East** and switch the display role at the top. No files are needed. In manual mode,
use **Try sample** for the Yamanote example.

- **Platform** works best on a **4×1** wall. Put the number on either side or leave it blank to
  read a station suffix such as `Osaki_2`. For two manual rows, try line `JB Sobu（Local）`,
  destinations `JB39 Chiba;JB33 Tsudanuma` and times `13:50;13:55`. Station codes are optional.
  Status supplies the ticker.
  - Live mode reads the first two trains at the bound station. Auto cycles available departures,
    positions and notices every five seconds. An ETA of 20 seconds or less takes priority unless held
    at a signal. Local, Yamanote, Rapid / Express, Approaching and Notice can also be selected directly.
  - Icons indicate a confirmed stop or inbound leg, not precise distance. Missing train data does not
    produce guessed positions. The trains, times and notices in **Try sample** are illustrative.
- **Onboard** keeps a 16:9 panel. E235 Auto rotates every five seconds through Arrival Arc,
  Next Stops and route overviews. Short journeys omit overviews and only circuits include the loop map.
  Passed stops fade and skipped stops are omitted. Approaches and signal holds take priority;
  on arrival the formation page highlights the current car when carriage data is available.
  Unassembled boards use manual fields, not nearby platform departures. Door, ceiling and
  carriage displays retain onboard layouts. Platform facilities are illustrative.

In **Transfers**, enter `Shinagawa=Keikyu,Tokaido;Tokyo=Chuo`. Use the station names as
shown on the LCD. Platforms match the current station; onboard pages match the next or
arriving stop. Route maps mark interchange stops with outlined circles. Create supplies the station,
not the transfer list. Transfers and the status (wall) or notice (ceiling/door) share a
92-character budget when transfers are set. In the JR wall editor, TXT notices are under
**Appearance & more**.

External traffic layouts use declarative JSON plus optional PNG artwork under
`config/minescreen/traffic_templates/<template_id>/`. The importer accepts Rail Map Painter's native
`RMP_*.json` projects as a simplified station/line layer, and MineScreen `.js` generators that are
compiled once into bounded text/rectangle/line scenes. RMP remains the static map layer; MineScreen's
current/next stop, ETA, status, multiplayer timing and carriage behavior remain the live layer.

Imported JavaScript runs only in a disposable 64 MiB child JVM with class/file/network access denied,
then the source is discarded. It is never run from a server, browser, world tick or renderer. See
[Traffic templates](TRAFFIC_TEMPLATES.md) for the exact limits and the non-pixel-perfect RMP boundary.

Multiplayer can synchronize validated `script_scene_v1` manifests by SHA-256. The server requests
24 KiB chunks only for a missing hash and persists the bounded declaration in the world folder.
JavaScript source, local paths, RMP projects, PNG sidecars and rendered frames are never uploaded or
executed remotely. By default only permission-level-2 operators may add or replace this server
cache; `traffic_template_upload_op_only` can relax that policy on trusted servers.

Traffic and carriage displays can also import an optional UTF-8 TXT notice overlay from the
“Dynamic notice · TXT” field. The notice is drawn as a synchronized translucent strip over the existing
template; it does not replace the route map, station board, ETA, or live train animation. Pages use
`---` separators and may configure timing, transitions, alignment, and top/center/bottom placement.

### Electric Light Board

The Electric Light Board is a separate, single-sided LED/neon text device with a dark panel, cyan
full-bright output, scanlines and synchronized static/marquee/pulse/alert animation. It joins only
other Electric Light Boards, so it cannot accidentally merge with ordinary or animated Text Boards.

### Ceiling carriage display

The Ceiling Display is an equilateral-triangular-prism carriage display. Its two sloped faces can
show linked or independent traffic/MEDIA content, while the mounting face stays blank. Segments only
join along their selected horizontal axis, making the shape predictable in narrow vehicle interiors.
It is powered by default and does not require a redstone cable. A separate 45-degree single-sided
Door LCD joins only matching doorway panels and never merges with the 60-degree prism. In Traffic
mode on a Create carriage, both forms read the owning train's live navigation destination. The
traffic-only Carriage Arrival Information Strip is a horizontally joining, above-door layout that
automatically shows the Create train name/type, consist length, terminal, next and upcoming stops,
ETA, and remaining dwell time. Its terminal is inferred from ordered schedule predictions, with the
manually configured destination retained as a fallback for wildcard destinations. An optional
passenger notice (for example, a limited-express ticket requirement) is stored separately and is
not overwritten by arrival state. Displays switch to an arriving/prepare-to-alight notice inside a
configurable 10–120 second ETA window (10 seconds by default). Sloped-face WEB/VNC pointer mapping
is still experimental.

## Using the controls

Expanding the preview keeps unsaved fields intact. Seeking, volume, pause and browser navigation take effect immediately and survive Cancel. Drag the seek bar to choose a time and release to jump.

| Action | Result |
|---|---|
| Crosshair on a powered screen | The crosshair is the virtual pointer position. |
| Left click | Click the screen. Hold a supported pickaxe in the main hand to mine the Screen instead. |
| Mouse wheel | Scroll the focused WEB/VNC surface. |
| G while aiming at a screen | Expand the current content or open the editor for an idle screen. Rebind under Controls. |
| Shift + right-click | Open the editor with a live view of the applied content. |
| Click a WEB or writable VNC preview | Use the mouse, drag, scroll and type. Press Esc to release input, then Esc again to return. |
| Ctrl + L / Ctrl + S | Select the source field / apply without leaving the editor. Release preview input first. |
| Enter / Shift + Enter in the web address field | Navigate / open a new tab in a running browser. |
| Drop one MP4 into the editor | Fill in the local path. Press Apply to play it. |
| Space / Left or Right / M | Play or pause video / seek five seconds / toggle mute outside text fields. |
| Right-click Computer | Open the host panel. |
| Right-click Fixed Keyboard | Enter keyboard input mode. |
| Hold the handheld Keyboard item | Route keyboard input to the screen while focused. |
| Escape | Release keyboard focus or browser Pointer Lock. |
| Right-click a Text Board | Open its server-validated text/style editor. |
| Adjacent same-facing Text Boards | Automatically join into one synchronized text canvas. |
| Right-click a Traffic Display | Edit route fields and select an LCD style. |
| Traffic editor “Dynamic notice · TXT” | Import or clear an optional dynamic TXT notice without changing the base template. |
| Traffic editor mode buttons | Select Manual, `Station_Next`, or `Station_Map`; live modes can bind a Create station. |
| Right-click the back of a Text/Traffic Display | Edit the independent back when two-sided mode is enabled. |
| Shift + right-click a Ceiling Display | Configure either sloped face and choose traffic or MEDIA content. |
| Shift + right-click a 45° Door LCD | Configure its single face; Traffic mode follows the assembled train's next stop. |
| Right-click a Carriage Information Strip | Edit fallback route data and an optional passenger notice; the assembled train schedule is read automatically. |
| Right-click an Electric Light Board | Edit its single-sided luminous text and animation. |

When a browser requests Pointer Lock, MineScreen aims at the physical screen that contains the
logical canvas center. This works across rotations, irregular layouts, gaps, and different screen
faces; it does not simply aim at the master block.

## Joining and multi-surface layouts

- Same-facing adjacent Screen blocks join automatically.
- A Computer and Screen Cables can connect screens on different faces.
- Host layouts include free panes, horizontal panorama, vertical panorama, and custom positions.
- A missing or disabled tile stays empty; it does not render an opaque area in the air.
- One host network can expose multiple regions, allowing different panes to play different content.
- Ordinary Screen blocks are single-sided; only Text/Traffic Displays have optional front/back content.

## Create carriages (experimental)

MineScreen can render an adjacent same-plane screen group from Create's client-side contraption
world. The carriage transform is supplied by Create while MineScreen keeps the existing VIDEO/WEB
session and texture alive across assembly. Moving screens currently remain active while rendered,
because virtual contraption redstone does not continuously tick like the normal world.

With Create 6.0.9 or newer installed, MineScreen uses Create's public contraption transform API for the
current world-space canvas bounds, screen audio source, and cable-connected carriage speakers.
Visibility and Chromium window activity therefore follow the carriage instead of its assembly site.

Moving same-plane screens now also accept crosshair clicks, wheel input, and the handheld Keyboard.
The world ray is transformed into carriage-local coordinates and Pointer Lock converts the selected
canvas center back to the carriage's current world position. Fixed Keyboards, carriage redstone,
cross-face Computer networks, and stricter contraption-block occlusion remain future work.

## Multiplayer behavior

MineScreen is designed as a client mod with an optional server installation. In multiplayer, install
MineScreen on the server when authoritative screen state and permissions are required.

- **Pseudo-sync (default):** the server persists the screen ID, layout, content type, active WEB URL,
  playback state, access policy, and a shared game-time reference. Each client opens the URL in its
  own browser. DOM state, cookies, login sessions, local storage, advertisements, and pixels can
  differ, so frame-perfect identity is not promised.
- **Peer frame mode (opt-in):** `web_peer_distribution=true` elects a control-authorized nearby
  client as the preferred render root. JPEG frames and bounded tab metadata travel over an
  authenticated AES-GCM peer tree. Navigation and input still traverse the Minecraft server for
  distance, URL-policy, access-control, and rate-limit checks. A missing or stale peer frame falls
  back to the client's independent browser. Peer frames currently cover the single-pane layout;
  multi-pane layouts and non-MCEF emergency backends deliberately use pseudo-sync until composited
  frame capture is implemented.

The active URL is shared metadata. Do not put passwords, bearer tokens, or other secrets in its
query string or fragment.

Peer mode is disabled by default because it exposes participants' observed network addresses and
page pixels to relay peers. Encryption protects each direct link; it does not make a participating
relay unable to see or replace the frame it forwards. Directory entries must be literal IP
addresses; a public server connection cannot redirect peer sockets into the client's loopback or
private network. MineScreen does not provide NAT traversal; port forwarding, proxies, and carrier
NAT may prevent direct links, in which case clients retain pseudo-sync.

## Security and configuration

Multiplayer and LAN WEB screens allow public HTTP and HTTPS when `domain_whitelist = []`.
Prefer HTTPS. A nonempty list always limits WEB to the listed hosts and their subdomains, even
with `disable_whitelist` enabled; listed HTTP sites also require `allow_http`. Servers validate shared
URLs and clients also check redirects and subresources. Include required CDN hosts on clients.
An empty list does not by itself enable localhost, private IPs, metadata, `file://` or VNC.

Open `config/minescreen-common.toml` or use the NeoForge configuration screen. The policy supports
domain allowlists and controls for HTTP, localhost, private IPs, cloud metadata, arbitrary domains,
and `file://`. Single-player defaults are intentionally convenient; review them before opening a
world to LAN.

Useful settings include:

- screen resolution and canvas pixel limits;
- WEB loading animation and page thumbnail behavior;
- `web_loading_show_custom_decoration`;
- `ui_show_custom_decoration` and `ui_custom_decoration_opacity_percent`;
- VNC FPS, `remember_vnc_credentials`, WEB peer distribution, audio distance, and render distance;
- traffic-template synchronization and the operator-only upload policy.

`config/minescreen-client.toml` contains client-only compatibility settings. The screen editor's
**Compatibility & backends** page shows the selected WEB/VIDEO engines, reruns detection, lets you
select existing executables, and copies a diagnostic summary. Program paths and probe results are
never uploaded to a server.

## Platform compatibility (v1.3.0)

The base game must be able to start Minecraft 1.21.1, Java 21 and LWJGL first. MineScreen's
compatibility layer cannot make an unsupported launcher, JVM or graphics stack boot, but it avoids
loading an optional native backend after the platform has been classified as incompatible.

| Runtime | WEB | VIDEO | Core displays / VNC |
|---|---|---|---|
| Supported Windows 10+, Linux or macOS desktop | MCEF preferred; installed Chromium fallback | Verified on-demand FFmpeg; system FFmpeg fallback | Supported |
| Windows 7 / old desktop | Experimental installed Chromium or last thumbnail | Verified process package or system FFmpeg; experimental | Best effort |
| LoongArch / uncommon desktop architecture | Installed Chromium when detected | Matching system FFmpeg when detected | Best effort if Minecraft starts |
| Pojav, FCL, ZL2, Android ARM64 | Dynamic WEB disabled; last thumbnail and reason | Verified Android ARM64 package, default 854px/15 FPS | Best effort |
| iOS / unsupported mobile architecture | Dynamic WEB disabled | Manual compatible executable only, when possible | Core features only |
| HarmonyOS ARM64 Android-compatible launcher | Dynamic WEB disabled | Android process package attempted; not guaranteed | Best effort |
| Unknown runtime | Optional native engines remain unloaded | Optional native engines remain unloaded | Core-only mode |

Win7, Pojav/Amethyst, HarmonyOS and LoongArch are experimental rather than supported release
targets. Android Chrome/WebView is Chromium-based, but desktop MCEF/JCEF cannot run inside Pojav,
FCL or ZL2; dynamic WEB therefore needs a future Android WebView bridge. External browser mode is
muted and rate-limited by default. No browser is bundled or downloaded.

If every trusted FFmpeg source fails, the installer displays the exact classifier filename and the
canonical Maven Central HTTPS URL, and accepts that exact package through a file picker. Never use
the file if the browser reports an invalid certificate, and never obtain it from an unknown site.

## Custom artwork

Place optional transparent PNG files in [user_assets](user_assets/):

- `loading_decoration.png` is contain-fitted over the WEB loading/error background;
- `panel_decoration.png` is drawn at low opacity behind the Computer/editor UI;
- the same artwork is cropped to the lower gray area of IDLE so it is visible in world previews.

See [user_assets/README_ZH_CN.txt](user_assets/README_ZH_CN.txt) for size and composition guidance.
Missing artwork is ignored without a missing-texture placeholder.

## Known boundaries

- MCEF is optional but recommended for full WEB performance, page audio and the best input support;
  the external-browser fallback is an emergency compatibility path.
- Local video support is currently MP4-focused. The first audio stream is decoded to positional
  48 kHz stereo; selecting or mixing multiple audio tracks is not supported.
- VNC bandwidth depends heavily on desktop changes, compression, resolution, and FPS.
- Client-side sources are not a server-side media relay.
- Create carriage display configuration and moving pointer/handheld-keyboard interaction are
  supported, but should be validated with the exact Create build and contraption used by a pack.

## Documentation

- [Future roadmap](FUTURE.md)
- [Developer and compatibility notes](PORTING.md)
- [1.1.0 production-readiness report](docs/PRODUCTION_READINESS_1.1.0.md)
- [Changelog](CHANGELOG.md)
- [Traffic templates and Rail Map Toolkit PNG workflow](TRAFFIC_TEMPLATES.md)
- [JR-East-inspired carriage LCD browser/server example](examples/traffic_templates/jr_east_lcd/)
- [Linear dual-language carriage LCD browser/server example](examples/traffic_templates/linear_dual_language_lcd/)

## Special thanks

- Montoyo and WebDisplays, for the historical in-world web-display concept and context;
- CinemaMod/MCEF, for the off-screen Chromium integration used by WEB mode;
- FFmpeg and the Bytedeco JavaCPP project, for media decoding and Java native bindings;
- the NeoForge project, for the mod loader, APIs and tooling;
- simibubi and the Create team, for the optional contraption transform API;
- Rail Map Toolkit, for the external railway-map workflow targeted by MineScreen's PNG/template
  import path.
- jonhweider/TrainLCD, for product-design reference on localized station names, bounded station
  windows, and linear carriage-LCD information hierarchy;
- Mozilla Rhino, for the MPL-2.0 import-time JavaScript engine used in the isolated template worker.

MineScreen Canvas is independent and is not a WebDisplays, Create, MCEF, or Rail Map Toolkit
distribution. No Rail Map Toolkit project parser or third-party artwork is bundled unless its
license and attribution are explicitly documented.

## License

MineScreen code is distributed under the MIT License. See [LICENSE](LICENSE).
Embedded third-party components retain their own licenses; see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
