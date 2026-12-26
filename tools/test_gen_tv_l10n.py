#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests for tools/gen_tv_l10n.py."""

from __future__ import annotations

import json
import pathlib
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import gen_tv_l10n  # noqa: E402


def _base_en_arb() -> dict[str, object]:
    data: dict[str, object] = {"@@locale": "en"}
    for arb_key in gen_tv_l10n.TV_STRING_KEYS.values():
        data[arb_key] = f"en:{arb_key}"
    data["receiveOfferSummary"] = (
        "{files, plural, one{{files} file} other{{files} files}} · {size}"
    )
    data["@receiveOfferSummary"] = {
        "placeholders": {
            "files": {"type": "int", "format": "decimalPattern"},
            "size": {"type": "String"},
        }
    }
    data["itemsAndSize"] = (
        "{count, plural, one{{count} item} other{{count} items}} · {size}"
    )
    data["@itemsAndSize"] = {
        "placeholders": {
            "count": {"type": "int", "format": "decimalPattern"},
            "size": {"type": "String"},
        }
    }
    data["sendDoneBody"] = (
        "{count, plural, =1{The file arrived intact.} other{All {count} files arrived intact.}}"
    )
    data["@sendDoneBody"] = {
        "placeholders": {"count": {"type": "int", "format": "decimalPattern"}}
    }
    data["sendSomeFailed"] = (
        "{count, plural, =1{One file did not arrive intact and was discarded.} other{{count} files did not arrive intact and were discarded.}}"
    )
    data["@sendSomeFailed"] = {
        "placeholders": {"count": {"type": "int", "format": "decimalPattern"}}
    }
    data["receiveAndMore"] = "and {count} more"
    data["@receiveAndMore"] = {
        "placeholders": {"count": {"type": "int", "format": "decimalPattern"}}
    }
    data["receiveSaveTo"] = "Saved to {folder}"
    data["@receiveSaveTo"] = {"placeholders": {"folder": {"type": "String"}}}
    data["sendTextTooLong"] = "A text can be at most {size}."
    data["@sendTextTooLong"] = {"placeholders": {"size": {"type": "String"}}}
    data["progressPercent"] = "{percent}%"
    data["@progressPercent"] = {
        "placeholders": {"percent": {"type": "int", "format": "decimalPattern"}}
    }
    data["verificationTitle"] = "Verification words"
    data["verificationHint"] = "Check the four words."
    data["errorWrongCode"] = "Wrong code."
    return data


class LocaleFoldersTest(unittest.TestCase):
    def test_locale_folder_mapping_matches_m3_conventions(self) -> None:
        self.assertEqual(gen_tv_l10n.locale_folders("en"), ["values"])
        self.assertEqual(gen_tv_l10n.locale_folders("tr"), ["values-tr"])
        self.assertEqual(gen_tv_l10n.locale_folders("ar"), ["values-ar"])
        self.assertEqual(gen_tv_l10n.locale_folders("fa"), ["values-fa"])
        self.assertEqual(gen_tv_l10n.locale_folders("ur"), ["values-ur"])
        self.assertEqual(
            gen_tv_l10n.locale_folders("he"), ["values-he", "values-iw"]
        )
        self.assertEqual(
            gen_tv_l10n.locale_folders("id"), ["values-id", "values-in"]
        )
        self.assertEqual(gen_tv_l10n.locale_folders("pt_BR"), ["values-pt-rBR"])
        self.assertEqual(gen_tv_l10n.locale_folders("pt-PT"), ["values-pt-rPT"])
        self.assertEqual(
            gen_tv_l10n.locale_folders("zh_Hans"), ["values-b+zh+Hans"]
        )
        self.assertEqual(
            gen_tv_l10n.locale_folders("zh-Hant"), ["values-b+zh+Hant"]
        )

    def test_rejects_invalid_and_traversal_locale_tags(self) -> None:
        for bad in ("../etc", "en/../../x", "en_us", "123", "zh_Hans_CN", ""):
            with self.assertRaisesRegex(ValueError, "Invalid locale tag"):
                gen_tv_l10n.locale_folders(bad)
        with tempfile.TemporaryDirectory() as tmp:
            arb_dir = pathlib.Path(tmp)
            (arb_dir / "app_en.arb").write_text(
                json.dumps(_base_en_arb()), encoding="utf-8"
            )
            (arb_dir / "app_bad.arb").write_text(
                json.dumps({"@@locale": "../escape"}), encoding="utf-8"
            )
            with self.assertRaisesRegex(ValueError, "invalid @@locale"):
                gen_tv_l10n.load_arb_files(arb_dir)


