<!-- SPDX-FileCopyrightText: 2026 The TotalDrop Contributors -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

# `totaldrop-android-tv` — Isolated Targets & Sub-Platform Units

Every packaging or verification target in **`totaldrop-app/totaldrop-android-tv`** follows
[ADR 0020](https://github.com/totaldrop-app/totaldrop-core/blob/main/docs/decisions/0020-modular-subplatform-matrix.md):

- Deterministic builds pinned with `SOURCE_DATE_EPOCH`.
- Isolated per-format × per-CPU/ABI recipe directories so failures or dependencies never bleed across sibling architectures.
- Verified checksums (`SHA256SUMS`) and keyless Sigstore build provenance (`*.sigstore.json`) generated strictly in GitHub Actions release workflows.

| Target / Unit | Status | Verification Contract |
| :--- | :--- | :--- |
| `subplatforms/tv-apk/arm64-v8a` | Active | Isolated build (`target-arm64-v8a`), 16 KB ELF, `SHA256SUMS`, `pkg-tv-apk-arm64-v8a.yml` |
| `subplatforms/tv-apk/armeabi-v7a` | Active | Isolated build (`target-armeabi-v7a`), `SHA256SUMS`, `pkg-tv-apk-armeabi-v7a.yml` |
| `subplatforms/tv-apk/x86_64` | Active | Isolated build (`target-x86_64`), 16 KB ELF, `SHA256SUMS`, `pkg-tv-apk-x86_64.yml` |
| `subplatforms/tv-aab/universal` | Active | Multi-ABI bundle (`arm64-v8a` + `armeabi-v7a` + `x86_64`), `SHA256SUMS`, `pkg-tv-aab-universal.yml` |
