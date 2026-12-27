# MineScreen Canvas 1.3.0

**Minecraft 1.21.1 · NeoForge 21.1.219+ (21.1.x) · Java 21**

> [!IMPORTANT]
> 多人协议已更新至 16。请同时更新服务端和客户端，替换旧版 JAR，不要同时保留两个版本。
> Multiplayer protocol 16: update the server and clients together. Replace the old JAR rather than installing both versions.

## 简体中文

- **列车与站台**：内置 JR 东日本车内 LCD 和宽屏站台发车标，支持换乘、站台号、跳停和长线路。新增墨尔本风格显示、列车配置器和方向名称设置。LCD 编辑器支持实时预览和拖放导入。
- **视频**：以实际音频播放位置同步画面，保留 24/25 FPS 片源节奏。远近切换不再重启 FFmpeg；本地视频持续落后时优先降低传输分辨率，再考虑降帧。
- **网页与操作**：新增实验性 B 站直播入口，改善 Chromium 标签切换、视频帧率和 Modern UI 兼容性。对准通电屏幕按 G 可放大操作，Esc 释放输入。MCEF 仍为可选依赖。
- **动态光照**：视频、网页和 VNC 的方块光跟随画面亮度，黑屏和空白页不发光。方块光会影响刷怪，可在 `minescreen-common.toml` 设 `powered_screen_light = false`。无光影时的玻璃反射和彩色视频反光由客户端 `screen_optics` 单独控制。
- **多人 WEB**：空域名白名单允许公网网页，HTTP 仍受配置控制，私网和本机地址不因此开放。默认同步地址和状态，不分发网页画面。可选画面分发增加加密、权限检查和限流。

[中文安装与操作说明](https://github.com/Hgit-1/MineScreen-Canvas/blob/v1.3.0/README_ZH_CN.md)

## English

- **Rail displays:** built-in JR East cabin and wide platform boards with transfers, platform numbers, skipped stops and long routes. Includes Melbourne layouts, the Train Configurator, directional names and live LCD previews with drag-and-drop import.
- **Video:** follow the audio playback cursor, preserve 24/25 FPS cadence and switch distance without restarting FFmpeg. Under sustained load, local playback reduces transfer resolution before sacrificing frame rate.
- **WEB and controls:** experimental Bilibili Live entry, smoother Chromium tab switching and video capture, and Modern UI fixes. Aim at a powered screen and press G for an expanded view. Esc releases input. MCEF remains optional.
- **Lighting:** video, WEB and VNC adjust vanilla block light to the picture. Black and blank pages emit no light. Block light affects spawning; disable it with `powered_screen_light = false` in `minescreen-common.toml`. Client `screen_optics` controls glass reflections and coloured video spill without shader packs.
- **Multiplayer WEB:** an empty domain allowlist permits public sites subject to HTTP settings, without opening local or private targets. URL/state sync remains the default. Optional peer frame distribution adds encryption, permission checks and rate limits.

[English guide](https://github.com/Hgit-1/MineScreen-Canvas/blob/v1.3.0/README.md) · [Changelog](https://github.com/Hgit-1/MineScreen-Canvas/blob/v1.3.0/CHANGELOG.md)
