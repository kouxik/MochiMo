<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/banner-dark.png">
  <source media="(prefers-color-scheme: light)" srcset="docs/banner-light.png">
  <img alt="MochiMo — Offline Anime Twixtor & Optical-Flow Editor for Android" src="docs/banner-dark.png" width="100%">
</picture>

<br>

<!-- Status Badges -->
[![Version](https://img.shields.io/badge/version-v1.4-8B7CFF?style=flat-square&labelColor=1E1830)](https://github.com/kouxik/MochiMo/releases/latest)
[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white&labelColor=1E1830)](#install)
[![ABIs](https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20armeabi--v7a-63B3ED?style=flat-square&labelColor=1E1830)](#install)
[![Engine](https://img.shields.io/badge/engine-Pure--CPU%20Rust-DEA584?style=flat-square&logo=rust&logoColor=white&labelColor=1E1830)](#architecture)
[![APK Size](https://img.shields.io/badge/APK%20size-~1.2%20MB-FF6B9E?style=flat-square&labelColor=1E1830)](#install)
[![License](https://img.shields.io/badge/license-GPL--3.0-FFE07D?style=flat-square&labelColor=1E1830)](LICENSE)

<!-- Action Pill Buttons -->
<p align="center">
  <a href="https://github.com/kouxik/MochiMo/releases/latest">
    <img src="https://img.shields.io/badge/Download_APK-Latest_Release-8B7CFF?style=for-the-badge&logo=android&logoColor=white" alt="Download Latest APK">
  </a>
  <a href="#build-from-source">
    <img src="https://img.shields.io/badge/Build-From_Source-2E2448?style=for-the-badge&logo=rust&logoColor=DEA584" alt="Build from Source">
  </a>
  <a href="https://github.com/kouxik/MochiMo/issues/new/choose">
    <img src="https://img.shields.io/badge/Report-Bug_%2F_Idea-FF6B9E?style=for-the-badge&logo=github&logoColor=white" alt="Report a Bug or Feature Idea">
  </a>
  <a href="https://buymeacoffee.com/kouxik">
    <img src="https://img.shields.io/badge/Buy_Me_a_Coffee-Support-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=000000" alt="Buy Me a Coffee">
  </a>
</p>

<p align="center">
  <a href="#highlights">Highlights</a> •
  <a href="#presets--quality">Presets & Quality</a> •
  <a href="#architecture">Architecture</a> •
  <a href="#install">Install</a> •
  <a href="#build-from-source">Build</a> •
  <a href="#privacy">Privacy</a> •
  <a href="#credits--license">License</a>
</p>

</div>

---

**MochiMo** is a lightweight, **100% offline** anime frame-interpolation (*Twixtor-style* smooth slow-motion) editor for Android 10+.
Instead of downloading bulky AI models or sending videos to a server, MochiMo runs a fast **pure-CPU Rust pyramidal DIS optical-flow engine** directly on your phone — packed inside a **~1.2 MB universal APK** supporting both **64-bit (`arm64-v8a`)** and **32-bit (`armeabi-v7a`)** ARM devices.

> Built by **[Kouxik](https://github.com/kouxik)** · Distributed under **[GPL-3.0](LICENSE)**

---

## Highlights

<table>
  <tr>
    <td width="50%">
      <h3>⚡ Fast Pure-CPU Optical Flow</h3>
      Reusable zero-churn <code>FlowWorkspace</code>, O(1) 2D integral-image structure tensors, SAD-guarded Inverse-Compositional LK refinement, Rayon row-parallel densification, and LUT-accelerated bidirectional pull-warp. No AI model downloads or cloud queues.
    </td>
    <td width="50%">
      <h3>🎯 Built Specifically for Anime</h3>
      Detects repeated 2s/3s exposures (<strong>Low → Extreme</strong>), protects scene cuts and flashes from ghosting, offers <strong>Twixtor 1-Tap</strong> with fused in-memory <strong>Auto-clean after flow</strong> (no double compression), and supports ⅛× slow motion up to <strong>240 fps</strong>.
    </td>
  </tr>
  <tr>
    <td width="50%">
      <h3>🎬 Stable 60–240 fps Exports</h3>
      Inspects your device encoder capabilities and runs a multi-tier fallback cascade (HW H.264 → HW HEVC → rate-clamped HW with true PTS → SW H.264) with anime-tuned bitrate scaling and direct NV12/I420 plane fallbacks.
    </td>
    <td width="50%">
      <h3>🌙 Background Processing</h3>
      Renders run inside a foreground service (<code>RenderService</code>) with partial WakeLock, elevated worker thread priority, silent live progress notification with <strong>Cancel</strong>, and a one-time first-render unrestricted battery prompt.
    </td>
  </tr>
  <tr>
    <td width="50%">
      <h3>🎨 Native Material Studio UI</h3>
      Custom Dark, Light, and Device themes with 4 palettes (Midnight, Matcha, Blueberry, Black cherry), 5 button accents, themed dialogs, Before/After comparison player, Trim &amp; Loop, and a full Clips browser.
    </td>
    <td width="50%">
      <h3>📦 Tiny Universal APK</h3>
      Ships both <code>arm64-v8a</code> and <code>armeabi-v7a</code> native Rust libraries aligned for 16 KB pages in <strong>~1.2 MB</strong>, plus a built-in GitHub Releases update checker with a themed popup.
    </td>
  </tr>
</table>

---

## Presets & Quality

### Anime Presets

| Preset | Mode | Timing | Quality | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **Twixtor 1-Tap** | Both (Remove · Extreme) | ⅛× · **240 fps** | Ultra | Fuses Pass-2 **Auto-clean (High)** in memory — zero double encode |
| **Dialogue** | Both (Repair) | 1× · **48 fps** | Balanced | Clean, natural timing for talking scenes |
| **Action** | Both (Repair) | 1× · **60 fps** | Silky | Crisp motion smoothing for fights and camera pans |
| **Slow motion** | Both (Repair) | ½× · **60 fps** | Silky | Classic smooth half-speed anime edit |
| **Flow 120** | Both (Repair) | 1× · **120 fps** | Silky | High-refresh interpolation for 120 Hz timelines |
| **Twixtor ¼×** | Both (Repair) | ¼× · **60 fps** | Silky | Balanced quarter-speed velocity edit |
| **Cleanup** | Cleanup | 1× | — | Drops duplicate frames without synthesizing new ones |

### Twixtor Quality Tiers

| Tier | Flow Grid | Pyramid Levels | Synthesis Blend | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **Fast** | 144 px | 3 | Fast pull-warp | Quick previews on older devices |
| **Balanced** | 208 px | 3 | Fast pull-warp | Smooth & lightweight daily renders |
| **Silky** *(default)* | 288 px | Multi-level | Occlusion-aware `smoothstep` | Best speed/quality balance |
| **Ultra** | 400 px | Multi-level | Occlusion-aware `smoothstep` | Maximum detail for final edits |

### Processing Modes

- **Cleanup** — Keeps unique source frames, removes repeated intervals, and skips optical flow (shortens clip, silent).
- **Optical flow** — Changes speed or frame rate directly without removing duplicate frames first.
- **Both** — Applies **Repair** *(fills gaps up to 150 / 350 / 750 ms while keeping duration)* or **Remove** *(collapses repeated exposures)* before interpolating.

---

## Architecture

```mermaid
flowchart LR
    A["MP4 / Gallery Clip"] --> B["MediaExtractor + MediaCodec\n(NV12 / I420 YUV Planes)"]
    B -->|"Direct ByteBuffer JNI"| C1
    subgraph Engine["Pure-CPU Rust Engine (libmochimo.so · Rayon)"]
      direction TB
      C1["Duplicate & Cut / Flash Detector"] --> C2["Pyramidal DIS Optical Flow\n(Integral Tensors + IC-LK)"]
      C2 --> C3["Global-Pan Lock & Smoothstep\nBidirectional Pull-Warp"]
      C3 --> C4["Fused In-Memory Auto-Clean\n(Optional)"]
    end
    C4 --> D["Multi-Tier Encoder Cascade\n(HW H.264 / HEVC / SW Fallback)"]
    D --> E["Movies/MochiMo (.mp4)"]
    S["RenderService\n(Foreground Service + WakeLock)"] -.->|"Progress + Cancel"| D
```

---

## Install

1. Download **`MochiMo-v1.4-universal.apk`** from **[Releases](https://github.com/kouxik/MochiMo/releases/latest)**.
2. Open the APK on your Android 10+ phone (64-bit `arm64-v8a` or 32-bit `armeabi-v7a`) and allow installation from your browser/file manager.
   - Or install via ADB: `adb install -r MochiMo-v1.4-universal.apk`
3. Pick a short **720p or 1080p SDR** anime clip (or share one directly from your gallery to MochiMo).
4. Try **Anime presets → Twixtor 1-Tap**, tap **Render**, and switch apps whenever you like — progress stays in your notification shade.
5. On completion, compare **Before / After** and tap **Save video** to export to `Movies/MochiMo`.

> **Tip for background speed:** On your first render, MochiMo asks once for unrestricted **Background processing** (and you can change it anytime under **Settings → Background processing**). If you reject it, MochiMo won't prompt you again automatically.

---

## Detailed Guide

<details>
<summary><strong>Trim &amp; loop, audio, scan repeats, and previews</strong></summary>

- **Trim & loop:** Below the player after importing. Seek/step to the first frame → **Set In**, seek to the first excluded frame → **Set Out** (minimum `0.1 s`). **Play** loops the selection; **Reset** restores the full clip.
- **Speed & FPS:** Speed (`1×` down to `⅛×`) controls duration independently from output FPS (`24–240 fps`).
- **Sound:** Copies the first AAC track when enabled at `1×` with **Repair** or **Optical flow**. Slowed clips, **Remove**, and **Cleanup** exports are silent.
- **Scan repeats:** Measures duplicate intervals with the chosen sensitivity (**Low / Medium / High / Extreme**) without exporting. Use **Find freeze / Next freeze** to jump between runs.
- **Preview 2s:** Renders a 2-second silent comparison from near the playhead inside private cache before committing to a full export.
- **Before / After:** Toggles between original and latest render, accounting for speed, preview start, and removed duplicate runs.

</details>

<details>
<summary><strong>Saved clips &amp; navigation</strong></summary>

- Tap any saved video in **Clips** to watch, or tap **…** for **Edit in Studio**, **Rename**, **Favorite**, **Share**, **Select**, or **Delete**.
- Long-press or tap **Select** for batch share or delete. Deleting permanently removes selected videos from the device (including Gallery).
- Search by title or processing label, sort by date/name/size, and filter favorites.
- **Back** collapses expanded playback first, returns from Clips/Settings to Studio, minimizes during active renders without canceling, and asks before discarding unsaved full renders.

</details>

<details>
<summary><strong>Scope &amp; known limits</strong></summary>

- Requires Android 10 (API 29) or newer, even frame dimensions, SDR video, and at most `4096 × 2160` px.
- Output frame rates (`24–240 fps`) depend on your device's hardware encoder capabilities (MochiMo falls back automatically when a rate exceeds native HW support).
- On extreme 12 fps anime occlusions (e.g., a hand sweeping rapidly across a choker), bidirectional pull-warp favors clean, tear-free silhouettes with a soft fade rather than jagged artifacts.
- Audio packet boundaries and video seek positions follow Android's `MediaExtractor` / codec behavior and are approximate.

</details>

---

## Build from Source

### Prerequisites
- Linux x86-64 (or compatible CI runner)
- Rust stable with `rustup`
- JDK 17+ (`JAVA_HOME`)
- Android SDK (`ANDROID_HOME`): **Platform 35**, **Build-Tools 35.0.0**, **NDK 27.2.12479018**
- `zip`

### Build the Universal APK

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi
bash build.sh
```

`build.sh` compiles both `arm64-v8a` and `armeabi-v7a` Rust engines with 16 KB ELF page alignment, compiles resources/Java/DEX, runs 16 KB `zipalign`, signs `MochiMo.apk` (generating a local `build/debug.jks` if no release key is provided), and verifies the APK signature.

For signed release builds, pass your own keystore via environment variables *(never commit keystores or passwords)*:

```sh
KEYSTORE=/path/to/release.jks KEY_ALIAS=your_alias KEY_PASS=your_password bash build.sh
```

### Verification Tests

<details>
<summary><strong>Run host engine, JNI bridge, pan, and layout tests</strong></summary>

```sh
# Rust unit tests (timing, motion, cuts, holds)
cargo test --lib

# Timestamp conversion unit test
javac -d build/check java/app/mochimo/Timeline.java tests/TimelineTest.java
java -ea -cp build/check app.mochimo.TimelineTest

# Linux JNI bridge test (requires FFmpeg & ffprobe on PATH)
bash tests/bridge.sh

# Synthetic camera-pan accuracy check (requires FFmpeg)
bash tests/pan.sh

# Robolectric layout test (requires JDK 17, Python 3, curl, unzip)
bash tests/player.sh
```

</details>

---

## Project Structure

```text
MochiMo/
├── src/                        # Pure-CPU Rust core engine (JNI, flow, dedup, quality)
│   ├── android.rs              # 32/64-bit safe JNI bridge & Rayon thread-pool tuning
│   ├── detect.rs               # Duplicate-frame, scene-cut, and flash detection
│   ├── flow.rs                 # Pyramidal DIS optical flow, IC-LK, pull-warp synthesis
│   ├── lib.rs                  # Pipeline, fused Auto-clean, timing engine
│   └── quality.rs              # Quality presets & tuning constants
├── java/app/mochimo/           # Zero-dependency native Android Java UI
│   ├── Main.java               # Studio, Settings, Developer, update & permission flows
│   ├── Render.java             # MediaCodec decode/encode & 5-tier fps cascade
│   ├── RenderService.java      # Foreground service, WakeLock, live progress notification
│   ├── ClipBrowser.java        # Saved clips gallery, batch actions, search/sort
│   ├── Player.java             # Before/After comparison player & frame stepping
│   ├── Style.java              # Themes, accents, custom sheets & dialogs, Coffee pill
│   ├── UpdateChecker.java      # GitHub Releases update checker (universal/ABI-aware)
│   ├── Timeline.java           # PTS & speed/trim range mapping
│   ├── Library.java            # MediaStore save/rename/delete & favorites
│   └── Intro.java              # Animated welcome screen
├── res/                        # Vector drawables, artwork, theme styles
├── ui/                         # Source artwork generator scripts, Nunito & Lucide inputs
├── assets/                     # Font & icon licenses
├── tests/                      # JNI bridge, pan accuracy, timeline, & Robolectric tests
├── docs/                       # README banners, logo, and social preview card
├── AndroidManifest.xml         # Permissions, SDK targets (29–35), RenderService config
├── build.sh                    # Universal ARM64 + ARMv7 APK build & sign script
└── Cargo.toml                  # Rust crate config (thin LTO, abort, strip)
```

---

## Privacy

- **Video processing is 100% offline.** Your clips never leave your phone — there is no analytics SDK, no ad tracker, no account sign-in, and no cloud upload.
- **Network usage:** Only the optional update checker contacts `https://api.github.com/repos/kouxik/MochiMo/releases/latest` (at most once every 6 hours, or when you tap **Settings → Developer → Check for updates**).
- **Permissions explained:**
  - `INTERNET` — GitHub Releases update check only.
  - `FOREGROUND_SERVICE` / `MEDIA_PROCESSING` / `DATA_SYNC` / `WAKE_LOCK` — Keep renders running smoothly when minimized.
  - `POST_NOTIFICATIONS` — Show live render progress, Cancel action, and completion alert (Android 13+).
  - `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — Optional one-time prompt so Android doesn't throttle background renders.

---

## Support

If MochiMo saves you time on edits, consider starring the repo or buying a coffee — thank you!

<a href="https://buymeacoffee.com/kouxik">
  <img src="https://img.shields.io/badge/Buy_Me_a_Coffee-kouxik-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=000000" alt="Buy Me a Coffee">
</a>
&nbsp;
<a href="https://github.com/kouxik">
  <img src="https://img.shields.io/badge/Follow-@kouxik-181717?style=for-the-badge&logo=github&logoColor=white" alt="Follow Kouxik on GitHub">
</a>

---

## Credits & License

- **Motion estimation engine:** Pure-CPU Rust port of **[PurrMo](https://github.com/Kuldeep-Dilliwar/PurrMo)**'s `DenseOpticalFlow` (`Copyright © 2026 Kuldeep Dilliwar`, **GPL-3.0**) — adapted with a reusable `FlowWorkspace`, half-pixel coarsest seeding, median + 5-point verified global-pan locking, LUT-accelerated pull-warp, and occlusion-aware `smoothstep` blending. *(PurrMo's own Android app additionally uses GLES 3.0 GPU shaders for extra acceleration; MochiMo stays 100% pure CPU inside ~1.2 MB.)*
- **Icons & typography:** [Lucide Icons](assets/Lucide-LICENSE.txt) and [Nunito](assets/Nunito-OFL.txt) font.
- **License:** MochiMo is free and open-source software licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**. You are free to use, study, share, and modify it under the same license with attribution intact.

<div align="center">
  <br>
  <img src="docs/logo.png" width="64" alt="MochiMo Logo">
  <br>
  <sub>Made with care by <a href="https://github.com/kouxik"><strong>Kouxik</strong></a></sub>
</div>
