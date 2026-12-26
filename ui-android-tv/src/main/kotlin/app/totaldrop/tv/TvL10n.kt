// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * Shared localization helpers bridging generated per-locale `l10n.xml` resources
 * (from `l10n/app/app_*.arb` via `tools/gen_tv_l10n.py`) into Compose for TV.
 */
internal fun tvUseSendDoneSingular(count: Long): Boolean = count == 1L

internal fun tvPluralQuantity(count: Long): Int =
    count.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/**
 * Resolves `send_done_body` safely across all 37 ARB locales.
 *
 * Fourteen locales (including `en`, `de`, `es`, `it`, and `tr`) intentionally
 * omit `<item quantity="one">` from `R.plurals.send_done_body` because the ICU
 * source uses an exact `=1` selector emitted as sibling `R.string.send_done_body_eq_1`.
 */
@Composable
internal fun tvSendDoneBodyText(count: Long): String {
    val safeCount = count.coerceAtLeast(0L)
    return if (tvUseSendDoneSingular(safeCount)) {
        stringResource(R.string.send_done_body_eq_1)
    } else {
        pluralStringResource(R.plurals.send_done_body, tvPluralQuantity(safeCount), safeCount)
    }
}

/**
 * Maps every [TvErrorKind] exhaustively to its localized `R.string.error_*` resource.
 */
internal fun tvErrorMessageRes(kind: TvErrorKind): Int = when (kind) {
    TvErrorKind.WrongCode -> R.string.error_wrong_code
    TvErrorKind.PeerLeft -> R.string.error_peer_left
    TvErrorKind.Declined -> R.string.error_declined
    TvErrorKind.Cancelled -> R.string.error_cancelled
    TvErrorKind.Stopped -> R.string.error_stopped
    TvErrorKind.InvalidCode -> R.string.error_invalid_code
    TvErrorKind.CodeNotInUse -> R.string.error_code_not_in_use
    TvErrorKind.CodeExpired -> R.string.error_code_expired
    TvErrorKind.BadServer -> R.string.error_bad_server
    TvErrorKind.Server -> R.string.error_server
    TvErrorKind.Connect -> R.string.error_connect
    TvErrorKind.InvalidOffer -> R.string.error_invalid_offer
    TvErrorKind.Storage -> R.string.error_storage
    TvErrorKind.TextDamaged -> R.string.error_text_damaged
    TvErrorKind.Other -> R.string.error_other
}
