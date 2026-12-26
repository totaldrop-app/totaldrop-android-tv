// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvTabLinkAndBackGuardTest {

    @Test
    fun `evaluateTvTabSwitch returns SameTab without changing active session`() {
        assertEquals(
            TvTabSwitchOutcome.SameTab,
            evaluateTvTabSwitch(
                currentTab = 0,
                targetTab = 0,
                receiveCanAcceptLink = false,
                sendBusy = true,
            ),
        )
        assertEquals(
            TvTabSwitchOutcome.SameTab,
            evaluateTvTabSwitch(
                currentTab = 1,
                targetTab = 1,
                receiveCanAcceptLink = true,
                sendBusy = false,
            ),
        )
    }

    @Test
    fun `evaluateTvTabSwitch allows switching only when Receive and Send are idle`() {
        assertEquals(
            TvTabSwitchOutcome.Switched,
            evaluateTvTabSwitch(0, 1, receiveCanAcceptLink = true, sendBusy = false),
        )
        assertEquals(
            TvTabSwitchOutcome.Blocked,
            evaluateTvTabSwitch(0, 1, receiveCanAcceptLink = false, sendBusy = false),
        )
        assertEquals(
            TvTabSwitchOutcome.Blocked,
            evaluateTvTabSwitch(1, 0, receiveCanAcceptLink = true, sendBusy = true),
        )
        assertEquals(
            TvTabSwitchOutcome.Blocked,
            evaluateTvTabSwitch(1, 0, receiveCanAcceptLink = false, sendBusy = true),
        )
    }

    @Test
    fun `evaluateTvIncomingLink refuses to invoke parser when session is busy`() {
        var parserCalled = false
        val busyReceive = evaluateTvIncomingLink(
            rawUri = "https://totaldrop.app/r#7-harbor-rocket",
            receiveCanAcceptLink = false,
            sendBusy = false,
        ) {
            parserCalled = true
            "7-harbor-rocket"
        }
        assertEquals(TvIncomingLinkDecision.IgnoredBusy, busyReceive.decision)
        assertNull(busyReceive.parsedCode)

        val busySend = evaluateTvIncomingLink(
            rawUri = "totaldrop://r/7-harbor-rocket",
            receiveCanAcceptLink = true,
            sendBusy = true,
        ) {
            parserCalled = true
            "7-harbor-rocket"
        }
        assertEquals(TvIncomingLinkDecision.IgnoredBusy, busySend.decision)
        assertNull(busySend.parsedCode)
        assertTrue("codeFromLink must not run while a session is active", !parserCalled)
    }

    @Test
    fun `evaluateTvIncomingLink prefills valid code, clears invalid code, and ignores empty links`() {
        val valid = evaluateTvIncomingLink(
            rawUri = "https://totaldrop.app/r#7-harbor-rocket",
            receiveCanAcceptLink = true,
            sendBusy = false,
        ) { "7-harbor-rocket" }
        assertEquals(TvIncomingLinkDecision.PrefillValidCode, valid.decision)
        assertEquals("7-harbor-rocket", valid.parsedCode)

        val invalid = evaluateTvIncomingLink(
            rawUri = "https://totaldrop.app/r#not-a-valid-code",
            receiveCanAcceptLink = true,
            sendBusy = false,
        ) { null }
        assertEquals(TvIncomingLinkDecision.ClearInvalidCode, invalid.decision)
        assertNull(invalid.parsedCode)

        for (emptyUri in listOf(
            "totaldrop://r",
            "totaldrop://r/",
            "https://totaldrop.app/r",
            "https://totaldrop.app/r#",
        )) {
            val empty = evaluateTvIncomingLink(
                rawUri = emptyUri,
                receiveCanAcceptLink = true,
                sendBusy = false,
            ) { null }
            assertEquals("Expected IgnoredEmpty for $emptyUri", TvIncomingLinkDecision.IgnoredEmpty, empty.decision)
            assertNull(empty.parsedCode)
        }
    }

    @Test
    fun `resolveTvSendBackAction confirms before cancelling active send and dismisses on second back`() {
        assertEquals(
            TvSendBackAction.PassThrough,
            resolveTvSendBackAction(isBusy = false, showingCancelConfirm = false),
        )
        assertEquals(
            TvSendBackAction.PassThrough,
            resolveTvSendBackAction(isBusy = false, showingCancelConfirm = true),
        )
        assertEquals(
            TvSendBackAction.ShowCancelConfirm,
            resolveTvSendBackAction(isBusy = true, showingCancelConfirm = false),
        )
        assertEquals(
            TvSendBackAction.DismissCancelConfirm,
            resolveTvSendBackAction(isBusy = true, showingCancelConfirm = true),
        )
    }
}