class EscapingAndPluralTest(unittest.TestCase):
    def test_xml_and_android_escapes_and_percent(self) -> None:
        specs = [
            gen_tv_l10n.PlaceholderSpec("percent", 1, "d"),
        ]
        self.assertEqual(
            gen_tv_l10n.format_android_text("{percent}%", specs, "test"),
            "%1$d%%",
        )
        self.assertEqual(
            gen_tv_l10n.format_android_text("@start 'a' \"b\" <c> & d\ne", [], "test"),
            "\\@start \\'a\\' \\\"b\\\" &lt;c&gt; &amp; d\\ne",
        )
        self.assertEqual(
            gen_tv_l10n.format_android_text("?query\\path", [], "test"),
            "\\?query\\\\path",
        )

    def test_unknown_placeholder_and_unbalanced_brace_rejected(self) -> None:
        with self.assertRaisesRegex(ValueError, "unknown placeholder"):
            gen_tv_l10n.format_android_text("Hello {who}", [], "ctx")
        with self.assertRaisesRegex(ValueError, "unbalanced brace"):
            gen_tv_l10n.format_android_text("Hello {unclosed", [], "ctx")

    def test_parse_icu_plural_supports_prefix_suffix_and_nested_placeholders(self) -> None:
        parsed = gen_tv_l10n.parse_icu_plural(
            "Total: {files, plural, one{{files} file} other{{files} files}} · {size}"
        )
        assert parsed is not None
        self.assertEqual(parsed.prefix, "Total: ")
        self.assertEqual(
            parsed.quantities, {"one": "{files} file", "other": "{files} files"}
        )
        self.assertEqual(parsed.exact, {})
        self.assertEqual(parsed.suffix, " · {size}")

    def test_parse_icu_plural_keeps_exact_selectors_separate(self) -> None:
        parsed = gen_tv_l10n.parse_icu_plural(
            "{c, plural, =0{none} zero{zero-cat} =1{exact one} one{{c} file} other{{c} files}}"
        )
        assert parsed is not None
        self.assertEqual(parsed.exact, {"0": "none", "1": "exact one"})
        self.assertEqual(
            parsed.quantities,
            {"zero": "zero-cat", "one": "{c} file", "other": "{c} files"},
        )

    def test_parse_icu_plural_rejects_bad_syntax(self) -> None:
        with self.assertRaisesRegex(ValueError, "missing required 'other'"):
            gen_tv_l10n.parse_icu_plural("{c, plural, one{{c} file}}")
        with self.assertRaisesRegex(ValueError, "missing required 'other'"):
            gen_tv_l10n.parse_icu_plural("{c, plural, =0{none} =1{one}}")
        with self.assertRaisesRegex(ValueError, "Duplicate exact plural selector"):
            gen_tv_l10n.parse_icu_plural("{c, plural, =1{a} =1{b} other{c}}")
        with self.assertRaisesRegex(ValueError, "Duplicate Android plural quantity"):
            gen_tv_l10n.parse_icu_plural("{c, plural, one{a} one{b} other{c}}")
        with self.assertRaisesRegex(ValueError, "Unsupported plural selector"):
            gen_tv_l10n.parse_icu_plural("{c, plural, =2{two} other{c}}")
        with self.assertRaisesRegex(ValueError, "Nested plural unsupported"):
            gen_tv_l10n.parse_icu_plural(
                "{c, plural, other{{d, plural, other{x}}}}"
            )

    def test_exact_fallback_quantity_follows_cldr_rules(self) -> None:
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("fr", "0", "ctx"), "one")
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("pt", "0", "ctx"), "one")
        self.assertEqual(
            gen_tv_l10n.exact_fallback_quantity("pt-BR", "0", "ctx"), "one"
        )
        self.assertEqual(
            gen_tv_l10n.exact_fallback_quantity("pt-PT", "0", "ctx"), "other"
        )
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("ar", "0", "ctx"), "zero")
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("ru", "0", "ctx"), "many")
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("ro", "0", "ctx"), "few")
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("en", "0", "ctx"), "other")
        self.assertEqual(gen_tv_l10n.exact_fallback_quantity("ja", "1", "ctx"), "other")
        with self.assertRaisesRegex(ValueError, "no CLDR cardinal fallback"):
            gen_tv_l10n.exact_fallback_quantity("xx", "0", "ctx")

    def test_french_omitted_exact_zero_falls_back_to_one(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir = root / "l10n" / "app"
            arb_dir.mkdir(parents=True)
            en = _base_en_arb()
            en["sendDoneBody"] = (
                "{count, plural, =0{No files.} =1{One file.} other{{count} files.}}"
            )
            (arb_dir / "app_en.arb").write_text(json.dumps(en), encoding="utf-8")
            (arb_dir / "app_fr.arb").write_text(
                json.dumps(
                    {
                        "@@locale": "fr",
                        "sendDoneBody": (
                            "{count, plural, one{{count} fichier.} other{{count} fichiers.}}"
                        ),
                    }
                ),
                encoding="utf-8",
            )
            status_path = root / "l10n" / "status.json"
            status_path.write_text(
                json.dumps(
                    {
                        "critical": [],
                        "languages": {"fr": {"reviewed": False, "draft": []}},
                    }
                ),
                encoding="utf-8",
            )
            res_dir = root / "res"
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                    ]
                ),
                0,
            )
            fr_root = ET.parse(res_dir / "values-fr" / "l10n.xml").getroot()
            fr_strings = {el.attrib["name"]: el.text for el in fr_root.findall("string")}
            self.assertEqual(fr_strings["send_done_body_eq_0"], "%1$,d fichier.")
            self.assertEqual(fr_strings["send_done_body_eq_1"], "%1$,d fichier.")


