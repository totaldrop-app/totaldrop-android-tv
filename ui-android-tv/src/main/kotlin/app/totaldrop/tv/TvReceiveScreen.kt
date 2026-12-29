// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class TvReceiveStage {
    Entering,
    Connecting,
    Offered,
    Declining,
    Declined,
    Transferring,
    Done,
    Failed,
}

/**
 * Pure helper keeping Back-guard rules testable on the JVM without Compose.
 */
internal fun tvReceiveNeedsExitConfirm(
    isConnecting: Boolean,
    isOffered: Boolean,
    isTransferring: Boolean,
    isDoneWithUnsavedText: Boolean,
): Boolean = isConnecting || isOffered || isTransferring || isDoneWithUnsavedText

internal enum class TvReceiveBackAction {
    PassThrough,
    Consume,
    ShowStopConfirm,
    DismissStopConfirm,
}

internal enum class TvReceiveStopConfirmAction {
    DismissOnly,
    DeclineOffer,
    StopAndReset,
}

internal fun tvReceiveStageNeedsExitConfirm(
    stage: TvReceiveStage,
    hasUnsavedText: Boolean,
): Boolean = tvReceiveNeedsExitConfirm(
    isConnecting = stage == TvReceiveStage.Connecting,
    isOffered = stage == TvReceiveStage.Offered,
    isTransferring = stage == TvReceiveStage.Transferring,
    isDoneWithUnsavedText = stage == TvReceiveStage.Done && hasUnsavedText,
)

/**
 * The confirmation dialog only survives while the screen remains in the exact stage
 * it was opened for and that stage still requires exit confirmation (so e.g.
 * Connecting -> Offered and Transferring -> Done(text) both close the dialog).
 */
internal fun shouldKeepTvReceiveStopConfirm(
    openedForStage: TvReceiveStage?,
    currentStage: TvReceiveStage,
    hasUnsavedText: Boolean,
): Boolean = openedForStage != null &&
    openedForStage == currentStage &&
    tvReceiveStageNeedsExitConfirm(currentStage, hasUnsavedText)

internal fun resolveTvReceiveBackAction(
    stage: TvReceiveStage,
    hasUnsavedText: Boolean,
    showingStopConfirm: Boolean,
): TvReceiveBackAction = when {
    stage == TvReceiveStage.Declining -> TvReceiveBackAction.Consume
    !tvReceiveStageNeedsExitConfirm(stage, hasUnsavedText) -> TvReceiveBackAction.PassThrough
    showingStopConfirm -> TvReceiveBackAction.DismissStopConfirm
    else -> TvReceiveBackAction.ShowStopConfirm
}

/**
 * Re-evaluates the live stage at click time so a late Stop/Close press can never
 * discard a newly arrived offer, result, error, or text.
 */
internal fun resolveTvReceiveStopConfirmAction(
    openedForStage: TvReceiveStage?,
    currentStage: TvReceiveStage,
    hasPendingOffer: Boolean,
    hasUnsavedText: Boolean,
): TvReceiveStopConfirmAction {
    if (!shouldKeepTvReceiveStopConfirm(openedForStage, currentStage, hasUnsavedText)) {
        return TvReceiveStopConfirmAction.DismissOnly
    }
    return when (currentStage) {
        TvReceiveStage.Offered -> if (hasPendingOffer) {
            TvReceiveStopConfirmAction.DeclineOffer
        } else {
            TvReceiveStopConfirmAction.DismissOnly
        }
        TvReceiveStage.Connecting,
        TvReceiveStage.Transferring,
        -> TvReceiveStopConfirmAction.StopAndReset
        TvReceiveStage.Done -> if (hasUnsavedText) {
            TvReceiveStopConfirmAction.StopAndReset
        } else {
            TvReceiveStopConfirmAction.DismissOnly
        }
        else -> TvReceiveStopConfirmAction.DismissOnly
    }
}

