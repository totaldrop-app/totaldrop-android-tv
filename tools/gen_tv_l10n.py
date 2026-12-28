#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Generate Android XML string resources and locales_config.xml for Android TV.

Reads ``l10n/app/app_*.arb`` and ``l10n/status.json`` and writes:
- ``<res-dir>/values*/l10n.xml`` (with ``<string>``, ``<plurals>``, and sibling
  ``<name>_eq_<n>`` strings for exact ICU selectors such as ``=0`` and ``=1``)
- ``<res-dir>/xml/locales_config.xml``

Enforces TotalDrop's ``status.json`` critical-string gate (ADR 0008): keys
listed in ``critical`` stay in English for any language that is not marked
``reviewed: true`` or still lists the key in ``draft``.

Usage:
    python3 -B tools/gen_tv_l10n.py
    python3 -B tools/gen_tv_l10n.py --check
"""

from __future__ import annotations

import argparse
import difflib
import json
import pathlib
import re
import sys
from dataclasses import dataclass
from typing import Any

TEMPLATE_LOCALE = "en"
STRINGS_FILE_NAME = "l10n.xml"
LOCALES_CONFIG_REL = pathlib.PurePosixPath("xml/locales_config.xml")

# Android resource name -> ARB key in l10n/app/app_*.arb (ordered by UI area).
TV_STRING_KEYS: dict[str, str] = {
    # Tabs & common actions
    "home_receive_title": "homeReceiveTitle",
    "home_send_title": "homeSendTitle",
    "receive_connect": "receiveConnect",
    "receive_accept": "receiveAccept",
    "receive_decline": "receiveDecline",
    "done": "done",
    "try_again": "tryAgain",
    "cancel": "cancel",
    "stop": "stop",
    "back": "back",
    "send_create_code": "sendCreateCode",
    "send_text": "sendText",
    # Receive flow
    "receive_title": "receiveTitle",
    "receive_code_label": "receiveCodeLabel",
    "receive_code_hint": "receiveCodeHint",
    "receive_code_help": "receiveCodeHelp",
    "receive_code_invalid": "receiveCodeInvalid",
    "receive_connecting": "receiveConnecting",
    "receive_offer": "receiveOffer",
    "receive_offer_summary": "receiveOfferSummary",
    "receive_and_more": "receiveAndMore",
    "receive_save_to": "receiveSaveTo",
    "receive_declined": "receiveDeclined",
    "receive_receiving": "receiveReceiving",
    "receive_done": "receiveDone",
    "receive_offer_text": "receiveOfferText",
    "receive_offer_text_note": "receiveOfferTextNote",
    "receive_text_done": "receiveTextDone",
    "receive_text_declined": "receiveTextDeclined",
    "receive_text_hidden": "receiveTextHidden",
    "receive_text_shortened": "receiveTextShortened",
    # Send flow
    "send_title": "sendTitle",
    "send_strong_code": "sendStrongCode",
    "send_preparing": "sendPreparing",
    "send_your_code": "sendYourCode",
    "send_code_hint": "sendCodeHint",
    "send_waiting": "sendWaiting",
    "send_sending": "sendSending",
    "send_done": "sendDone",
    "send_done_body": "sendDoneBody",
    "send_some_failed": "sendSomeFailed",
    "items_and_size": "itemsAndSize",
    "send_qr_hint": "sendQrHint",
    "send_text_hint": "sendTextHint",
    "send_text_too_long": "sendTextTooLong",
    "send_text_done": "sendTextDone",
    "send_waiting_accept": "sendWaitingAccept",
    # Stop confirmation, details, and draft banner
    "cancel_transfer_title": "cancelTransferTitle",
    "cancel_transfer_body": "cancelTransferBody",
    "keep_going": "keepGoing",
    "draft_translation": "draftTranslation",
    "more_info": "moreInfo",
    "technical_detail": "technicalDetail",
    # Settings & About
    "settings": "settings",
    "settings_about": "settingsAbout",
    "settings_about_body": "settingsAboutBody",
    "settings_privacy": "settingsPrivacy",
    "settings_privacy_body": "settingsPrivacyBody",
    "settings_save": "settingsSave",
    "settings_server": "settingsServer",
    "settings_server_help": "settingsServerHelp",
    "settings_server_invalid": "settingsServerInvalid",
    "settings_server_reset": "settingsServerReset",
    "settings_version": "settingsVersion",
    "settings_words_english": "settingsWordsEnglish",
    # Byte size units (SI decimal)
    "size_bytes": "sizeBytes",
    "size_kb": "sizeKB",
    "size_mb": "sizeMB",
    "size_gb": "sizeGB",
    "size_tb": "sizeTB",
    "size_pb": "sizePB",
    # Verification, privacy, progress & link-busy
    "verification_title": "verificationTitle",
    "verification_hint": "verificationHint",
    "privacy_mode": "privacyMode",
    "link_busy": "linkBusy",
    "progress_percent": "progressPercent",
    # Errors & causes
    "error_wrong_code": "errorWrongCode",
    "error_peer_left": "errorPeerLeft",
    "error_declined": "errorDeclined",
    "error_cancelled": "errorCancelled",
    "error_stopped": "errorStopped",
    "error_invalid_code": "errorInvalidCode",
    "error_server": "errorServer",
    "error_code_not_in_use": "errorCodeNotInUse",
    "error_code_expired": "errorCodeExpired",
    "error_bad_server": "errorBadServer",
    "error_rate_limited": "errorRateLimited",
    "error_connect": "errorConnect",
    "error_invalid_offer": "errorInvalidOffer",
    "error_storage": "errorStorage",
    "error_text_damaged": "errorTextDamaged",
    "error_relay_limit_exceeded": "errorRelayLimitExceeded",
    "error_other": "errorOther",
    "cause_timed_out": "causeTimedOut",
    "cause_connection_lost": "causeConnectionLost",
    "cause_no_route": "causeNoRoute",
    "cause_relay": "causeRelay",
    "cause_protocol": "causeProtocol",
    "cause_disk_full": "causeDiskFull",
    "cause_no_permission": "causeNoPermission",
    "cause_not_found": "causeNotFound",
    "cause_read_only": "causeReadOnly",
    "cause_file_changed": "causeFileChanged",
}

CLDR_QUANTITY_ORDER = ("zero", "one", "two", "few", "many", "other")
SELECTOR_TO_QUANTITY = {
    "zero": "zero",
    "one": "one",
    "two": "two",
    "few": "few",
    "many": "many",
    "other": "other",
}
EXACT_SELECTORS = {"=0": "0", "=1": "1"}
# CLDR cardinal plural categories for integers 0 and 1 across all 37 TotalDrop
# ARB locales (verified against ICU Intl.PluralRules). Unknown locales fail
# closed when an explicit =0/=1 branch is omitted.
CLDR_EXACT_FALLBACK: dict[str, dict[str, str]] = {
    "ar": {"0": "zero", "1": "one"},
    **dict.fromkeys(
        ("bn", "fa", "fr", "hi", "pt", "pt-BR"), {"0": "one", "1": "one"}
    ),
    **dict.fromkeys(("pl", "ru", "uk"), {"0": "many", "1": "one"}),
    "ro": {"0": "few", "1": "one"},
    **dict.fromkeys(
        (
            "cs", "da", "de", "el", "en", "es", "fi", "he", "hu",
            "it", "nb", "nl", "pt-PT", "sv", "sw", "tr", "ur",
        ),
        {"0": "other", "1": "one"},
    ),
    **dict.fromkeys(
        ("id", "ja", "ko", "ms", "th", "vi", "zh", "zh-Hans", "zh-Hant"),
        {"0": "other", "1": "other"},
    ),
}
# Locales where CLDR cardinal `one` matches numbers above 1 (e.g. 21, 31, 41),
# so omitting the count placeholder inside `one` produces wrong text.
ONE_MATCHES_GT_ONE = frozenset({"ru", "uk"})


def exact_fallback_quantity(tag: str, exact_num: str, context: str) -> str:
    """Return the CLDR cardinal quantity for integer ``exact_num`` in ``tag``."""
    mapping = CLDR_EXACT_FALLBACK.get(tag)
    if mapping is None or exact_num not in mapping:
        raise ValueError(
            f"{context}: no CLDR cardinal fallback for ={exact_num} in locale '{tag}'; "
            "add an explicit selector branch or extend CLDR_EXACT_FALLBACK"
        )
    return mapping[exact_num]
_PLACEHOLDER_TOKEN_RE = re.compile(r"\{([A-Za-z_][A-Za-z0-9_]*)\}")
_PLURAL_HEADER_RE = re.compile(r"^([A-Za-z_][A-Za-z0-9_]*)\s*,\s*plural\s*,\s*", re.S)
_LOCALE_TAG_RE = re.compile(r"^[a-z]{2,3}(?:_[A-Z][a-z]{3}|_[A-Z]{2})?$")


@dataclass(frozen=True)
class ParsedPlural:
    prefix: str
    quantities: dict[str, str]
    exact: dict[str, str]
    suffix: str


@dataclass(frozen=True)
class PlaceholderSpec:
    name: str
    index: int
    fmt_char: str  # "d" or ",d" for int, "s" for String


@dataclass(frozen=True)
class StatusGate:
    critical: frozenset[str]
    reviewed: dict[str, bool]
    drafts: dict[str, frozenset[str]]

    def is_draft(self, tag: str, key: str) -> bool:
        if tag == TEMPLATE_LOCALE:
            return False
        if not self.reviewed.get(tag, False):
            return True
        return key in self.drafts.get(tag, frozenset())

    def needs_english(
        self, tag: str, key: str, arb_by_tag: dict[str, dict[str, Any]]
    ) -> bool:
        if key not in self.critical:
            return False
        for candidate in layer_tags(tag):
            if candidate == TEMPLATE_LOCALE:
                return False
            layer_data = arb_by_tag.get(candidate)
            if layer_data is not None and isinstance(layer_data.get(key), str):
                return self.is_draft(candidate, key)
        return False


def layer_tags(tag: str) -> list[str]:
    """Return BCP-47 fallback chain ending with ``en`` (matches totaldrop-l10n)."""
    parts = tag.split("-")
    chain: list[str] = []
    for length in range(len(parts), 0, -1):
        candidate = "-".join(parts[:length])
        if candidate not in chain:
            chain.append(candidate)
    if TEMPLATE_LOCALE not in chain:
        chain.append(TEMPLATE_LOCALE)
    return chain


def locale_folders(arb_locale: str) -> list[str]:
    """Map an ARB ``@@locale`` value to Android ``res/values*`` folder names.

    Matches ``ui-m3-expressive/tool/gen_android_strings.dart`` so legacy Android
    aliases for Hebrew (``iw``) and Indonesian (``in``) remain covered.
    """
    normalized = arb_locale.replace("-", "_")
    if not _LOCALE_TAG_RE.fullmatch(normalized):
        raise ValueError(f"Invalid locale tag: {arb_locale!r}")
    if normalized == TEMPLATE_LOCALE:
        return ["values"]
    parts = normalized.split("_")
    if len(parts) == 2 and len(parts[1]) == 4:
        return [f"values-b+{parts[0]}+{parts[1]}"]
    if len(parts) == 2:
        return [f"values-{parts[0]}-r{parts[1]}"]
    if normalized == "he":
        return ["values-he", "values-iw"]
    if normalized == "id":
        return ["values-id", "values-in"]
    return [f"values-{normalized}"]


def load_status_gate(status_path: pathlib.Path) -> StatusGate:
    """Load and validate ``l10n/status.json``."""
    raw = json.loads(status_path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"{status_path}: expected JSON object")
    critical_raw = raw.get("critical")
    if not isinstance(critical_raw, list) or not all(
        isinstance(k, str) for k in critical_raw
    ):
        raise ValueError(f"{status_path}: 'critical' must be a list of strings")
    languages_raw = raw.get("languages")
    if not isinstance(languages_raw, dict):
        raise ValueError(f"{status_path}: 'languages' must be an object")
    reviewed: dict[str, bool] = {}
    drafts: dict[str, frozenset[str]] = {}
    for tag, info in languages_raw.items():
        if not isinstance(info, dict):
            raise ValueError(f"{status_path}: language '{tag}' must be an object")
        rev = info.get("reviewed", False)
        if not isinstance(rev, bool):
            raise ValueError(f"{status_path}: '{tag}.reviewed' must be a boolean")
        draft_list = info.get("draft", [])
        if not isinstance(draft_list, list) or not all(
            isinstance(k, str) for k in draft_list
        ):
            raise ValueError(f"{status_path}: '{tag}.draft' must be a list of strings")
        reviewed[tag.replace("_", "-")] = rev
        drafts[tag.replace("_", "-")] = frozenset(draft_list)
    return StatusGate(
        critical=frozenset(critical_raw),
        reviewed=reviewed,
        drafts=drafts,
    )


def _find_matching_brace(text: str, open_idx: int) -> int:
    depth = 0
    for idx in range(open_idx, len(text)):
        ch = text[idx]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return idx
    raise ValueError(f"Unbalanced '{{' in ICU message: {text!r}")


def parse_icu_plural(text: str) -> ParsedPlural | None:
    """Parse a single top-level ICU ``{var, plural, ...}`` expression.

    Returns a :class:`ParsedPlural` keeping exact-number selectors (``=0``,
    ``=1``) separate from CLDR grammatical quantities (``zero``..``other``), or
    ``None`` when the string has no ICU plural block. Raises ``ValueError`` for
    malformed syntax, nested plurals, unknown selectors, duplicate entries, or
    missing ``other``.
    """
    idx = 0
    found: tuple[int, int, str] | None = None
    while idx < len(text):
        ch = text[idx]
        if ch == "{":
            close_idx = _find_matching_brace(text, idx)
            inner = text[idx + 1 : close_idx]
            header = _PLURAL_HEADER_RE.match(inner)
            if header is not None:
                if found is not None:
                    raise ValueError(f"Multiple plural blocks unsupported: {text!r}")
                found = (idx, close_idx, inner[header.end() :])
            elif ", plural," in inner:
                raise ValueError(f"Malformed plural header: {text!r}")
            idx = close_idx + 1
        elif ch == "}":
            raise ValueError(f"Unbalanced '}}' in ICU message: {text!r}")
        else:
            idx += 1
    if found is None:
        return None

    start_idx, close_idx, body = found
    prefix = text[:start_idx]
    suffix = text[close_idx + 1 :]
    quantities: dict[str, str] = {}
    exact: dict[str, str] = {}
    pos = 0
    while pos < len(body):
        while pos < len(body) and body[pos].isspace():
            pos += 1
        if pos >= len(body):
            break
        sel_start = pos
        while pos < len(body) and not body[pos].isspace() and body[pos] != "{":
            pos += 1
        selector = body[sel_start:pos]
        while pos < len(body) and body[pos].isspace():
            pos += 1
        if pos >= len(body) or body[pos] != "{":
            raise ValueError(f"Expected '{{' after selector '{selector}' in {text!r}")
        branch_close = _find_matching_brace(body, pos)
        branch_text = body[pos + 1 : branch_close]
        if ", plural," in branch_text:
            raise ValueError(f"Nested plural unsupported: {text!r}")
        if selector in EXACT_SELECTORS:
            exact_num = EXACT_SELECTORS[selector]
            if exact_num in exact:
                raise ValueError(
                    f"Duplicate exact plural selector '{selector}' in {text!r}"
                )
            exact[exact_num] = branch_text
        else:
            quantity = SELECTOR_TO_QUANTITY.get(selector)
            if quantity is None:
                raise ValueError(
                    f"Unsupported plural selector '{selector}' in {text!r}"
                )
            if quantity in quantities:
                raise ValueError(
                    f"Duplicate Android plural quantity '{quantity}' in {text!r}"
                )
            quantities[quantity] = branch_text
        pos = branch_close + 1

    if "other" not in quantities:
        raise ValueError(f"ICU plural missing required 'other' branch: {text!r}")
    return ParsedPlural(
        prefix=prefix,
        quantities=quantities,
        exact=exact,
        suffix=suffix,
    )


def extract_placeholders(en_data: dict[str, Any], key: str) -> list[PlaceholderSpec]:
    """Return ordered Android format specs from ``@<key>.placeholders``."""
    meta = en_data.get(f"@{key}")
    if meta is None:
        return []
    if not isinstance(meta, dict):
        raise ValueError(f"app_en.arb: '@{key}' must be an object")
    placeholders = meta.get("placeholders")
    if placeholders is None:
        return []
    if not isinstance(placeholders, dict):
        raise ValueError(f"app_en.arb: '@{key}.placeholders' must be an object")
    specs: list[PlaceholderSpec] = []
    for index, (name, info) in enumerate(placeholders.items(), start=1):
        if not isinstance(info, dict):
            raise ValueError(
                f"app_en.arb: '@{key}.placeholders.{name}' must be an object"
            )
        p_type = info.get("type", "String")
        if p_type == "int":
            fmt_char = ",d" if info.get("format") == "decimalPattern" else "d"
        elif p_type == "String":
            fmt_char = "s"
        else:
            raise ValueError(
                f"app_en.arb: unsupported placeholder type '{p_type}' for {key}.{name}"
            )
        specs.append(PlaceholderSpec(name=name, index=index, fmt_char=fmt_char))
    return specs


def _escape_android_xml_chunk(chunk: str, escape_percent: bool) -> str:
    if escape_percent:
        chunk = chunk.replace("%", "%%")
    return (
        chunk.replace("\\", "\\\\")
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace('"', '\\"')
        .replace("'", "\\'")
        .replace("\n", "\\n")
    )


def format_android_text(
    text: str,
    placeholders: list[PlaceholderSpec],
    context: str,
    required_placeholders: frozenset[str] = frozenset(),
) -> str:
    """Escape XML + Android string rules and substitute ``{name}`` placeholders."""
    by_name = {spec.name: spec for spec in placeholders}
    escape_percent = bool(placeholders)
    parts: list[str] = []
    seen: set[str] = set()
    pos = 0
    for match in _PLACEHOLDER_TOKEN_RE.finditer(text):
        literal = text[pos : match.start()]
        if "{" in literal or "}" in literal:
            raise ValueError(f"{context}: unbalanced brace in {text!r}")
        parts.append(_escape_android_xml_chunk(literal, escape_percent))
        name = match.group(1)
        spec = by_name.get(name)
        if spec is None:
            raise ValueError(f"{context}: unknown placeholder '{{{name}}}' in {text!r}")
        seen.add(name)
        parts.append(f"%{spec.index}${spec.fmt_char}")
        pos = match.end()
    tail = text[pos:]
    if "{" in tail or "}" in tail:
        raise ValueError(f"{context}: unbalanced brace in {text!r}")
    parts.append(_escape_android_xml_chunk(tail, escape_percent))
    missing = sorted(required_placeholders - seen)
    if missing:
        missing_list = ", ".join(f"{{{name}}}" for name in missing)
        raise ValueError(f"{context}: missing placeholder(s) {missing_list} in {text!r}")
    out = "".join(parts)
    if out and (out[0].isspace() or out[-1].isspace() or "  " in out or "\t" in out):
        # Wrap in Android string quotes so aapt2 preserves collapsible spaces.
        out = f'"{out}"'
    elif out.startswith(("@", "?")):
        out = "\\" + out
    return out


# REUSE-IgnoreStart (XML headers below belong to generated files, not this script)
def render_l10n_xml(
    entries: list[tuple[str, str | list[tuple[str, str]], bool]],
    fallback_flags: list[tuple[str, bool]] | None = None,
) -> str:
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- SPDX-FileCopyrightText: 2026 The TotalDrop Contributors",
        "     SPDX-License-Identifier: GPL-3.0-or-later",
        "",
        "     Generated by tools/gen_tv_l10n.py from l10n/app. Do not edit. -->",
        "<resources>",
    ]
    for res_name, payload, is_critical_fallback in entries:
        if is_critical_fallback:
            lines.append(
                "    <!-- status.json critical gate: English fallback until reviewed -->"
            )
        if isinstance(payload, str):
            lines.append(f'    <string name="{res_name}">{payload}</string>')
        else:
            lines.append(f'    <plurals name="{res_name}">')
            for quantity, item_text in payload:
                lines.append(f'        <item quantity="{quantity}">{item_text}</item>')
            lines.append("    </plurals>")
    for flag_name, is_fallback in fallback_flags or ():
        bool_val = "true" if is_fallback else "false"
        lines.append(f'    <bool name="{flag_name}">{bool_val}</bool>')
    lines.append("</resources>")
    return "\n".join(lines) + "\n"


def render_locales_config_xml(tags: list[str]) -> str:
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- SPDX-FileCopyrightText: 2026 The TotalDrop Contributors",
        "     SPDX-License-Identifier: GPL-3.0-or-later",
        "",
        "     Generated by tools/gen_tv_l10n.py from l10n/app. Do not edit. -->",
        '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">',
    ]
    for tag in tags:
        lines.append(f'    <locale android:name="{tag}"/>')
    lines.append("</locale-config>")
    return "\n".join(lines) + "\n"
# REUSE-IgnoreEnd


def load_arb_files(arb_dir: pathlib.Path) -> dict[str, dict[str, Any]]:
    """Load all ``app_*.arb`` files keyed by BCP-47 tag (``_`` normalized to ``-``)."""
    if not arb_dir.is_dir():
        raise ValueError(f"ARB directory not found: {arb_dir}")
    arb_files = sorted(arb_dir.glob("app_*.arb"))
    if not arb_files:
        raise ValueError(f"No app_*.arb files found in {arb_dir}")
    arb_by_tag: dict[str, dict[str, Any]] = {}
    for arb_path in arb_files:
        data = json.loads(arb_path.read_text(encoding="utf-8"))
        if not isinstance(data, dict):
            raise ValueError(f"{arb_path}: expected JSON object")
        locale = data.get("@@locale")
        if not isinstance(locale, str) or not locale:
            raise ValueError(f"{arb_path}: missing '@@locale'")
        normalized = locale.replace("-", "_")
        if not _LOCALE_TAG_RE.fullmatch(normalized):
            raise ValueError(f"{arb_path}: invalid @@locale '{locale}'")
        tag = normalized.replace("_", "-")
        if tag in arb_by_tag:
            raise ValueError(f"{arb_path}: duplicate @@locale '{tag}'")
        arb_by_tag[tag] = data
    if TEMPLATE_LOCALE not in arb_by_tag:
        raise ValueError(f"{arb_dir}: missing template locale '{TEMPLATE_LOCALE}'")
    return arb_by_tag


def build_outputs(
    arb_dir: pathlib.Path, status_path: pathlib.Path
) -> dict[pathlib.PurePosixPath, str]:
    """Compute all generated relative XML paths and their exact UTF-8 contents."""
    arb_by_tag = load_arb_files(arb_dir)
    status = load_status_gate(status_path)
    en_data = arb_by_tag[TEMPLATE_LOCALE]

    key_placeholders: dict[str, list[PlaceholderSpec]] = {}
    key_is_plural: dict[str, bool] = {}
    key_exact_selectors: dict[str, frozenset[str]] = {}
    for res_name, arb_key in TV_STRING_KEYS.items():
        en_val = en_data.get(arb_key)
        if not isinstance(en_val, str):
            raise ValueError(f"app_en.arb: missing required key '{arb_key}'")
        specs = extract_placeholders(en_data, arb_key)
        parsed = parse_icu_plural(en_val)
        key_placeholders[res_name] = specs
        key_is_plural[res_name] = parsed is not None
        key_exact_selectors[res_name] = (
            frozenset(parsed.exact) if parsed is not None else frozenset()
        )

    outputs: dict[pathlib.PurePosixPath, str] = {}
    for tag in sorted(arb_by_tag):
        data = arb_by_tag[tag]
        entries: list[tuple[str, str | list[tuple[str, str]], bool]] = []
        fallback_flags: list[tuple[str, bool]] = []
        for res_name, arb_key in TV_STRING_KEYS.items():
            raw_val = data.get(arb_key)
            # Apply the critical-string gate before skipping missing keys so an
            # unreviewed child locale (e.g. pt-BR) cannot inherit a reviewed
            # parent locale (e.g. pt) when the child ARB omits the key.
            is_gated = (
                tag != TEMPLATE_LOCALE
                and arb_key in status.critical
                and (
                    status.is_draft(tag, arb_key)
                    or status.needs_english(tag, arb_key, arb_by_tag)
                )
            )
            if arb_key in status.critical:
                fallback_flags.append((f"fallback_{res_name}", is_gated))
            if raw_val is None and not is_gated:
                continue
            if raw_val is not None and not isinstance(raw_val, str):
                raise ValueError(f"{tag}: '{arb_key}' must be a string")
            effective_val = en_data[arb_key] if is_gated else raw_val
            assert isinstance(effective_val, str)
            specs = key_placeholders[res_name]
            all_ph = frozenset(spec.name for spec in specs)
            non_count_ph = frozenset(
                spec.name for spec in specs if spec.fmt_char == "s"
            )
            context = f"{tag}:{arb_key}"
            if key_is_plural[res_name]:
                parsed = parse_icu_plural(effective_val)
                if parsed is None:
                    # Non-plural languages (e.g. ja, ko, tr, zh) use a single
                    # `other` item inside <plurals> for Compose parity.
                    rendered = format_android_text(
                        effective_val, specs, context, all_ph
                    )
                    entries.append((res_name, [("other", rendered)], is_gated))
                    exact_nums = sorted(key_exact_selectors[res_name], key=int)
                    for exact_num in exact_nums:
                        eq_name = f"{res_name}_eq_{exact_num}"
                        if eq_name in TV_STRING_KEYS:
                            raise ValueError(f"Resource name collision: {eq_name}")
                        entries.append((eq_name, rendered, is_gated))
                else:
                    items: list[tuple[str, str]] = []
                    for qty in CLDR_QUANTITY_ORDER:
                        if qty not in parsed.quantities:
                            continue
                        combined = f"{parsed.prefix}{parsed.quantities[qty]}{parsed.suffix}"
                        req_ph = (
                            all_ph
                            if qty == "other" or (qty == "one" and tag in ONE_MATCHES_GT_ONE)
                            else non_count_ph
                        )
                        rendered = format_android_text(
                            combined, specs, f"{context}[{qty}]", req_ph
                        )
                        items.append((qty, rendered))
                    entries.append((res_name, items, is_gated))
                    exact_nums = sorted(
                        key_exact_selectors[res_name] | set(parsed.exact), key=int
                    )
                    for exact_num in exact_nums:
                        eq_name = f"{res_name}_eq_{exact_num}"
                        if eq_name in TV_STRING_KEYS:
                            raise ValueError(f"Resource name collision: {eq_name}")
                        if exact_num in parsed.exact:
                            branch_text = parsed.exact[exact_num]
                        else:
                            # Populate sibling _eq_N using this locale's CLDR
                            # cardinal rule (or `other` if that category is
                            # absent) so Android never leaks English text.
                            fb_qty = exact_fallback_quantity(tag, exact_num, context)
                            branch_text = parsed.quantities.get(
                                fb_qty, parsed.quantities["other"]
                            )
                        combined = f"{parsed.prefix}{branch_text}{parsed.suffix}"
                        rendered = format_android_text(
                            combined, specs, f"{context}[={exact_num}]", non_count_ph
                        )
                        entries.append((eq_name, rendered, is_gated))
            else:
                if parse_icu_plural(effective_val) is not None:
                    raise ValueError(
                        f"{context}: unexpected plural syntax for non-plural key"
                    )
                rendered = format_android_text(effective_val, specs, context, all_ph)
                entries.append((res_name, rendered, is_gated))

        if not entries:
            continue
        xml_content = render_l10n_xml(entries, fallback_flags)
        for folder in locale_folders(tag):
            rel = pathlib.PurePosixPath(folder) / STRINGS_FILE_NAME
            if rel in outputs:
                raise ValueError(f"Resource path collision: {rel}")
            outputs[rel] = xml_content

    outputs[LOCALES_CONFIG_REL] = render_locales_config_xml(sorted(arb_by_tag))
    return outputs


def _existing_managed_files(res_dir: pathlib.Path) -> set[pathlib.PurePosixPath]:
    found: set[pathlib.PurePosixPath] = set()
    if not res_dir.is_dir():
        return found
    for child in res_dir.iterdir():
        if child.is_dir() and child.name.startswith("values"):
            candidate = child / STRINGS_FILE_NAME
            if candidate.is_file():
                found.add(pathlib.PurePosixPath(child.name) / STRINGS_FILE_NAME)
    cfg = res_dir / LOCALES_CONFIG_REL
    if cfg.is_file():
        found.add(LOCALES_CONFIG_REL)
    return found


def check_outputs(
    res_dir: pathlib.Path, outputs: dict[pathlib.PurePosixPath, str]
) -> list[str]:
    """Return human-readable drift messages without modifying ``res_dir``."""
    errors: list[str] = []
    existing = _existing_managed_files(res_dir)
    for stale in sorted(existing - set(outputs)):
        errors.append(f"stale generated file: {res_dir / stale}")
    for rel in sorted(outputs):
        target = res_dir / rel
        if not target.is_file():
            errors.append(f"missing generated file: {target}")
            continue
        actual = target.read_text(encoding="utf-8")
        expected = outputs[rel]
        if actual != expected:
            diff = "".join(
                difflib.unified_diff(
                    actual.splitlines(keepends=True),
                    expected.splitlines(keepends=True),
                    fromfile=str(rel),
                    tofile=f"{rel} (generated)",
                    n=2,
                )
            )
            errors.append(f"out of date: {target}\n{diff.rstrip()}")
    return errors


def write_outputs(
    res_dir: pathlib.Path, outputs: dict[pathlib.PurePosixPath, str]
) -> None:
    """Write generated XML files and remove stale ``values*/l10n.xml`` files."""
    existing = _existing_managed_files(res_dir)
    for rel, content in sorted(outputs.items()):
        target = res_dir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8", newline="\n")
    for stale in sorted(existing - set(outputs)):
        (res_dir / stale).unlink()


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate Android TV values*/l10n.xml and xml/locales_config.xml from l10n/app ARB files."
    )
    parser.add_argument(
        "--arb-dir",
        type=pathlib.Path,
        default=pathlib.Path("l10n/app"),
        help="Path to l10n/app directory containing app_*.arb files",
    )
    parser.add_argument(
        "--status-file",
        type=pathlib.Path,
        default=None,
        help="Path to l10n/status.json (defaults to <arb-dir>/../status.json)",
    )
    parser.add_argument(
        "--res-dir",
        type=pathlib.Path,
        default=pathlib.Path("ui-android-tv/src/main/res"),
        help="Target Android res/ directory",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify generated files are current without modifying disk",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    status_path = (
        args.status_file
        if args.status_file is not None
        else args.arb_dir.parent / "status.json"
    )
    if not status_path.is_file():
        print(f"ERROR: status file not found: {status_path}", file=sys.stderr)
        return 1
    try:
        outputs = build_outputs(args.arb_dir, status_path)
    except (ValueError, json.JSONDecodeError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    if args.check:
        errors = check_outputs(args.res_dir, outputs)
        if errors:
            for err in errors:
                print(err, file=sys.stderr)
            return 1
        print(f"TV l10n resources are current ({len(outputs)} files).")
        return 0

    write_outputs(args.res_dir, outputs)
    print(f"Wrote {len(outputs)} TV l10n files to {args.res_dir}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
