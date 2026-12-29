// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.Locale as ComposeLocale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import java.math.BigInteger
import java.text.NumberFormat
import java.util.Locale

internal const val BIDI_FSI: String = "\u2068"
internal const val BIDI_PDI: String = "\u2069"

/** Maximum characters accepted into the TV Receive code input field. */
internal const val MAX_RECEIVE_CODE_INPUT_LENGTH: Int = 128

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

/**
 * Returns the generated `R.bool.fallback_*` flag for safety-critical errors (#509, #674).
 */
internal fun tvErrorFallbackBoolRes(kind: TvErrorKind): Int? = when (kind) {
    TvErrorKind.WrongCode -> R.bool.fallback_error_wrong_code
    TvErrorKind.InvalidOffer -> R.bool.fallback_error_invalid_offer
    else -> null
}

/**
 * Maps structured `totaldrop_core::Cause` names from Rust to localized `R.string.cause_*`.
 */
internal fun tvErrorCauseRes(cause: String): Int? = when (cause) {
    "TimedOut" -> R.string.cause_timed_out
    "ConnectionLost" -> R.string.cause_connection_lost
    "NoRoute" -> R.string.cause_no_route
    "Relay" -> R.string.cause_relay
    "Protocol" -> R.string.cause_protocol
    "DiskFull" -> R.string.cause_disk_full
    "NoPermission" -> R.string.cause_no_permission
    "NotFound" -> R.string.cause_not_found
    "ReadOnly" -> R.string.cause_read_only
    "FileChanged" -> R.string.cause_file_changed
    else -> null
}

/**
 * Matches upstream `receive_view_model.dart`: clears spent/invalidated transfer codes
 * when retrying or resetting after `WrongCode`, `Connect`, or `PeerLeft`.
 */
internal fun shouldClearCodeOnRetry(kind: TvErrorKind?): Boolean = when (kind) {
    TvErrorKind.WrongCode,
    TvErrorKind.Connect,
    TvErrorKind.PeerLeft,
    -> true
    else -> false
}

/**
 * Holds a safety-critical string and whether `status.json` gated it back to English (#509, #674).
 */
internal data class TvCriticalText(
    val text: String,
    val isEnglishFallback: Boolean,
)

@Composable
internal fun tvCriticalString(resId: Int, fallbackBoolResId: Int): TvCriticalText =
    TvCriticalText(
        text = stringResource(resId),
        isEnglishFallback = booleanResource(fallbackBoolResId),
    )

/**
 * Resolves a TV-local string from `values/strings.xml` / `values-tr/strings.xml`,
 * marking non-Turkish locales as English fallback so [TvSafeText] forces LTR layout
 * and English TalkBack pronunciation.
 */
@Composable
internal fun tvLocalString(resId: Int): TvCriticalText =
    tvCriticalString(resId, R.bool.tv_local_strings_english)

/**
 * Marks text as English for TalkBack TTS pronunciation (translates to `LocaleSpan(en)`).
 */
internal fun tvEnglishAnnotatedString(text: String): AnnotatedString =
    buildAnnotatedString {
        withStyle(SpanStyle(localeList = LocaleList(ComposeLocale("en")))) {
            append(text)
        }
    }

/**
 * Renders text forcing `LayoutDirection.Ltr` and English TalkBack voice whenever
 * [isEnglishFallback] is true (#509, #674); otherwise inherits screen direction.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvSafeText(
    text: String,
    isEnglishFallback: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    if (isEnglishFallback) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = tvEnglishAnnotatedString(text),
                style = style,
                color = color,
                modifier = modifier,
            )
        }
    } else {
        Text(
            text = text,
            style = style,
            color = color,
            modifier = modifier,
        )
    }
}

/**
 * Pure direction enum matching Unicode UAX #9 rules P2–P3 (`app/lib/ui/core/l10n.dart`).
 */
internal enum class TvTextDir {
    Ltr,
    Rtl,
    ;

    fun toLayoutDirection(): LayoutDirection = when (this) {
        Ltr -> LayoutDirection.Ltr
        Rtl -> LayoutDirection.Rtl
    }
}

private fun isRtlScriptCodePoint(cp: Int): Boolean =
    (cp in 0x0590..0x08FF) ||
        (cp in 0xFB1D..0xFDFF) ||
        (cp in 0xFE70..0xFEFF) ||
        (cp in 0x10800..0x10FFF) ||
        (cp in 0x1E800..0x1EEFF)

/**
 * Determines base direction of [text] from its first strong character outside
 * Unicode isolate spans (`U+2066..U+2069`), defaulting to [TvTextDir.Ltr] (#493).
 */
