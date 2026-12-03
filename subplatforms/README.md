<!-- SPDX-FileCopyrightText: 2026 The TotalDrop Contributors -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

# `totaldrop-android-tv` — Isolated Targets & Sub-Platform Units

Every packaging or verification target in **`totaldrop-app/totaldrop-android-tv`** follows
[ADR 0020](https://github.com/totaldrop-app/totaldrop-core/blob/main/docs/decisions/0020-modular-subplatform-matrix.md):

- Deterministic builds pinned with `SOURCE_DATE_EPOCH`.
- Isolated per-format × per-CPU/ABI recipe directories so failures or dependencies never bleed across sibling architectures.
- Verified checksums (`SHA256SUMS`) and keyless Sigstore build provenance (`*.sigstore.json`) generated strictly in GitHub Actions.

| Target / Unit | Status | Verification Contract |
| :--- | :--- | :--- |
| `subplatforms/tv-apk/arm64-v8a` | Planned / Bootstrap | Isolated build, `SHA256SUMS`, Sigstore provenance |
| `subplatforms/tv-apk/armeabi-v7a` | Planned / Bootstrap | Isolated build, `SHA256SUMS`, Sigstore provenance |
| `subplatforms/tv-apk/x86_64` | Planned / Bootstrap | Isolated build, `SHA256SUMS`, Sigstore provenance |
| `subplatforms/tv-aab/universal` | Planned / Bootstrap | Isolated build, `SHA256SUMS`, Sigstore provenance |
