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

> **Status: Standalone Split Bootstrap** — This repository isolates **TotalDrop for Android TV** out of [`totaldrop-app/totaldrop-android`](https://github.com/totaldrop-app/totaldrop-android) so ownership, CI, packaging, and contributor assignment stay cleanly separated. While open PRs in `totaldrop-app/totaldrop-android` complete co-maintainer review, code migration is tracked via Issues and the [TotalDrop Organization Kanban Board](https://github.com/orgs/totaldrop-app/projects/1).

## Scope & Architecture

- **Category:** Android Living Room
- **Technology Stack:** Kotlin, Jetpack Compose for TV (`androidx.tv`), Android Leanback launcher, Rust JNI/FFI (`totaldrop-core`)
- **Cryptographic Boundary:** All cryptography (`CPace`, `Noise XXpsk3` + `ML-KEM-768`, `ChaCha20-Poly1305 STREAM`, `BLAKE3`, Ghost Ring `Ed25519 + ML-DSA-65`) and wire parsing reside strictly in [`totaldrop-core`](https://github.com/totaldrop-app/totaldrop-core) with `unsafe_code = "forbid"`.
- **35-Language Parity:** User-facing text derives from [`totaldrop-core/l10n/`](https://github.com/totaldrop-app/totaldrop-core/tree/main/l10n) (including 4 RTL languages: `ar`, `fa`, `he`, `ur`).
- **License:** `GPL-3.0-or-later` (verified automatically via REUSE 3.3 and `./tools/check-spdx.sh`).

## Isolated Targets & Sub-Platforms

- `subplatforms/tv-apk/arm64-v8a`
- `subplatforms/tv-apk/armeabi-v7a`
- `subplatforms/tv-apk/x86_64`
- `subplatforms/tv-aab/universal`

See [`subplatforms/README.md`](subplatforms/README.md) for isolation rules (`SOURCE_DATE_EPOCH`, `SHA256SUMS`, and Sigstore provenance).

## Roadmap & Active Milestones

1. Migrate `ui-android-tv` and `subplatforms/tv-apk/*` from `totaldrop-android` once pending PRs land.
2. Verify 16 KB page-aligned native `.so` libraries across `arm64-v8a`, `armeabi-v7a`, and `x86_64`.
3. Validate D-pad focus navigation, living-room QR code display, Android TV storage permissions, and 35-language RTL layouts.

## Contributing & Governance

- All issues, pull requests, commit messages, and reviews run **100% in English** ([ADR 0019](https://github.com/totaldrop-app/totaldrop-core/blob/main/docs/decisions/0019-english-by-default.md)).
- Direct pushes to `main` are forbidden; every change starts from an English Issue and merges via a rebase Pull Request with green `CI` and Co-Maintainer approval (`@ozdil` / `@sadikkuzu`).
- Read [`AGENTS.md`](AGENTS.md), [CONTRIBUTING.md](https://github.com/totaldrop-app/.github/blob/main/CONTRIBUTING.md), [GOVERNANCE.md](https://github.com/totaldrop-app/.github/blob/main/GOVERNANCE.md), and [SECURITY.md](https://github.com/totaldrop-app/.github/blob/main/SECURITY.md).