internal fun firstStrongDirection(text: String): TvTextDir {
    var isolateDepth = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        if (cp in 0x2066..0x2068) {
            isolateDepth += 1
            continue
        }
        if (cp == 0x2069) {
            if (isolateDepth > 0) isolateDepth -= 1
            continue
        }
        if (isolateDepth > 0) continue
        if (cp == 0x200E) return TvTextDir.Ltr
        if (cp == 0x200F || cp == 0x061C) return TvTextDir.Rtl
        if (Character.isLetter(cp)) {
            return if (isRtlScriptCodePoint(cp)) TvTextDir.Rtl else TvTextDir.Ltr
        }
    }
    return TvTextDir.Ltr
}

/**
 * Shortens Android primary/secondary user storage prefixes to readable `Download/...` paths.
 */
internal fun tvShortenSavedPath(sanitizedPath: String): String {
    val match = Regex("^/storage/emulated/[0-9]+/").find(sanitizedPath)
    return if (match != null) sanitizedPath.removePrefix(match.value) else sanitizedPath
}

/**
 * Localized format templates (`%1$s B`, `%1$s kB`, ..., `%1$s PB`).
 */
internal data class TvByteUnits(
    val bytes: (String) -> String,
    val kb: (String) -> String,
    val mb: (String) -> String,
    val gb: (String) -> String,
    val tb: (String) -> String,
    val pb: (String) -> String,
) {
    companion object {
        val ENGLISH_FALLBACK = TvByteUnits(
            bytes = { "$it B" },
            kb = { "$it kB" },
            mb = { "$it MB" },
            gb = { "$it GB" },
            tb = { "$it TB" },
            pb = { "$it PB" },
        )
    }
}

internal enum class TvByteUnit {
    Bytes,
    Kb,
    Mb,
    Gb,
    Tb,
    Pb,
}

internal data class TvFormattedBytes(
    val unit: TvByteUnit,
    val formattedValue: String,
)

/**
 * Exact `BigInteger`-based SI decimal byte formatter matching `totaldrop_l10n` and
 * `app/lib/ui/core/l10n.dart`: one decimal below 10 of a unit, whole numbers at 10+,
 * stepping to the next unit when rounded whole reaches 1000 (up to `PB`).
 */
internal fun formatSiBytesParts(
    bytes: Long,
    regionLocale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): TvFormattedBytes {
    val safeBytes = bytes.coerceAtLeast(0L)
    if (safeBytes < 1000L) {
        val intFmt = NumberFormat.getIntegerInstance(regionLocale)
        return TvFormattedBytes(TvByteUnit.Bytes, intFmt.format(safeBytes))
    }
    val units = listOf(
        TvByteUnit.Kb,
        TvByteUnit.Mb,
        TvByteUnit.Gb,
        TvByteUnit.Tb,
        TvByteUnit.Pb,
    )
    val thousand = BigInteger.valueOf(1000L)
    val ten = BigInteger.TEN
    val hundred = BigInteger.valueOf(100L)
    val two = BigInteger.valueOf(2L)
    var divisor = thousand
    val n = BigInteger.valueOf(safeBytes)
    for (unit in units.indices) {
        val half = divisor.divide(two)
        val tenths = n.multiply(ten).add(half).divide(divisor)
        val whole = n.add(half).divide(divisor)
        if (whole < thousand || unit == units.lastIndex) {
            val formatted = if (tenths < hundred) {
                val nf = NumberFormat.getNumberInstance(regionLocale).apply {
                    minimumFractionDigits = 1
                    maximumFractionDigits = 1
                }
                nf.format(tenths.toLong() / 10.0)
            } else {
                NumberFormat.getIntegerInstance(regionLocale).format(whole)
            }
            return TvFormattedBytes(units[unit], formatted)
        }
        divisor = divisor.multiply(thousand)
    }
    return TvFormattedBytes(TvByteUnit.Pb, NumberFormat.getIntegerInstance(regionLocale).format(n))
}

internal fun formatSiBytesLocalized(
    bytes: Long,
    units: TvByteUnits,
    regionLocale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): String {
    val parts = formatSiBytesParts(bytes = bytes, regionLocale = regionLocale)
    return when (parts.unit) {
        TvByteUnit.Bytes -> units.bytes(parts.formattedValue)
        TvByteUnit.Kb -> units.kb(parts.formattedValue)
        TvByteUnit.Mb -> units.mb(parts.formattedValue)
        TvByteUnit.Gb -> units.gb(parts.formattedValue)
        TvByteUnit.Tb -> units.tb(parts.formattedValue)
        TvByteUnit.Pb -> units.pb(parts.formattedValue)
    }
}

@Composable
internal fun tvFormatBytes(
    bytes: Long,
    regionLocale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): String {
    val parts = formatSiBytesParts(bytes = bytes, regionLocale = regionLocale)
    val resId = when (parts.unit) {
        TvByteUnit.Bytes -> R.string.size_bytes
        TvByteUnit.Kb -> R.string.size_kb
        TvByteUnit.Mb -> R.string.size_mb
        TvByteUnit.Gb -> R.string.size_gb
        TvByteUnit.Tb -> R.string.size_tb
        TvByteUnit.Pb -> R.string.size_pb
    }
    return stringResource(resId, parts.formattedValue)
}
