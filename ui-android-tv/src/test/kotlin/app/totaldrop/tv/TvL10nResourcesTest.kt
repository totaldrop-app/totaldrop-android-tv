// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class TvL10nResourcesTest {

    private fun resolveResDir(): File {
        val direct = File("src/main/res")
        if (direct.isDirectory) return direct
        return File("ui-android-tv/src/main/res")
    }

    @Test
    fun `resolveSendDoneBodyResource selects singular string for 1 and plural otherwise`() {
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_done_body, 0, 0L),
            resolveSendDoneBodyResource(0L),
        )
        assertEquals(
            SendDoneBodyResource.Singular(R.string.send_done_body_eq_1, 1L),
            resolveSendDoneBodyResource(1L),
        )
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_done_body, 2, 2L),
            resolveSendDoneBodyResource(2L),
        )
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_done_body, 21, 21L),
            resolveSendDoneBodyResource(21L),
        )
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_done_body, 1000, 1000L),
            resolveSendDoneBodyResource(1000L),
        )
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_done_body, 0, 0L),
            resolveSendDoneBodyResource(-3L),
        )
        assertTrue(tvUseSendDoneSingular(1L))
        assertFalse(tvUseSendDoneSingular(21L))
    }

    @Test
    fun `resolveSendSomeFailedResource selects singular string for 1 and plural otherwise`() {
        assertEquals(
            SendDoneBodyResource.Singular(R.string.send_some_failed_eq_1, 1L),
            resolveSendSomeFailedResource(1L),
        )
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_some_failed, 2, 2L),
            resolveSendSomeFailedResource(2L),
        )
        assertEquals(
            SendDoneBodyResource.Plural(R.plurals.send_some_failed, 21, 21L),
            resolveSendSomeFailedResource(21L),
        )
    }

    @Test
    fun `isolateLtrCode wraps code with Unicode FSI and PDI`() {
        assertEquals("\u20687-harbor-rocket\u2069", isolateLtrCode("7-harbor-rocket"))
    }

    @Test
    fun `plural quantity clamps safely to non-negative Int`() {
        assertEquals(0, tvPluralQuantity(-5L))
        assertEquals(0, tvPluralQuantity(0L))
        assertEquals(42, tvPluralQuantity(42L))
        assertEquals(Int.MAX_VALUE, tvPluralQuantity(Long.MAX_VALUE))
    }

    @Test
    fun `every TvErrorKind maps to a distinct string resource id`() {
        val ids = TvErrorKind.entries.map { tvErrorMessageRes(it) }
        assertEquals("Each TvErrorKind should map to its own resource", ids.size, ids.toSet().size)
        assertEquals(R.string.error_wrong_code, tvErrorMessageRes(TvErrorKind.WrongCode))
        assertEquals(R.string.error_invalid_code, tvErrorMessageRes(TvErrorKind.InvalidCode))
        assertEquals(R.string.error_other, tvErrorMessageRes(TvErrorKind.Other))
    }

    @Test
    fun `generated l10n xmls cover RTL locales and include eq_1 siblings`() {
        val resDir = resolveResDir()
        assertTrue("Expected locales_config.xml", File(resDir, "xml/locales_config.xml").isFile)
        val requiredDirs = listOf("values", "values-ar", "values-fa", "values-he", "values-iw", "values-ur", "values-tr")
        val factory = DocumentBuilderFactory.newInstance()
        for (dir in requiredDirs) {
            val xml = File(resDir, "$dir/l10n.xml")
            assertTrue("Missing generated file: ${xml.path}", xml.isFile)
            val doc = factory.newDocumentBuilder().parse(xml)
            val names = mutableSetOf<String>()
            val strings = doc.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                strings.item(i).attributes?.getNamedItem("name")?.nodeValue?.let(names::add)
            }
            assertTrue("Missing send_done_body_eq_1 in $dir/l10n.xml", "send_done_body_eq_1" in names)
            assertTrue("Missing send_some_failed_eq_1 in $dir/l10n.xml", "send_some_failed_eq_1" in names)
        }
    }

    @Test
    fun `eq_1 strings with format tokens use %1$,d compatible with singular count arg`() {
        val resDir = resolveResDir()
        val factory = DocumentBuilderFactory.newInstance()
        val valueDirs = resDir.listFiles { f -> f.isDirectory && f.name.startsWith("values") }
            .orEmpty()
            .sortedBy { it.name }
        var placeholderLocales = 0
        for (dir in valueDirs) {
            val xml = File(dir, "l10n.xml")
            if (!xml.isFile) continue
            val doc = factory.newDocumentBuilder().parse(xml)
            val strings = doc.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val node = strings.item(i)
                val name = node.attributes?.getNamedItem("name")?.nodeValue
                if (name == "send_done_body_eq_1" || name == "send_some_failed_eq_1") {
                    val value = node.textContent.orEmpty()
                    if (value.contains('%')) {
                        assertTrue(
                            "Expected %1$,d in ${dir.name}/l10n.xml $name, got: $value",
                            value.contains("%1$,d"),
                        )
                        placeholderLocales += 1
                    }
                }
            }
        }
        assertTrue("Expected locales with %1$,d in eq_1 strings", placeholderLocales >= 5)
    }

    @Test
    fun `critical fallback booleans mark unreviewed locales true and en or tr false`() {
        val resDir = resolveResDir()
        val factory = DocumentBuilderFactory.newInstance()
        val criticalFlags = listOf(
            "fallback_verification_title",
            "fallback_verification_hint",
            "fallback_error_wrong_code",
            "fallback_error_invalid_offer",
            "fallback_receive_accept",
            "fallback_receive_decline",
        )
        val expectedByDir = mapOf(
            "values" to "false",
            "values-tr" to "false",
            "values-ar" to "true",
            "values-he" to "true",
            "values-iw" to "true",
            "values-fa" to "true",
            "values-ur" to "true",
        )
        for ((dir, expected) in expectedByDir) {
            val doc = factory.newDocumentBuilder().parse(File(resDir, "$dir/l10n.xml"))
            val bools = doc.getElementsByTagName("bool")
            val byName = mutableMapOf<String, String>()
            for (i in 0 until bools.length) {
                val node = bools.item(i)
                val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
                byName[name] = node.textContent.orEmpty().trim()
            }
            for (flag in criticalFlags) {
                assertEquals("Unexpected $flag in $dir/l10n.xml", expected, byName[flag])
            }
        }
    }

    @Test
    fun `tv local english fallback bools and close text strings exist in values and values-tr`() {
        val resDir = resolveResDir()
        val factory = DocumentBuilderFactory.newInstance()

        val expectedBoolByDir = mapOf(
            "values" to "true",
            "values-tr" to "false",
        )
        for ((dir, expected) in expectedBoolByDir) {
            val boolsXml = File(resDir, "$dir/bools.xml")
            assertTrue("Missing ${boolsXml.path}", boolsXml.isFile)
            val doc = factory.newDocumentBuilder().parse(boolsXml)
            val bools = doc.getElementsByTagName("bool")
            val byName = mutableMapOf<String, String>()
            for (i in 0 until bools.length) {
                val node = bools.item(i)
                val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
                byName[name] = node.textContent.orEmpty().trim()
            }
            assertEquals(
                "Unexpected tv_local_strings_english in $dir/bools.xml",
                expected,
                byName["tv_local_strings_english"],
            )
        }

        val requiredCloseTextKeys = listOf(
            "tv_receive_close_text_title",
            "tv_receive_close_text_body",
            "tv_receive_close_text_confirm",
        )
        for (dir in listOf("values", "values-tr")) {
            val stringsXml = File(resDir, "$dir/strings.xml")
            assertTrue("Missing ${stringsXml.path}", stringsXml.isFile)
            val doc = factory.newDocumentBuilder().parse(stringsXml)
            val strings = doc.getElementsByTagName("string")
            val byName = mutableMapOf<String, String>()
            for (i in 0 until strings.length) {
                val node = strings.item(i)
                val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
                byName[name] = node.textContent.orEmpty().trim()
            }
            for (key in requiredCloseTextKeys) {
                assertTrue(
                    "Missing or blank $key in $dir/strings.xml",
                    !byName[key].isNullOrBlank(),
                )
            }
        }
    }
}
