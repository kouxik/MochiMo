# Contributing to MochiMo

Thanks for your interest in improving MochiMo! Contributions of bug reports, performance wins, device compatibility fixes, and documentation updates are welcome.

## Getting Started

1. Fork the repository and create a branch from `main`.
2. Ensure you have Rust (`aarch64-linux-android` & `armv7-linux-androideabi`), JDK 17+, Android SDK Platform 35, Build-Tools 35.0.0, and NDK 27.2.12479018.
3. Run tests before opening a PR:
   ```sh
   cargo test --lib
   bash build.sh
   ```

## Guidelines

- **Stay pure CPU & lightweight:** MochiMo avoids heavy AI model downloads and unnecessary third-party Android dependencies.
- **No secrets or personal data:** Never commit keystores (`*.jks`), passwords, API keys, local paths, or unredacted personal device info.
- **Keep 32-bit & 64-bit safe:** Cast JNI pointers through `usize` in `src/android.rs` and verify both `arm64-v8a` and `armeabi-v7a` build cleanly.
- **License:** All contributions are submitted under the **[GNU General Public License v3.0](LICENSE)**. Keep existing attributions intact in `README.md` and `src/flow.rs`.
