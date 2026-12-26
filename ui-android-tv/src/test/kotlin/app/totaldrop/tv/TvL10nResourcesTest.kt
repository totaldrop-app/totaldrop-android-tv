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
    fun `send done body routes count 1 to send_done_body_eq_1`() {
        assertFalse(tvUseSendDoneSingular(0L))
        assertTrue(tvUseSendDoneSingular(1L))
        assertFalse(tvUseSendDoneSingular(2L))
        assertFalse(tvUseSendDoneSingular(21L))
        assertFalse(tvUseSendDoneSingular(1000L))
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
    fun `generated l10n xmls cover RTL locales and include send_done_body_eq_1`() {
        val resDir = resolveResDir()
        assertTrue("Expected locales_config.xml", File(resDir, "xml/locales_config.xml").isFile)
        val requiredDirs = listOf("values", "values-ar", "values-fa", "values-he", "values-iw", "values-ur", "values-tr")
        val factory = DocumentBuilderFactory.newInstance()
        for (dir in requiredDirs) {
            val xml = File(resDir, "$dir/l10n.xml")
            assertTrue("Missing generated file: ${xml.path}", xml.isFile)
            val doc = factory.newDocumentBuilder().parse(xml)
            val strings = doc.getElementsByTagName("string")
            var foundEq1 = false
            for (i in 0 until strings.length) {
                val node = strings.item(i)
                val name = node.attributes?.getNamedItem("name")?.nodeValue
                if (name == "send_done_body_eq_1") {
                    foundEq1 = true
                    break
                }
            }
            assertTrue("Missing send_done_body_eq_1 in $dir/l10n.xml", foundEq1)
        }
    }
}
