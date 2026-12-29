// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.util.Locale

class TvUiGuardTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `tvReceiveNeedsExitConfirm guards connecting, offered, transferring, and unsaved text`() {
        assertFalse(tvReceiveNeedsExitConfirm(false, false, false, false))
        assertTrue(tvReceiveNeedsExitConfirm(true, false, false, false))
        assertTrue(tvReceiveNeedsExitConfirm(false, true, false, false))
        assertTrue(tvReceiveNeedsExitConfirm(false, false, true, false))
        assertTrue(tvReceiveNeedsExitConfirm(false, false, false, true))
    }

    @Test
    fun `shouldKeepTvReceiveStopConfirm keeps dialog only for unchanged guarded stage`() {
        assertTrue(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Connecting, TvReceiveStage.Connecting, false))
        assertTrue(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Offered, TvReceiveStage.Offered, false))
        assertTrue(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Transferring, TvReceiveStage.Transferring, false))
        assertTrue(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Done, TvReceiveStage.Done, true))

        // Stage changes must close the dialog immediately (including Connecting -> Offered and Transferring -> Done).
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Connecting, TvReceiveStage.Offered, false))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Connecting, TvReceiveStage.Failed, false))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Offered, TvReceiveStage.Transferring, false))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Offered, TvReceiveStage.Declining, false))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Transferring, TvReceiveStage.Done, false))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Transferring, TvReceiveStage.Done, true))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Transferring, TvReceiveStage.Failed, false))
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Done, TvReceiveStage.Entering, true))

        // Same stage where exit confirmation does not apply.
        assertFalse(shouldKeepTvReceiveStopConfirm(TvReceiveStage.Done, TvReceiveStage.Done, false))
        for (stage in listOf(
            TvReceiveStage.Entering,
            TvReceiveStage.Declining,
            TvReceiveStage.Declined,
            TvReceiveStage.Failed,
        )) {
            assertFalse(shouldKeepTvReceiveStopConfirm(stage, stage, false))
            assertFalse(shouldKeepTvReceiveStopConfirm(stage, stage, true))
        }

        // Null openedForStage never survives.
        for (stage in TvReceiveStage.entries) {
            assertFalse(shouldKeepTvReceiveStopConfirm(null, stage, false))
            assertFalse(shouldKeepTvReceiveStopConfirm(null, stage, true))
        }
    }

    @Test
    fun `resolveTvReceiveBackAction handles idle, declining, and dialog toggle states`() {
        for (stage in listOf(TvReceiveStage.Entering, TvReceiveStage.Declined, TvReceiveStage.Failed)) {
            assertEquals(TvReceiveBackAction.PassThrough, resolveTvReceiveBackAction(stage, false, false))
            assertEquals(TvReceiveBackAction.PassThrough, resolveTvReceiveBackAction(stage, false, true))
        }
        assertEquals(TvReceiveBackAction.PassThrough, resolveTvReceiveBackAction(TvReceiveStage.Done, false, false))
        assertEquals(TvReceiveBackAction.PassThrough, resolveTvReceiveBackAction(TvReceiveStage.Done, false, true))

        assertEquals(TvReceiveBackAction.Consume, resolveTvReceiveBackAction(TvReceiveStage.Declining, false, false))
        assertEquals(TvReceiveBackAction.Consume, resolveTvReceiveBackAction(TvReceiveStage.Declining, true, true))

        for (stage in listOf(TvReceiveStage.Connecting, TvReceiveStage.Offered, TvReceiveStage.Transferring)) {
            assertEquals(TvReceiveBackAction.ShowStopConfirm, resolveTvReceiveBackAction(stage, false, false))
            assertEquals(TvReceiveBackAction.DismissStopConfirm, resolveTvReceiveBackAction(stage, false, true))
        }
        assertEquals(TvReceiveBackAction.ShowStopConfirm, resolveTvReceiveBackAction(TvReceiveStage.Done, true, false))
        assertEquals(TvReceiveBackAction.DismissStopConfirm, resolveTvReceiveBackAction(TvReceiveStage.Done, true, true))
    }

    @Test
    fun `resolveTvReceiveStopConfirmAction re-checks live stage before acting`() {
        assertEquals(
            TvReceiveStopConfirmAction.DeclineOffer,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Offered,
                currentStage = TvReceiveStage.Offered,
                hasPendingOffer = true,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Offered,
                currentStage = TvReceiveStage.Offered,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.StopAndReset,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Connecting,
                currentStage = TvReceiveStage.Connecting,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.StopAndReset,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Transferring,
                currentStage = TvReceiveStage.Transferring,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.StopAndReset,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Done,
                currentStage = TvReceiveStage.Done,
                hasPendingOffer = false,
                hasUnsavedText = true,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Done,
                currentStage = TvReceiveStage.Done,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )

        // Late Stop/Close clicks after stage transition must only dismiss.
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Connecting,
                currentStage = TvReceiveStage.Offered,
                hasPendingOffer = true,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Transferring,
                currentStage = TvReceiveStage.Done,
                hasPendingOffer = false,
                hasUnsavedText = true,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Transferring,
                currentStage = TvReceiveStage.Done,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = TvReceiveStage.Transferring,
                currentStage = TvReceiveStage.Failed,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )
        assertEquals(
            TvReceiveStopConfirmAction.DismissOnly,
            resolveTvReceiveStopConfirmAction(
                openedForStage = null,
                currentStage = TvReceiveStage.Transferring,
                hasPendingOffer = false,
                hasUnsavedText = false,
            ),
        )
    }

    @Test
    fun `shouldClearCodeOnRetry clears spent codes only for WrongCode, Connect, and PeerLeft`() {
        assertTrue(shouldClearCodeOnRetry(TvErrorKind.WrongCode))
        assertTrue(shouldClearCodeOnRetry(TvErrorKind.Connect))
        assertTrue(shouldClearCodeOnRetry(TvErrorKind.PeerLeft))

        assertFalse(shouldClearCodeOnRetry(TvErrorKind.Declined))
        assertFalse(shouldClearCodeOnRetry(TvErrorKind.Stopped))
        assertFalse(shouldClearCodeOnRetry(TvErrorKind.InvalidCode))
        assertFalse(shouldClearCodeOnRetry(TvErrorKind.CodeNotInUse))
        assertFalse(shouldClearCodeOnRetry(TvErrorKind.RateLimited))
        assertFalse(shouldClearCodeOnRetry(TvErrorKind.RelayLimitExceeded))
        assertFalse(shouldClearCodeOnRetry(null))
    }

    @Test
    fun `formatSiBytes uses BigInteger rounding, rollover, and PB without overflow`() {
        assertEquals("0 B", formatSiBytes(0L, Locale.US))
        assertEquals("999 B", formatSiBytes(999L, Locale.US))
        assertEquals("1.0 kB", formatSiBytes(1_000L, Locale.US))
        assertEquals("9.9 kB", formatSiBytes(9_949L, Locale.US))
        assertEquals("10 kB", formatSiBytes(9_950L, Locale.US))
        assertEquals("1.0 MB", formatSiBytes(999_500L, Locale.US))
        assertEquals("1.0 GB", formatSiBytes(999_500_000L, Locale.US))
        assertEquals("9,223 PB", formatSiBytes(Long.MAX_VALUE, Locale.US))
        assertEquals("1,5 MB", formatSiBytes(1_500_000L, Locale.forLanguageTag("tr-TR")))
        assertEquals("0 B", formatSiBytes(-42L, Locale.US))
    }

    @Test
    fun `formatSiBytesParts and formatSiBytesLocalized map every unit cleanly`() {
        assertEquals(TvFormattedBytes(TvByteUnit.Bytes, "0"), formatSiBytesParts(0L, Locale.US))
        assertEquals(TvFormattedBytes(TvByteUnit.Kb, "1.0"), formatSiBytesParts(1_000L, Locale.US))
        assertEquals(TvFormattedBytes(TvByteUnit.Mb, "1,5"), formatSiBytesParts(1_500_000L, Locale.forLanguageTag("tr-TR")))
        assertEquals(TvFormattedBytes(TvByteUnit.Gb, "1.0"), formatSiBytesParts(999_500_000L, Locale.US))
        assertEquals(TvFormattedBytes(TvByteUnit.Tb, "1.0"), formatSiBytesParts(999_500_000_000L, Locale.US))
        assertEquals(TvFormattedBytes(TvByteUnit.Pb, "9,223"), formatSiBytesParts(Long.MAX_VALUE, Locale.US))

        val customUnits = TvByteUnits(
            bytes = { "$it octets" },
            kb = { "$it ko" },
            mb = { "$it Mo" },
            gb = { "$it Go" },
            tb = { "$it To" },
            pb = { "$it Po" },
        )
        assertEquals("42 octets", formatSiBytesLocalized(42L, customUnits, Locale.US))
        assertEquals("1.0 ko", formatSiBytesLocalized(1_000L, customUnits, Locale.US))
        assertEquals("1,5 Mo", formatSiBytesLocalized(1_500_000L, customUnits, Locale.forLanguageTag("tr-TR")))
        assertEquals("1.0 Go", formatSiBytesLocalized(999_500_000L, customUnits, Locale.US))
        assertEquals("1.0 To", formatSiBytesLocalized(999_500_000_000L, customUnits, Locale.US))
        assertEquals("9,223 Po", formatSiBytesLocalized(Long.MAX_VALUE, customUnits, Locale.US))
    }

    @Test
    fun `firstStrongDirection follows UAX 9 P2-P3 outside isolate spans`() {
        assertEquals(TvTextDir.Ltr, firstStrongDirection(""))
        assertEquals(TvTextDir.Ltr, firstStrongDirection("12345.pdf"))
        assertEquals(TvTextDir.Ltr, firstStrongDirection("0 Rapport.pdf"))
        assertEquals(TvTextDir.Rtl, firstStrongDirection("تقرير.pdf"))
        assertEquals(TvTextDir.Rtl, firstStrongDirection("📄 דוח.pdf"))
        assertEquals(TvTextDir.Ltr, firstStrongDirection("\u2068تقرير\u2069 report.pdf"))
        assertEquals(TvTextDir.Rtl, firstStrongDirection("\u200Freport.pdf"))
        assertEquals(TvTextDir.Ltr, firstStrongDirection("\u200Eتقرير.pdf"))
    }

    @Test
    fun `tvShortenSavedPath strips emulated user storage prefix`() {
        assertEquals(
            "Download/TotalDrop/photo.jpg",
            tvShortenSavedPath("/storage/emulated/0/Download/TotalDrop/photo.jpg"),
        )
        assertEquals(
            "Download/TotalDrop/nested/a.txt",
            tvShortenSavedPath("/storage/emulated/10/Download/TotalDrop/nested/a.txt"),
        )
        assertEquals(
            "/data/user/0/app.totaldrop.tv/files/a.txt",
            tvShortenSavedPath("/data/user/0/app.totaldrop.tv/files/a.txt"),
        )
    }

    @Test
    fun `tvErrorCauseRes maps all 10 structured core causes`() {
        val causes = listOf(
            "TimedOut",
            "ConnectionLost",
            "NoRoute",
            "Relay",
            "Protocol",
            "DiskFull",
            "NoPermission",
            "NotFound",
            "ReadOnly",
            "FileChanged",
        )
        val ids = causes.map {
            val res = tvErrorCauseRes(it)
            assertNotNull("Expected string resource for cause $it", res)
            res!!
        }
        assertEquals(causes.size, ids.toSet().size)
        assertNull(tvErrorCauseRes(""))
        assertNull(tvErrorCauseRes("UnknownCause"))
    }

    @Test
    fun `validateRendezvousServerUrl enforces strict wss URL rules`() {
        assertEquals(
            "wss://rendezvous.totaldrop.app",
            TvSettingsStore.validateRendezvousServerUrl("wss://rendezvous.totaldrop.app"),
        )
        assertEquals(
            "wss://relay.example:8443/ws",
            TvSettingsStore.validateRendezvousServerUrl("  wss://relay.example:8443/ws  "),
        )
        assertNull(TvSettingsStore.validateRendezvousServerUrl(""))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("ws://rendezvous.totaldrop.app"))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("https://rendezvous.totaldrop.app"))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("wss://user:pass@example.com"))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("wss://example.com?q=1"))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("wss://example.com#frag"))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("wss://example.com/bad path"))
        assertNull(TvSettingsStore.validateRendezvousServerUrl("wss:///missing-host"))
    }

    @Test
    fun `parseQrGrid validates dimensions, upper bound, and binary module chars`() {
        val ok = TvBridgeJson.parseQrGrid("""{"width":2,"modules":"1001"}""")
        assertEquals(2, ok.width)
        assertEquals("1001", ok.modules)

        assertEquals(0, TvBridgeJson.parseQrGrid("""{"width":0,"modules":""}""").width)
        assertEquals(0, TvBridgeJson.parseQrGrid("""{"width":201,"modules":""}""").width)
        assertEquals(0, TvBridgeJson.parseQrGrid("""{"width":2,"modules":"101"}""").width)
        assertEquals(0, TvBridgeJson.parseQrGrid("""{"width":2,"modules":"1021"}""").width)
    }

    @Test
    fun `NetworkTracker handles seed, make-before-break, break-before-make, and RA refresh`() {
        val tracker = NetworkTracker<String>()
        assertEquals("192.168.1.1", tracker.seed("wifi", "192.168.1.1", setOf("192.168.1.10")))
        assertNull(tracker.onLinkProperties("wifi", "192.168.1.1", setOf("192.168.1.10")))

        val avail = tracker.onAvailable("eth")
        assertEquals(NetworkTracker.Event(gateway = null, changed = true), avail)
        val props = tracker.onLinkProperties("eth", "10.0.0.1", setOf("10.0.0.5"))
        assertEquals(NetworkTracker.Event(gateway = "10.0.0.1", changed = false), props)
        assertNull(tracker.onLost("wifi"))

        val lost = tracker.onLost("eth")
        assertEquals(NetworkTracker.Event(gateway = null, changed = true), lost)
    }

    @Test
    fun `pickIpv4Gateway and pickStableAddresses filter special and temporary entries`() {
        val v4Gw = InetAddress.getByName("192.168.1.1")
        val any = InetAddress.getByName("0.0.0.0")
        val loop = InetAddress.getByName("127.0.0.1")
        val mcast = InetAddress.getByName("224.0.0.1")
        val bcast = InetAddress.getByName("255.255.255.255")
        val v6 = InetAddress.getByName("fe80::1")
        assertEquals(
            "192.168.1.1",
            pickIpv4Gateway(
                listOf(
                    false to v4Gw,
                    true to any,
                    true to loop,
                    true to mcast,
                    true to bcast,
                    true to v6,
                    true to v4Gw,
                ),
            ),
        )
        assertEquals(
            setOf("192.168.1.10"),
            pickStableAddresses(
                listOf(
                    InetAddress.getByName("192.168.1.10") to 0,
                    InetAddress.getByName("2001:db8::1") to IFA_F_TEMPORARY,
                    InetAddress.getByName("2001:db8::2") to IFA_F_DEPRECATED,
                    null to 0,
                ),
            ),
        )
    }

    @Test
    fun `DownloadsStorage scannablePaths expands directories and obeys limits`() {
        val f1 = tempFolder.newFile("a.txt").apply { writeText("a") }
        val sub = tempFolder.newFolder("sub")
        val f2 = File(sub, "b.txt").apply { writeText("b") }
        val f3 = File(sub, "c.txt").apply { writeText("c") }

        val all = DownloadsStorage.scannablePaths(
            listOf(f1.absolutePath, sub.absolutePath, "relative.txt", "/nonexistent/x.bin"),
        )
        assertEquals(setOf(f1.path, f2.path, f3.path), all.toSet())
        assertEquals(2, DownloadsStorage.scannablePaths(listOf(f1.absolutePath, sub.absolutePath), limit = 2).size)
        assertEquals(0, DownloadsStorage.scannablePaths(emptyList<String>()).size)
    }
}