/**
 * 10-foot Android TV / Google TV Receive screen:
 * - Oversized 2-word (and optional 3-word strong) transfer code slot display (`7 - harbor - rocket`).
 * - Full D-Pad directional focus traversal across remote number buttons, keyboard text box,
 *   and Connect / Clear controls.
 * - Strict CPace 4-word verification display kept visible across `Offered` and `Transferring`,
 *   with `revealControls` BiDi protection and `firstStrongDirection` per filename.
 * - `BackHandler` + Stop confirmation dialog during active receive, pending offer (auto-declining
 *   on confirm), or unsaved received text (#21).
 * - English-fallback LTR + TalkBack `LocaleSpan(en)` for `status.json` critical keys (#509, #674).
 * - Floor-rounded regional progress indicator (#483) with localized TalkBack `stateDescription`.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TvReceiveScreen(
    bridge: TotalDropRustBridge,
    serverUrl: String,
    privacyRelayOnly: Boolean,
    downloadsDirectory: File,
    externalPrefillCode: String?,
    onExternalPrefillConsumed: () -> Unit,
    onCanAcceptLinkChanged: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var stage by remember { mutableStateOf(TvReceiveStage.Entering) }
    var rawCodeInput by remember { mutableStateOf("") }
    var invalidCodeWarning by remember { mutableStateOf(false) }
    var activeStopper by remember { mutableStateOf<TvStopperHandle?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var offer by remember { mutableStateOf<TvIncomingOffer?>(null) }
    var activeWords by remember { mutableStateOf<List<String>>(emptyList()) }
    var declinedWasText by remember { mutableStateOf(false) }
    var bytesDone by remember { mutableLongStateOf(0L) }
    var bytesTotal by remember { mutableLongStateOf(0L) }
    var summary by remember { mutableStateOf<TvTransferSummary?>(null) }
    var failure by remember { mutableStateOf<TvTransferError?>(null) }
    var showTechnicalDetail by remember { mutableStateOf(false) }
    var stopConfirmStage by remember { mutableStateOf<TvReceiveStage?>(null) }

    val connectButtonFocus = remember { FocusRequester() }
    val declineButtonFocus = remember { FocusRequester() }
    val keepGoingFocus = remember { FocusRequester() }

    val hasUnsavedText = summary?.text != null
    val needsExitConfirm = tvReceiveStageNeedsExitConfirm(stage, hasUnsavedText)
    val activeStopConfirmStage = stopConfirmStage?.takeIf {
        shouldKeepTvReceiveStopConfirm(it, stage, hasUnsavedText)
    }
    val isStopConfirmOpen = activeStopConfirmStage != null

    LaunchedEffect(stage, hasUnsavedText) {
        if (stopConfirmStage != null &&
            !shouldKeepTvReceiveStopConfirm(stopConfirmStage, stage, hasUnsavedText)
        ) {
            stopConfirmStage = null
        }
    }

    // Report whether incoming App Links (#445, T19) may safely replace the input box:
    // never during active connection/transfer, pending offer, or when showing received text.
    val canAcceptLink = stage == TvReceiveStage.Entering ||
        stage == TvReceiveStage.Failed ||
        stage == TvReceiveStage.Declined ||
        (stage == TvReceiveStage.Done && summary?.text == null)

    LaunchedEffect(canAcceptLink) {
        onCanAcceptLinkChanged(canAcceptLink)
    }

    LaunchedEffect(externalPrefillCode) {
        val code = externalPrefillCode ?: return@LaunchedEffect
        onExternalPrefillConsumed()
        if (canAcceptLink) {
            stage = TvReceiveStage.Entering
            summary = null
            failure = null
            activeWords = emptyList()
            showTechnicalDetail = false
            rawCodeInput = code.take(MAX_RECEIVE_CODE_INPUT_LENGTH)
            invalidCodeWarning = code.isEmpty()
        }
    }

    fun stopActiveReceive() {
        val stopper = activeStopper
        val job = activeJob
        val pendingOffer = offer
        activeStopper = null
        activeJob = null
        offer = null
        stopper?.stop()
        if (pendingOffer != null) {
            bridge.disposeOffer(pendingOffer)
        }
        if (job != null && job.isActive) {
            // The active coroutine closes stopper inside its NonCancellable finally block
            // strictly after the native JNI call returns.
            job.cancel()
        } else {
            stopper?.close()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onCanAcceptLinkChanged(true)
            stopActiveReceive()
        }
    }

    fun resetToEntering(clearCode: Boolean = false) {
        stopActiveReceive()
        stopConfirmStage = null
        if (clearCode) {
            rawCodeInput = ""
        }
        summary = null
        failure = null
        activeWords = emptyList()
        showTechnicalDetail = false
        bytesDone = 0L
        bytesTotal = 0L
        invalidCodeWarning = false
        stage = TvReceiveStage.Entering
    }

    fun beginDecline(incoming: TvIncomingOffer) {
        stopConfirmStage = null
        declinedWasText = incoming.isText
        // Transition out of Offered before clearing offer so LaunchedEffect
        // never requests focus on a detached Decline button FocusRequester.
        stage = TvReceiveStage.Declining
        offer = null
        activeWords = emptyList()
        val stopper = activeStopper
        activeStopper = null
        val declineJob = scope.launch {
            try {
                bridge.declineOffer(incoming)
            } finally {
                withContext(NonCancellable) {
                    bridge.disposeOffer(incoming)
                    stopper?.close()
                }
            }
            if (isActive) {
                stage = TvReceiveStage.Declined
            }
        }
        declineJob.invokeOnCompletion {
            bridge.disposeOffer(incoming)
            stopper?.close()
        }
        activeJob = declineJob
    }

    // Keep enabled while the dialog opens so a quick second Back press before the dialog
    // window gains focus dismisses the confirmation instead of finishing the activity.
    BackHandler(enabled = needsExitConfirm || stage == TvReceiveStage.Declining) {
        when (resolveTvReceiveBackAction(stage, hasUnsavedText, isStopConfirmOpen)) {
            TvReceiveBackAction.ShowStopConfirm -> stopConfirmStage = stage
            TvReceiveBackAction.DismissStopConfirm -> stopConfirmStage = null
            TvReceiveBackAction.Consume,
            TvReceiveBackAction.PassThrough,
            -> Unit
        }
    }

    fun startConnect() {
        val normalized = bridge.normalizeCode(rawCodeInput)
        if (normalized == null) {
            invalidCodeWarning = true
            return
        }
        invalidCodeWarning = false
        rawCodeInput = normalized
        stopActiveReceive()
        stopConfirmStage = null
        showTechnicalDetail = false
        activeWords = emptyList()
        val stopper = bridge.newStopper()
        activeStopper = stopper
        stage = TvReceiveStage.Connecting
        val handedOff = java.util.concurrent.atomic.AtomicBoolean(false)
        val connectJob = scope.launch {
            try {
                val result = bridge.connectReceive(
                    server = serverUrl,
                    code = normalized,
                    privacy = privacyRelayOnly,
                    stopper = stopper,
                )
                result.fold(
                    onSuccess = { incoming ->
                        if (isActive && activeStopper === stopper) {
                            offer = incoming
                            activeWords = incoming.words
                            stage = TvReceiveStage.Offered
                            handedOff.set(true)
                        } else {
                            bridge.disposeOffer(incoming)
                        }
                    },
                    onFailure = { err ->
                        if (isActive && activeStopper === stopper) {
                            failure = (err as? TvTransferError)
                                ?: TvTransferError(TvErrorKind.Other, err.message.orEmpty())
                            stage = TvReceiveStage.Failed
                        }
                    },
                )
            } finally {
                withContext(NonCancellable) {
                    if (!handedOff.get()) {
                        stopper.close()
                        if (activeStopper === stopper) {
                            activeStopper = null
                        }
                    }
                }
            }
        }
        connectJob.invokeOnCompletion {
            if (!handedOff.get()) {
                stopper.close()
            }
        }
        activeJob = connectJob
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            // Primary 10-foot interactive pane
            Column(
                modifier = Modifier
                    .weight(0.66f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(32.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                when (stage) {
                    TvReceiveStage.Entering -> {
                        Text(
                            text = stringResource(R.string.receive_title),
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = stringResource(R.string.receive_code_help),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        // Oversized 10-foot segmented preview pills (Number - Word 1 - Word 2 [+ Word 3])
                        OversizedCodeSlots(rawInput = bridge.revealControls(rawCodeInput))

                        // Remote-friendly text field with visible focus border
                        var textFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .border(
                                    width = if (textFocused) 3.dp else 1.dp,
                                    color = if (textFocused) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                )
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 24.dp, vertical = 18.dp)
                                .onFocusChanged { textFocused = it.isFocused },
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                if (rawCodeInput.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.receive_code_hint),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = rawCodeInput,
                                    onValueChange = { updated ->
                                        rawCodeInput = updated.take(MAX_RECEIVE_CODE_INPUT_LENGTH)
                                        invalidCodeWarning = false
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.titleLarge.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.None,
                                        autoCorrectEnabled = false,
                                        imeAction = ImeAction.Go,
                                    ),
                                    keyboardActions = KeyboardActions(onGo = { startConnect() }),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        // D-Pad quick digit & separator bar so users with basic 5-way remotes can start fast
                        val quickDigitsLabel = tvLocalString(R.string.tv_receive_quick_digits)
                        TvSafeText(
                            text = quickDigitsLabel.text,
                            isEnglishFallback = quickDigitsLabel.isEnglishFallback,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            (1..9).forEach { digit ->
                                OutlinedButton(
                                    onClick = {
                                        if (rawCodeInput.length < MAX_RECEIVE_CODE_INPUT_LENGTH) {
                                            rawCodeInput = (
                                                if (rawCodeInput.isEmpty()) {
                                                    "$digit-"
                                                } else {
                                                    "$rawCodeInput$digit"
                                                }
                                                ).take(MAX_RECEIVE_CODE_INPUT_LENGTH)
                                            invalidCodeWarning = false
                                        }
                                    },
                                ) {
                                    Text(text = "$digit")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (
                                        rawCodeInput.isNotEmpty() &&
                                        !rawCodeInput.endsWith("-") &&
                                        rawCodeInput.length < MAX_RECEIVE_CODE_INPUT_LENGTH
                                    ) {
                                        rawCodeInput = "$rawCodeInput-"
                                    }
                                },
                            ) {
                                val hyphenLabel = tvLocalString(R.string.tv_receive_hyphen)
                                TvSafeText(
                                    text = hyphenLabel.text,
                                    isEnglishFallback = hyphenLabel.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    if (rawCodeInput.isNotEmpty()) {
                                        rawCodeInput = rawCodeInput.dropLast(1)
                                    }
                                },
                            ) {
                                val backspaceLabel = tvLocalString(R.string.tv_receive_backspace)
                                TvSafeText(
                                    text = backspaceLabel.text,
                                    isEnglishFallback = backspaceLabel.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        if (invalidCodeWarning) {
                            Text(
                                text = stringResource(R.string.receive_code_invalid),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Button(
                                onClick = ::startConnect,
                                modifier = Modifier.focusRequester(connectButtonFocus),
                            ) {
                                Text(
                                    text = stringResource(R.string.receive_connect),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                            if (rawCodeInput.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        rawCodeInput = ""
                                        invalidCodeWarning = false
                                    },
                                ) {
                                    val clearLabel = tvLocalString(R.string.tv_receive_clear)
                                    TvSafeText(
                                        text = clearLabel.text,
                                        isEnglishFallback = clearLabel.isEnglishFallback,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    }

                    TvReceiveStage.Connecting -> {
                        val shownCode = isolateLtrCode(bridge.revealControls(rawCodeInput))
                        val connectingBody = tvLocalString(R.string.tv_receive_connecting_body)
                        Text(
                            text = "${stringResource(R.string.receive_connecting)} ($shownCode)",
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        TvSafeText(
                            text = connectingBody.text,
                            isEnglishFallback = connectingBody.isEnglishFallback,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = { resetToEntering(clearCode = false) }) {
                            Text(text = stringResource(R.string.stop))
                        }
                    }

                    TvReceiveStage.Offered -> {
                        val incoming = offer
                        if (incoming != null) {
                            LaunchedEffect(incoming.handle, isStopConfirmOpen) {
                                // Focus Decline first on TV so an accidental double-tap on OK never auto-saves.
                                // Only run while incoming != null and the Stop dialog is closed.
                                if (!isStopConfirmOpen) {
                                    declineButtonFocus.requestFocus()
                                }
                            }
                            val acceptLabel = if (incoming.isText) {
                                tvLocalString(R.string.tv_receive_show_text)
                            } else {
                                tvCriticalString(R.string.receive_accept, R.bool.fallback_receive_accept)
                            }
                            val declineLabel = tvCriticalString(
                                R.string.receive_decline,
                                R.bool.fallback_receive_decline,
                            )

                            Text(
                                text = stringResource(
                                    if (incoming.isText) R.string.receive_offer_text else R.string.receive_offer,
                                ),
                                style = MaterialTheme.typography.headlineMedium,
                                modifier = Modifier.semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Assertive
                                },
                            )
                            VerificationWordsBanner(words = activeWords)

                            val offerSummary = if (incoming.isText) {
                                "${stringResource(R.string.receive_offer_text_note)} (${isolateLtrCode(tvFormatBytes(incoming.totalBytes))})"
                            } else {
                                val base = pluralStringResource(
                                    R.plurals.receive_offer_summary,
                                    tvPluralQuantity(incoming.files),
                                    incoming.files,
                                    isolateLtrCode(tvFormatBytes(incoming.totalBytes)),
                                )
                                if (incoming.folders > 0L) {
                                    val folderPart = pluralStringResource(
                                        R.plurals.tv_receive_folders,
                                        tvPluralQuantity(incoming.folders),
                                        incoming.folders,
                                    )
                                    val shownFolders = if (booleanResource(R.bool.tv_local_strings_english)) {
                                        isolateLtrCode(folderPart)
                                    } else {
                                        folderPart
                                    }
                                    "$base · $shownFolders"
                                } else {
                                    base
                                }
                            }
                            Text(
                                text = offerSummary,
                                style = MaterialTheme.typography.titleLarge,
                            )

                            // Reveal BiDi/control characters and isolate base direction per filename.
                            incoming.names.take(6).forEach { rawName ->
                                val safeName = bridge.revealControls(rawName)
                                val nameDir = firstStrongDirection(safeName).toLayoutDirection()
                                CompositionLocalProvider(LocalLayoutDirection provides nameDir) {
                                    Text(
                                        text = "• $safeName",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                            }
                            if (incoming.names.size > 6) {
                                Text(
                                    text = stringResource(R.string.receive_and_more, incoming.names.size - 6),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // Decline (outlined, initially focused) precedes Accept (filled).
                            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                OutlinedButton(
                                    onClick = { beginDecline(incoming) },
                                    modifier = Modifier.focusRequester(declineButtonFocus),
                                ) {
                                    TvSafeText(
                                        text = declineLabel.text,
                                        isEnglishFallback = declineLabel.isEnglishFallback,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                Button(
                                    onClick = {
                                        // Transfer ownership of offer and stopper to the accept coroutine.
                                        // Keep activeWords visible across Transferring.
                                        offer = null
                                        val stopper = activeStopper ?: bridge.newStopper().also { activeStopper = it }
                                        stage = TvReceiveStage.Transferring
                                        bytesDone = 0L
                                        bytesTotal = incoming.totalBytes
                                        val acceptJob = scope.launch {
                                            try {
                                                val flow = if (incoming.isText) {
                                                    bridge.acceptText(incoming, stopper)
                                                } else {
                                                    bridge.acceptOffer(incoming, downloadsDirectory.absolutePath, stopper)
                                                }
                                                flow.collect { ev ->
                                                    if (activeStopper !== stopper) return@collect
                                                    when (ev.kind) {
                                                        TvEventKind.Progress -> {
                                                            bytesDone = ev.done
                                                            bytesTotal = ev.total
                                                        }
                                                        TvEventKind.Finished -> {
                                                            summary = ev.summary
                                                            if (!incoming.isText) {
                                                                DownloadsStorage.scanSaved(context, ev.summary?.saved)
                                                            }
                                                            stage = TvReceiveStage.Done
                                                        }
                                                        TvEventKind.Failed -> {
                                                            failure = ev.error
                                                            stage = TvReceiveStage.Failed
                                                        }
                                                        else -> Unit
                                                    }
                                                }
                                            } finally {
                                                withContext(NonCancellable) {
                                                    bridge.disposeOffer(incoming)
                                                    stopper.close()
                                                    if (activeStopper === stopper) {
                                                        activeStopper = null
                                                    }
                                                }
                                            }
                                        }
                                        // Dispose on settle outside the launched block so handles are released
                                        // even if cancellation lands before the coroutine starts executing.
                                        acceptJob.invokeOnCompletion {
                                            bridge.disposeOffer(incoming)
                                            stopper.close()
                                        }
                                        activeJob = acceptJob
                                    },
                                ) {
                                    TvSafeText(
                                        text = acceptLabel.text,
                                        isEnglishFallback = acceptLabel.isEnglishFallback,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    TvReceiveStage.Declining -> {
                        val decliningTitle = tvLocalString(R.string.tv_receive_declining_title)
                        val decliningBody = tvLocalString(R.string.tv_receive_declining_body)
                        TvSafeText(
                            text = decliningTitle.text,
                            isEnglishFallback = decliningTitle.isEnglishFallback,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        TvSafeText(
                            text = decliningBody.text,
                            isEnglishFallback = decliningBody.isEnglishFallback,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    TvReceiveStage.Declined -> {
                        Text(
                            text = stringResource(
                                if (declinedWasText) R.string.receive_text_declined else R.string.receive_declined,
                            ),
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        Button(onClick = { resetToEntering(clearCode = true) }) {
                            Text(text = stringResource(R.string.done))
                        }
                    }

                    TvReceiveStage.Transferring -> {
                        Text(
                            text = stringResource(R.string.receive_receiving),
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        VerificationWordsBanner(words = activeWords)
                        TvTransferProgressBar(done = bytesDone, total = bytesTotal)
                        OutlinedButton(onClick = { stopConfirmStage = stage }) {
                            Text(text = stringResource(R.string.stop))
                        }
                    }

                    TvReceiveStage.Done -> {
                        val result = summary
                        val failedCount = if (result?.text == null) result?.filesFailed ?: 0L else 0L
                        if (failedCount > 0L) {
                            Text(
                                text = tvSendSomeFailedText(failedCount),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Assertive
                                },
                            )
                        } else {
                            Text(
                                text = stringResource(
                                    if (result?.text != null) R.string.receive_text_done else R.string.receive_done,
                                ),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Polite
                                },
                            )
                        }
                        if (result?.text != null) {
                            val safeText = remember(result.text) { bridge.shownText(result.text) }
                            val textDir = firstStrongDirection(safeText.text).toLayoutDirection()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(20.dp),
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides textDir) {
                                    Text(
                                        text = safeText.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                            }
                            if (safeText.hidden) {
                                // TV receive screen is display-only (no copy action); avoid misleading copy instructions.
                                val hiddenNote = tvLocalString(R.string.tv_receive_text_hidden)
                                TvSafeText(
                                    text = hiddenNote.text,
                                    isEnglishFallback = hiddenNote.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (safeText.short) {
                                val shortenedNote = tvLocalString(R.string.tv_receive_text_shortened)
                                TvSafeText(
                                    text = shortenedNote.text,
                                    isEnglishFallback = shortenedNote.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else if (result != null && (failedCount == 0L || result.filesOk > 0L)) {
                            val doneSummary = pluralStringResource(
                                R.plurals.receive_offer_summary,
                                tvPluralQuantity(result.filesOk),
                                result.filesOk,
                                isolateLtrCode(tvFormatBytes(result.bytes)),
                            )
                            val shortenedDir = tvShortenSavedPath(
                                bridge.revealControls(downloadsDirectory.absolutePath),
                            )
                            val savedTo = stringResource(
                                R.string.receive_save_to,
                                isolateLtrCode(shortenedDir),
                            )
                            Text(
                                text = "$doneSummary · $savedTo",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (result.saved.isNotEmpty()) {
                                val savedLabel = tvLocalString(R.string.tv_receive_saved_files)
                                TvSafeText(
                                    text = savedLabel.text,
                                    isEnglishFallback = savedLabel.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                result.saved.take(6).forEach { rawSaved ->
                                    val safeSaved = tvShortenSavedPath(bridge.revealControls(rawSaved))
                                    val dir = firstStrongDirection(safeSaved).toLayoutDirection()
                                    CompositionLocalProvider(LocalLayoutDirection provides dir) {
                                        Text(
                                            text = "• $safeSaved",
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                                if (result.saved.size > 6) {
                                    Text(
                                        text = stringResource(R.string.receive_and_more, result.saved.size - 6),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        Button(onClick = { resetToEntering(clearCode = true) }) {
                            Text(text = stringResource(R.string.done))
                        }
                    }

                    TvReceiveStage.Failed -> {
                        val errorKind = failure?.kind ?: TvErrorKind.Other
                        val fallbackBoolRes = tvErrorFallbackBoolRes(errorKind)
                        val headline = if (fallbackBoolRes != null) {
                            tvCriticalString(tvErrorMessageRes(errorKind), fallbackBoolRes)
                        } else {
                            TvCriticalText(stringResource(tvErrorMessageRes(errorKind)), false)
                        }
                        val causeRes = failure?.errorCause?.let(::tvErrorCauseRes)
                        val detail = bridge.revealControls(failure?.detail.orEmpty())

                        TvSafeText(
                            text = headline.text,
                            isEnglishFallback = headline.isEnglishFallback,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Assertive
                            },
                        )
                        if (causeRes != null) {
                            Text(
                                text = stringResource(causeRes),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        if (detail.isNotBlank()) {
                            OutlinedButton(onClick = { showTechnicalDetail = !showTechnicalDetail }) {
                                val toggleLabel = if (showTechnicalDetail) {
                                    tvLocalString(R.string.tv_hide_details)
                                } else {
                                    TvCriticalText(stringResource(R.string.more_info), false)
                                }
                                TvSafeText(
                                    text = toggleLabel.text,
                                    isEnglishFallback = toggleLabel.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            if (showTechnicalDetail) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = stringResource(R.string.technical_detail),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = tvEnglishAnnotatedString(detail),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = {
                                resetToEntering(clearCode = shouldClearCodeOnRetry(errorKind))
                            },
                        ) {
                            Text(text = stringResource(R.string.try_again))
                        }
                    }
                }
            }

            // Right-hand 10-foot companion QR & security card
            Surface(
                modifier = Modifier
                    .weight(0.34f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                colors = SurfaceDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    val qrTitle = tvLocalString(R.string.tv_receive_qr_title)
                    val qrSteps = tvLocalString(R.string.tv_receive_qr_steps)
                    TvSafeText(
                        text = qrTitle.text,
                        isEnglishFallback = qrTitle.isEnglishFallback,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    TvQrPairingCard(
                        content = "https://totaldrop.app",
                        accessibilityLabel = stringResource(R.string.tv_receive_qr_a11y),
                        size = 210.dp,
                    )
                    TvSafeText(
                        text = qrSteps.text,
                        isEnglishFallback = qrSteps.isEnglishFallback,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }

        if (activeStopConfirmStage != null) {
            Dialog(
                onDismissRequest = { stopConfirmStage = null },
                properties = DialogProperties(
                    dismissOnBackPress = true,
                    dismissOnClickOutside = false,
                ),
            ) {
                LaunchedEffect(activeStopConfirmStage) {
                    keepGoingFocus.requestFocus()
                }
                val isClosingText = activeStopConfirmStage == TvReceiveStage.Done
                val titleText = if (isClosingText) {
                    tvLocalString(R.string.tv_receive_close_text_title)
                } else {
                    TvCriticalText(stringResource(R.string.cancel_transfer_title), false)
                }
                val bodyText = if (isClosingText) {
                    tvLocalString(R.string.tv_receive_close_text_body)
                } else {
                    TvCriticalText(stringResource(R.string.cancel_transfer_body), false)
                }
                val confirmText = if (isClosingText) {
                    tvLocalString(R.string.tv_receive_close_text_confirm)
                } else {
                    TvCriticalText(stringResource(R.string.stop), false)
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { paneTitle = titleText.text },
                    shape = RoundedCornerShape(24.dp),
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(32.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        TvSafeText(
                            text = titleText.text,
                            isEnglishFallback = titleText.isEnglishFallback,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Assertive
                            },
                        )
                        TvSafeText(
                            text = bodyText.text,
                            isEnglishFallback = bodyText.isEnglishFallback,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Button(
                                onClick = { stopConfirmStage = null },
                                modifier = Modifier.focusRequester(keepGoingFocus),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isClosingText) R.string.cancel else R.string.keep_going,
                                    ),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val pending = offer
                                    val action = resolveTvReceiveStopConfirmAction(
                                        openedForStage = stopConfirmStage,
                                        currentStage = stage,
                                        hasPendingOffer = pending != null,
                                        hasUnsavedText = summary?.text != null,
                                    )
                                    stopConfirmStage = null
                                    when (action) {
                                        TvReceiveStopConfirmAction.DeclineOffer -> {
                                            if (pending != null) beginDecline(pending)
                                        }
                                        TvReceiveStopConfirmAction.StopAndReset -> resetToEntering(clearCode = true)
                                        TvReceiveStopConfirmAction.DismissOnly -> Unit
                                    }
                                },
                            ) {
                                TvSafeText(
                                    text = confirmText.text,
                                    isEnglishFallback = confirmText.isEnglishFallback,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun OversizedCodeSlots(rawInput: String) {
    val tokens = rawInput
        .trim()
        .split(Regex("[\\s-]+"))
        .filter { it.isNotEmpty() }
    val wordOne = tvLocalString(R.string.tv_receive_slot_word_one)
    val wordTwo = tvLocalString(R.string.tv_receive_slot_word_two)
    val slotLabels = listOf(
        tokens.getOrNull(0) ?: "#",
        tokens.getOrNull(1) ?: wordOne.text,
        tokens.getOrNull(2) ?: wordTwo.text,
    ) + if (tokens.size >= 4) listOf(tokens[3]) else emptyList()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            slotLabels.forEachIndexed { index, part ->
                val filled = index < tokens.size
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (filled) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .padding(horizontal = 22.dp, vertical = 14.dp),
                ) {
                    if (filled) {
                        Text(
                            text = tvEnglishAnnotatedString(part),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else if (index in 1..2 && wordOne.isEnglishFallback) {
                        Text(
                            text = tvEnglishAnnotatedString(part),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = part,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (index < slotLabels.lastIndex) {
                    Text(
                        text = "-",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun VerificationWordsBanner(words: List<String>) {
    if (words.isEmpty()) return
    val title = tvCriticalString(R.string.verification_title, R.bool.fallback_verification_title)
    val hint = tvCriticalString(R.string.verification_hint, R.bool.fallback_verification_hint)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TvSafeText(
            text = title.text,
            isEnglishFallback = title.isEnglishFallback,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = tvEnglishAnnotatedString(words.joinToString("   •   ")),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        TvSafeText(
            text = hint.text,
            isEnglishFallback = hint.isEnglishFallback,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * Floor-rounded regional progress bar (#483):
 * TalkBack `stateDescription` reports the localized `progress_percent` string matching
 * the exact floor-rounded integer `wholePercent` shown visually, and renders an
 * indeterminate moving bar when `total <= 0`.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvTransferProgressBar(done: Long, total: Long) {
    val indeterminate = total <= 0L
    val pct = computeFloorPercent(done, total)
    val fraction = if (!indeterminate) (pct.wholePercent / 100f).coerceIn(0f, 1f) else 0f
    val localizedState = if (indeterminate) {
        stringResource(R.string.receive_receiving)
    } else {
        stringResource(R.string.progress_percent, pct.wholePercent)
    }

    var sweepStart by remember { mutableFloatStateOf(0.01f) }
    LaunchedEffect(indeterminate) {
        if (!indeterminate) return@LaunchedEffect
        var direction = 1f
        while (true) {
            delay(80L)
            val next = sweepStart + direction * 0.06f
            if (next >= 0.69f) {
                sweepStart = 0.69f
                direction = -1f
            } else if (next <= 0.01f) {
                sweepStart = 0.01f
                direction = 1f
            } else {
                sweepStart = next
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                stateDescription = localizedState
                progressBarRangeInfo = if (indeterminate) {
                    ProgressBarRangeInfo.Indeterminate
                } else {
                    ProgressBarRangeInfo(
                        current = pct.wholePercent.toFloat(),
                        range = 0f..100f,
                        steps = 99,
                    )
                }
            },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val doneLabel = tvFormatBytes(done)
            val totalLabel = tvFormatBytes(total)
            val byteSummary = if (indeterminate) {
                isolateLtrCode(doneLabel)
            } else {
                isolateLtrCode("$doneLabel / $totalLabel")
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = byteSummary,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (!indeterminate) {
                Text(
                    text = pct.regionalLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (indeterminate) {
                val trailingWeight = (1f - sweepStart - 0.30f).coerceAtLeast(0.01f)
                Row(modifier = Modifier.fillMaxSize()) {
                    Spacer(modifier = Modifier.weight(sweepStart.coerceAtLeast(0.01f)))
                    Box(
                        modifier = Modifier
                            .weight(0.30f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Spacer(modifier = Modifier.weight(trailingWeight))
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}
