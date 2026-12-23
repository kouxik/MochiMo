# Changelog

All notable changes to MochiMo are documented in this file.

## [v1.4] — 2026-12-23
### Added
- Automatic one-time **Background processing** permission prompt on a user's first video render (sequenced cleanly after Android 13+ notification permission so dialogs never overlap).
- One-time display of the inline battery optimization tip during the first render only.
### Changed
- Renamed **Background render speed** to **Background processing** with refined subtitles.

## [v1.3] — 2026-12-23
### Added
- **Universal APK** bundling both **64-bit (`arm64-v8a`)** and **32-bit (`armeabi-v7a`)** ARM Rust engines with 16 KB page alignment.
- Direct Android system dialog via `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` with instant UI refresh on resume.
- ABI-aware release asset matching (`universal` → matching device ABI → fallback APK) in the update checker.
### Fixed
- Routed JNI pointer-to-`jlong` casts through `usize` in `src/android.rs` for safe 32-bit ARM compilation.

## [v1.2] — 2026-12-23
### Added
- Theme- and accent-matched custom dialogs and bottom sheets across Studio and Clips.
- **Support** (Buy Me a Coffee) pill in the Studio header.
- **Developer** section in Settings (GitHub profile, repository link, Buy Me a Coffee, manual update check).
- Built-in GitHub Releases **auto-update checker** with 6-hour cooldown, semver comparison, and themed update dialog.
### Fixed
- Centered and autosized Clips selection bar action labels (**Clear**, **Share**, **Rename**, **Delete**).
- Background rendering slowdown when minimized: post-foreground thread start, elevated worker priority (`THREAD_PRIORITY_DISPLAY` / `setpriority(-4)`), `2–4` Rayon thread cap, `1 Hz` notification throttling, and `stopWithTask="false"`.
- Cleaned user-facing UI captions and Settings footer.

## [v1.1] — 2026-12-23
### Changed
- Replaced optical-flow core with a pure-CPU Rust port of PurrMo's pyramidal DIS `DenseOpticalFlow`, reusable `FlowWorkspace`, O(1) integral-image structure tensors, half-pixel coarse seeding, verified global-pan fast path, and LUT-accelerated bidirectional pull-warp (`~12–22×` faster flow, `~3–3.8×` faster synthesis at 720p).

## [v1.0] — 2026-12-23
### Changed
- Upgraded optical flow to full-resolution DIS + variational refinement and half-res Z-buffer pull-warp.

## [v0.9] — 2026-12-23
### Added
- Anti-jelly frame stabilization options for anime line art.

## [v0.8] — 2026-12-23
### Removed
- Removed bundled AI model runtime to keep MochiMo pure CPU, fast, and ~1 MB.

## [v0.7] — 2026-12-23
### Added
- Fused in-memory **Auto-clean after flow** pass and **Twixtor 1-Tap** preset.
- Foreground service (`RenderService`) for background rendering with WakeLock and live notification.
- Multi-tier 60 / 90 / 120 / 240 fps codec stability cascade.
