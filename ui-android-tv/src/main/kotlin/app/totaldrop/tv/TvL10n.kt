// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

internal const val BIDI_FSI: String = "\u2068"
internal const val BIDI_PDI: String = "\u2069"

/**
 * Isolates a left-to-right transfer code or identifier inside an RTL sentence
 * using Unicode First Strong Isolate (U+2068) ... Pop Directional Isolate (U+2069).
 */
internal fun isolateLtrCode(text: String): String = "$BIDI_FSI$text$BIDI_PDI"

/**
 * Shared localization helpers bridging generated per-locale `l10n.xml` resources
 * (from `l10n/app/app_*.arb` via `tools/gen_tv_l10n.py`) into Compose for TV.
 */
internal fun tvUseSendDoneSingular(count: Long): Boolean = count == 1L

internal fun tvPluralQuantity(count: Long): Int =
    count.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/**
 * Selected Android string/plural resource call for exact `=1` + `<plurals>` pairs.
 */
internal sealed interface SendDoneBodyResource {
    data class Singular(val resId: Int, val count: Long) : SendDoneBodyResource
    data class Plural(val resId: Int, val quantity: Int, val count: Long) : SendDoneBodyResource
}

internal fun resolveCountedEq1Resource(
    count: Long,
    singularResId: Int,
    pluralResId: Int,
): SendDoneBodyResource {
    val safeCount = count.coerceAtLeast(0L)
    return if (tvUseSendDoneSingular(safeCount)) {
        SendDoneBodyResource.Singular(singularResId, safeCount)
    } else {
        SendDoneBodyResource.Plural(
            resId = pluralResId,
            quantity = tvPluralQuantity(safeCount),
            count = safeCount,
        )
    }
}

internal fun resolveSendDoneBodyResource(count: Long): SendDoneBodyResource =
    resolveCountedEq1Resource(
        count = count,
        singularResId = R.string.send_done_body_eq_1,
        pluralResId = R.plurals.send_done_body,
    )

internal fun resolveSendSomeFailedResource(count: Long): SendDoneBodyResource =
    resolveCountedEq1Resource(
        count = count,
        singularResId = R.string.send_some_failed_eq_1,
        pluralResId = R.plurals.send_some_failed,
    )

/**
 * Resolves `send_done_body` safely across all 37 ARB locales.
 *
 * Fourteen locales (including `en`, `de`, `es`, `it`, and `tr`) intentionally
 * omit `<item quantity="one">` from `R.plurals.send_done_body` because the ICU
 * source uses an exact `=1` selector emitted as sibling `R.string.send_done_body_eq_1`.
 * `safeCount` is always passed as a format argument because `fr`, `pt`, `pt-BR`,
 * `ru`, and `uk` include `%1$,d` in `send_done_body_eq_1` (ignored where unused).
 */
@Composable
internal fun tvSendDoneBodyText(count: Long): String =
    when (val resolved = resolveSendDoneBodyResource(count)) {
        is SendDoneBodyResource.Singular -> stringResource(resolved.resId, resolved.count)
        is SendDoneBodyResource.Plural -> pluralStringResource(
            resolved.resId,
            resolved.quantity,
            resolved.count,
        )
    }

/**
 * Resolves `send_some_failed` safely across all 37 ARB locales when `filesFailed > 0`.
 */
@Composable
internal fun tvSendSomeFailedText(count: Long): String =
    when (val resolved = resolveSendSomeFailedResource(count)) {
        is SendDoneBodyResource.Singular -> stringResource(resolved.resId, resolved.count)
        is SendDoneBodyResource.Plural -> pluralStringResource(
            resolved.resId,
            resolved.quantity,
            resolved.count,
        )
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
    TvErrorKind.RateLimited -> R.string.error_rate_limited
    TvErrorKind.Server -> R.string.error_server
    TvErrorKind.Connect -> R.string.error_connect
    TvErrorKind.InvalidOffer -> R.string.error_invalid_offer
    TvErrorKind.Storage -> R.string.error_storage
    TvErrorKind.TextDamaged -> R.string.error_text_damaged
    TvErrorKind.RelayLimitExceeded -> R.string.error_relay_limit_exceeded
    TvErrorKind.Other -> R.string.error_other
}
