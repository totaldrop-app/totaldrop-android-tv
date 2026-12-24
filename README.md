<!-- SPDX-FileCopyrightText: 2026 The TotalDrop Contributors -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/totaldrop-app/totaldrop/main/docs/assets/lockup-dark.svg">
  <img src="https://raw.githubusercontent.com/totaldrop-app/totaldrop/main/docs/assets/lockup-light.svg" alt="TotalDrop" width="220">
</picture>

# TotalDrop for Android TV

**Native Jetpack Compose for TV (Android TV & Google TV) client with D-pad focus navigation and multi-ABI APKs.**

[![CI](https://img.shields.io/github/actions/workflow/status/totaldrop-app/totaldrop-android-tv/ci.yml?branch=main&style=flat-square&label=CI&labelColor=09090B&color=27272E)](https://github.com/totaldrop-app/totaldrop-android-tv/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-GPL--3.0--or--later-27272E?style=flat-square&labelColor=09090B)](REUSE.toml)
[![Kanban](https://img.shields.io/badge/Kanban-Project%20%231-27272E?style=flat-square&labelColor=09090B)](https://github.com/orgs/totaldrop-app/projects/1)

[totaldrop.app](https://totaldrop.app) · [Organization Profile](https://github.com/totaldrop-app) · [Core Protocol & ADRs](https://github.com/totaldrop-app/totaldrop-core) · [Governance](https://github.com/totaldrop-app/.github/blob/main/GOVERNANCE.md)

</div>

---

## Scope & Architecture

- **Category:** Android Living Room (Android TV & Google TV, API 31+)
- **Technology Stack:** Kotlin, Jetpack Compose for TV (`androidx.tv`), Android Leanback launcher, audited Rust JNI bridge (`crates/totaldrop-tv-jni` -> `libtotaldrop_app_rust.so`)
- **Cryptographic Boundary:** All cryptography (`CPace`, `Noise XXpsk3` + `ML-KEM-768`, `ChaCha20-Poly1305 STREAM`, `BLAKE3`, Ghost Ring `Ed25519 + ML-DSA-65`) and wire parsing reside strictly in `crates/totaldrop-{crypto,proto,core}` with `unsafe_code = "forbid"`.
- **35-Language Parity:** Core localization catalogs (35 languages, including RTL `ar`, `fa`, `he`, `ur`) live in `l10n/` (`crates/totaldrop-l10n`), with TV Compose screen string wiring tracked as a follow-up.
- **License:** `GPL-3.0-or-later` (`crates/totaldrop-{crypto,proto,core,l10n}` and `l10n/` dual-licensed `MIT OR Apache-2.0`; verified automatically via REUSE 3.3 and `./tools/check-spdx.sh`).

## Isolated Targets & Sub-Platforms

- `subplatforms/tv-apk/arm64-v8a` (`aarch64-linux-android`, 16 KB ELF page-aligned)
- `subplatforms/tv-apk/armeabi-v7a` (`armv7-linux-androideabi`)
- `subplatforms/tv-apk/x86_64` (`x86_64-linux-android`, 16 KB ELF page-aligned)
- `subplatforms/tv-aab/universal` (Google Play TV bundle across all 3 ABIs)

See [`subplatforms/README.md`](subplatforms/README.md) for isolation rules (`SOURCE_DATE_EPOCH`, `SHA256SUMS`, and Sigstore provenance).

## Local Verification

```sh
cargo fmt --all -- --check
cargo clippy --workspace --all-targets --locked -- -D warnings
cargo test --workspace --locked
./tools/check-spdx.sh
```

## Contributing & Governance

- All issues, pull requests, commit messages, and reviews run **100% in English** ([ADR 0019](https://github.com/totaldrop-app/totaldrop-core/blob/main/docs/decisions/0019-english-by-default.md)).
- Direct pushes to `main` are forbidden; every change starts from an English Issue and merges via a rebase Pull Request with green `CI` and Co-Maintainer approval (`@ozdil` / `@sadikkuzu`).
- Read [`AGENTS.md`](AGENTS.md), [CONTRIBUTING.md](https://github.com/totaldrop-app/.github/blob/main/CONTRIBUTING.md), [GOVERNANCE.md](https://github.com/totaldrop-app/.github/blob/main/GOVERNANCE.md), and [SECURITY.md](https://github.com/totaldrop-app/.github/blob/main/SECURITY.md).