class GeneratorIntegrationTest(unittest.TestCase):
    def _write_fixture(self, root: pathlib.Path) -> tuple[pathlib.Path, pathlib.Path]:
        arb_dir = root / "l10n" / "app"
        arb_dir.mkdir(parents=True)
        (arb_dir / "app_en.arb").write_text(
            json.dumps(_base_en_arb()), encoding="utf-8"
        )
        (arb_dir / "app_tr.arb").write_text(
            json.dumps(
                {
                    "@@locale": "tr",
                    "verificationTitle": "Doğrulama kelimeleri",
                    "receiveOfferSummary": "{files} dosya · {size}",
                    "progressPercent": "%{percent}",
                    "sendDoneBody": "{count, plural, =1{Dosya sağlam ulaştı.} other{{count} dosya sağlam ulaştı.}}",
                }
            ),
            encoding="utf-8",
        )
        (arb_dir / "app_ar.arb").write_text(
            json.dumps(
                {
                    "@@locale": "ar",
                    "verificationTitle": "كلمات التحقق",
                    "receiveOfferSummary": "{files, plural, zero{لا ملفات} one{ملف واحد} two{ملفان} few{{files} ملفات} many{{files} ملفًا} other{{files} ملف}} · {size}",
                }
            ),
            encoding="utf-8",
        )
        (arb_dir / "app_pt.arb").write_text(
            json.dumps(
                {
                    "@@locale": "pt",
                    "verificationTitle": "Palavras de verificação",
                }
            ),
            encoding="utf-8",
        )
        (arb_dir / "app_pt_BR.arb").write_text(
            json.dumps(
                {
                    "@@locale": "pt_BR",
                    "verificationTitle": "Palavras de verificação (BR)",
                }
            ),
            encoding="utf-8",
        )
        (arb_dir / "app_he.arb").write_text(
            json.dumps({"@@locale": "he", "done": "סיום"}), encoding="utf-8"
        )
        (arb_dir / "app_fr.arb").write_text(
            json.dumps(
                {
                    "@@locale": "fr",
                    "itemsAndSize": "{count, plural, one{{count} élément} many{{count} d'éléments} other{{count} éléments}} · {size}",
                    "sendDoneBody": "{count, plural, one{Le fichier est arrivé.} other{Tous les {count} fichiers sont arrivés.}}",
                }
            ),
            encoding="utf-8",
        )
        (arb_dir / "app_ru.arb").write_text(
            json.dumps(
                {
                    "@@locale": "ru",
                    "sendDoneBody": "{count, plural, =1{Один файл.} one{{count} файл.} other{{count} файлов.}}",
                }
            ),
            encoding="utf-8",
        )
        status_path = root / "l10n" / "status.json"
        status_path.write_text(
            json.dumps(
                {
                    "critical": ["verificationTitle", "verificationHint", "errorWrongCode"],
                    "languages": {
                        "tr": {"reviewed": True, "draft": []},
                        "ar": {"reviewed": False, "draft": []},
                        "pt": {"reviewed": True, "draft": []},
                        "pt-BR": {"reviewed": False, "draft": []},
                        "he": {"reviewed": False, "draft": []},
                        "fr": {"reviewed": False, "draft": []},
                        "ru": {"reviewed": False, "draft": []},
                    },
                }
            ),
            encoding="utf-8",
        )
        return arb_dir, status_path

    def test_critical_gate_plurals_aliases_and_check_mode(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            res_dir = root / "res"

            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                    ]
                ),
                0,
            )
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                        "--check",
                    ]
                ),
                0,
            )

            # Parse every generated XML file to guarantee well-formed output.
            xml_files = sorted(res_dir.rglob("*.xml"))
            self.assertGreaterEqual(len(xml_files), 8)
            for xml_file in xml_files:
                ET.parse(xml_file)

            # Reviewed Turkish keeps translated critical string, wraps flat plural
            # in <plurals>, and emits =1 separately as send_done_body_eq_1.
            tr_root = ET.parse(res_dir / "values-tr" / "l10n.xml").getroot()
            tr_strings = {el.attrib["name"]: el.text for el in tr_root.findall("string")}
            self.assertEqual(tr_strings["verification_title"], "Doğrulama kelimeleri")
            self.assertEqual(tr_strings["progress_percent"], "%%%1$,d")
            self.assertEqual(tr_strings["send_done_body_eq_1"], "Dosya sağlam ulaştı.")
            tr_plurals = {
                el.attrib["name"]: {
                    item.attrib["quantity"]: item.text for item in el.findall("item")
                }
                for el in tr_root.findall("plurals")
            }
            self.assertEqual(
                tr_plurals["receive_offer_summary"], {"other": "%1$,d dosya · %2$s"}
            )
            self.assertEqual(
                tr_plurals["send_done_body"],
                {"other": "%1$,d dosya sağlam ulaştı."},
            )

            # Russian keeps =1 separate from CLDR `one` (which also matches 21).
            ru_root = ET.parse(res_dir / "values-ru" / "l10n.xml").getroot()
            ru_strings = {el.attrib["name"]: el.text for el in ru_root.findall("string")}
            self.assertEqual(ru_strings["send_done_body_eq_1"], "Один файл.")
            ru_plurals = {
                item.attrib["quantity"]: item.text
                for item in ru_root.find("plurals[@name='send_done_body']").findall("item")
            }
            self.assertEqual(
                ru_plurals, {"one": "%1$,d файл.", "other": "%1$,d файлов."}
            )

            # French omits =1, so sibling send_done_body_eq_1 inherits French `one`
            # rather than falling back to English values/l10n.xml.
            fr_root = ET.parse(res_dir / "values-fr" / "l10n.xml").getroot()
            fr_strings = {el.attrib["name"]: el.text for el in fr_root.findall("string")}
            self.assertEqual(
                fr_strings["send_done_body_eq_1"], "Le fichier est arrivé."
            )

            # Unreviewed Arabic and unreviewed pt-BR (even when parent pt is reviewed!)
            # fall back to English for critical strings.
            ar_xml = (res_dir / "values-ar" / "l10n.xml").read_text(encoding="utf-8")
            self.assertIn("status.json critical gate", ar_xml)
            ar_root = ET.fromstring(ar_xml)
            ar_strings = {el.attrib["name"]: el.text for el in ar_root.findall("string")}
            self.assertEqual(ar_strings["verification_title"], "Verification words")
            ar_items = [
                (item.attrib["quantity"], item.text)
                for item in ar_root.find("plurals[@name='receive_offer_summary']").findall("item")
            ]
            self.assertEqual(
                [q for q, _ in ar_items],
                ["zero", "one", "two", "few", "many", "other"],
            )
            self.assertEqual(ar_items[0][1], "لا ملفات · %2$s")

            pt_br_root = ET.parse(res_dir / "values-pt-rBR" / "l10n.xml").getroot()
            pt_br_strings = {
                el.attrib["name"]: el.text for el in pt_br_root.findall("string")
            }
            self.assertEqual(pt_br_strings["verification_title"], "Verification words")

            pt_root = ET.parse(res_dir / "values-pt" / "l10n.xml").getroot()
            pt_strings = {el.attrib["name"]: el.text for el in pt_root.findall("string")}
            self.assertEqual(
                pt_strings["verification_title"], "Palavras de verificação"
            )

            # Hebrew alias values-iw and French apostrophe escaping.
            self.assertEqual(
                (res_dir / "values-he" / "l10n.xml").read_text(encoding="utf-8"),
                (res_dir / "values-iw" / "l10n.xml").read_text(encoding="utf-8"),
            )
            fr_xml = (res_dir / "values-fr" / "l10n.xml").read_text(encoding="utf-8")
            self.assertIn(r"d\'éléments", fr_xml)

            # locales_config.xml lists all ARB tags sorted.
            cfg_root = ET.parse(res_dir / "xml" / "locales_config.xml").getroot()
            tags = [
                el.attrib["{http://schemas.android.com/apk/res/android}name"]
                for el in cfg_root
            ]
            self.assertEqual(tags, ["ar", "en", "fr", "he", "pt", "pt-BR", "ru", "tr"])

            # --check fails on stale files and write mode cleans them up.
            stale = res_dir / "values-xx" / "l10n.xml"
            stale.parent.mkdir(parents=True)
            stale.write_text("<resources/>", encoding="utf-8")
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                        "--check",
                    ]
                ),
                1,
            )
            self.assertTrue(stale.exists())
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                    ]
                ),
                0,
            )
            self.assertFalse(stale.exists())

    def test_missing_status_file_fails_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir = root / "l10n" / "app"
            arb_dir.mkdir(parents=True)
            (arb_dir / "app_en.arb").write_text(
                json.dumps(_base_en_arb()), encoding="utf-8"
            )
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--res-dir",
                        str(root / "res"),
                    ]
                ),
                1,
            )

    def test_draft_key_in_reviewed_language_falls_back_to_english(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            status = json.loads(status_path.read_text(encoding="utf-8"))
            status["languages"]["tr"]["draft"] = ["verificationTitle"]
            status_path.write_text(json.dumps(status), encoding="utf-8")
            res_dir = root / "res"
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                    ]
                ),
                0,
            )
            tr_root = ET.parse(res_dir / "values-tr" / "l10n.xml").getroot()
            tr_strings = {el.attrib["name"]: el.text for el in tr_root.findall("string")}
            self.assertEqual(tr_strings["verification_title"], "Verification words")

    def test_unreviewed_child_omitting_critical_key_emits_english(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            # Remove verificationTitle from unreviewed pt-BR while reviewed pt defines it.
            (arb_dir / "app_pt_BR.arb").write_text(
                json.dumps({"@@locale": "pt_BR", "done": "Concluído"}),
                encoding="utf-8",
            )
            res_dir = root / "res"
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(res_dir),
                    ]
                ),
                0,
            )
            pt_root = ET.parse(res_dir / "values-pt" / "l10n.xml").getroot()
            pt_strings = {el.attrib["name"]: el.text for el in pt_root.findall("string")}
            self.assertEqual(
                pt_strings["verification_title"], "Palavras de verificação"
            )
            pt_br_root = ET.parse(res_dir / "values-pt-rBR" / "l10n.xml").getroot()
            pt_br_strings = {
                el.attrib["name"]: el.text for el in pt_br_root.findall("string")
            }
            self.assertEqual(pt_br_strings["verification_title"], "Verification words")
            self.assertEqual(pt_br_strings["verification_hint"], "Check the four words.")
            self.assertEqual(pt_br_strings["error_wrong_code"], "Wrong code.")

    def test_check_mode_fails_on_edited_and_deleted_files(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            res_dir = root / "res"
            args = [
                "--arb-dir",
                str(arb_dir),
                "--status-file",
                str(status_path),
                "--res-dir",
                str(res_dir),
            ]
            self.assertEqual(gen_tv_l10n.main(args), 0)
            self.assertEqual(gen_tv_l10n.main([*args, "--check"]), 0)

            target = res_dir / "values-tr" / "l10n.xml"
            original = target.read_text(encoding="utf-8")
            target.write_text(original + "<!-- drift -->\n", encoding="utf-8")
            self.assertEqual(gen_tv_l10n.main([*args, "--check"]), 1)

            target.unlink()
            self.assertEqual(gen_tv_l10n.main([*args, "--check"]), 1)

            self.assertEqual(gen_tv_l10n.main(args), 0)
            self.assertEqual(gen_tv_l10n.main([*args, "--check"]), 0)

    def test_dropped_placeholder_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            tr_path = arb_dir / "app_tr.arb"
            tr_data = json.loads(tr_path.read_text(encoding="utf-8"))
            tr_data["sendTextTooLong"] = "Metin çok uzun."
            tr_path.write_text(json.dumps(tr_data), encoding="utf-8")
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(root / "res"),
                    ]
                ),
                1,
            )

        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            ru_path = arb_dir / "app_ru.arb"
            ru_data = json.loads(ru_path.read_text(encoding="utf-8"))
            ru_data["sendDoneBody"] = (
                "{count, plural, =1{Один файл.} one{{count} файл.} other{Все файлы.}}"
            )
            ru_path.write_text(json.dumps(ru_data), encoding="utf-8")
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(root / "res"),
                    ]
                ),
                1,
            )

        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            arb_dir, status_path = self._write_fixture(root)
            ru_path = arb_dir / "app_ru.arb"
            ru_data = json.loads(ru_path.read_text(encoding="utf-8"))
            ru_data["itemsAndSize"] = (
                "{count, plural, one{Один элемент} other{{count} элементов · {size}}}"
            )
            ru_path.write_text(json.dumps(ru_data), encoding="utf-8")
            self.assertEqual(
                gen_tv_l10n.main(
                    [
                        "--arb-dir",
                        str(arb_dir),
                        "--status-file",
                        str(status_path),
                        "--res-dir",
                        str(root / "res"),
                    ]
                ),
                1,
            )

    def test_collapsible_whitespace_is_quoted(self) -> None:
        self.assertEqual(
            gen_tv_l10n.format_android_text(" leading", [], "ctx"),
            '" leading"',
        )
        self.assertEqual(
            gen_tv_l10n.format_android_text("trailing ", [], "ctx"),
            '"trailing "',
        )
        self.assertEqual(
            gen_tv_l10n.format_android_text("double  space", [], "ctx"),
            '"double  space"',
        )
        self.assertEqual(
            gen_tv_l10n.format_android_text('@quoted  "x"', [], "ctx"),
            '"@quoted  \\"x\\""',
        )

    def test_decimal_pattern_vs_plain_int_placeholder(self) -> None:
        data = {
            "@grouped": {
                "placeholders": {
                    "n": {"type": "int", "format": "decimalPattern"},
                    "p": {"type": "int"},
                }
            }
        }
        specs = gen_tv_l10n.extract_placeholders(data, "grouped")
        self.assertEqual(
            gen_tv_l10n.format_android_text("{n} / {p}", specs, "ctx"),
            "%1$,d / %2$d",
        )

    def test_ru_and_uk_reject_one_branch_missing_count(self) -> None:
        for locale in ("ru", "uk"):
            with tempfile.TemporaryDirectory() as tmp:
                root = pathlib.Path(tmp)
                arb_dir, status_path = self._write_fixture(root)
                arb_path = arb_dir / f"app_{locale}.arb"
                arb_data = {
                    "@@locale": locale,
                    "sendDoneBody": (
                        "{count, plural, =1{Один.} one{Один файл.} other{{count} файлов.}}"
                    ),
                }
                arb_path.write_text(json.dumps(arb_data), encoding="utf-8")
                self.assertEqual(
                    gen_tv_l10n.main(
                        [
                            "--arb-dir",
                            str(arb_dir),
                            "--status-file",
                            str(status_path),
                            "--res-dir",
                            str(root / "res"),
                        ]
                    ),
                    1,
                )


if __name__ == "__main__":
    unittest.main()
