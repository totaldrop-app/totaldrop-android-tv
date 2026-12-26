// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class TvSendStage {
    Picking,
    Preparing,
    WaitingForPeer,
    Transferring,
    Done,
    Failed,
}

/**
 * 10-foot Android TV / Google TV Send screen:
 * - D-Pad navigable local TV folder/file picker (`Downloads`) + quick text-note sender.
 * - Optional 3-word strong code toggle (`strong = true`).
 * - Oversized 2-word / 3-word pairing code banner paired side-by-side with a crisp vector QR
 *   code (`https://totaldrop.app/r#<code>`) for instant phone/tablet camera scanning across the room.
 * - CPace 4-word verification display and floor-rounded regional progress bar (#483).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSendScreen(
    bridge: TotalDropRustBridge,
    serverUrl: String,
    privacyRelayOnly: Boolean,
    browseRoot: File,
    onBusyChanged: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()

    var stage by remember { mutableStateOf(TvSendStage.Picking) }
    var sendTextMode by remember { mutableStateOf(false) }
    var activeSendIsText by remember { mutableStateOf(false) }
    var textPayload by remember { mutableStateOf("") }
    var strongCode by remember { mutableStateOf(false) }
    val selectedPaths = remember { mutableStateListOf<String>() }

    var activeStopper by remember { mutableStateOf<TvStopperHandle?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var session by remember { mutableStateOf<TvSendSession?>(null) }
    var verificationWords by remember { mutableStateOf<List<String>>(emptyList()) }
    var bytesDone by remember { mutableLongStateOf(0L) }
    var bytesTotal by remember { mutableLongStateOf(0L) }
    var summary by remember { mutableStateOf<TvTransferSummary?>(null) }
    var failure by remember { mutableStateOf<TvTransferError?>(null) }
    var showCancelConfirm by remember { mutableStateOf(false) }

    val keepGoingFocus = remember { FocusRequester() }

    fun isStageBusy(): Boolean = stage == TvSendStage.Preparing ||
        stage == TvSendStage.WaitingForPeer ||
        stage == TvSendStage.Transferring

    val isBusy = isStageBusy()

    LaunchedEffect(isBusy) {
        onBusyChanged(isBusy)
        if (!isBusy) {
            showCancelConfirm = false
        }
    }

    // Keep enabled while the dialog opens so a quick second Back press before the dialog
    // window gains focus dismisses the confirmation instead of finishing the activity.
    BackHandler(enabled = isBusy) {
        when (resolveTvSendBackAction(isBusy = isBusy, showingCancelConfirm = showCancelConfirm)) {
            TvSendBackAction.ShowCancelConfirm -> showCancelConfirm = true
            TvSendBackAction.DismissCancelConfirm -> showCancelConfirm = false
            TvSendBackAction.PassThrough -> Unit
        }
    }

    val availableFiles = remember(browseRoot.absolutePath, stage) {
        browseRoot.listFiles()
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }

    fun stopActiveTransfer() {
        val stopper = activeStopper
        val job = activeJob
        activeStopper = null
        activeJob = null
        stopper?.stop()
        if (job != null && job.isActive) {
            // The running coroutine owns stopper.close() inside its NonCancellable finally
            // block so native calls never observe a prematurely disposed handle.
            job.cancel()
        } else {
            stopper?.close()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onBusyChanged(false)
            stopActiveTransfer()
        }
    }

    fun resetToPicking() {
        stopActiveTransfer()
        session = null
        activeSendIsText = false
        verificationWords = emptyList()
        bytesDone = 0L
        bytesTotal = 0L
        summary = null
        failure = null
        stage = TvSendStage.Picking
    }

    fun beginSend() {
        stopActiveTransfer()
        val isTextSend = sendTextMode
        activeSendIsText = isTextSend
        val stopper = bridge.newStopper()
        activeStopper = stopper
        stage = TvSendStage.Preparing
        val job = scope.launch {
            var registeredSession: TvSendSession? = null
            try {
                val preparedResult = if (isTextSend) {
                    bridge.prepareSendText(
                        server = serverUrl,
                        text = textPayload,
                        strong = strongCode,
                        privacy = privacyRelayOnly,
                        stopper = stopper,
                    )
                } else {
                    bridge.prepareSend(
                        server = serverUrl,
                        paths = selectedPaths.toList(),
                        strong = strongCode,
                        privacy = privacyRelayOnly,
                        stopper = stopper,
                    )
                }

                preparedResult.fold(
                    onSuccess = { prepared ->
                        registeredSession = prepared
                        if (!isActive || activeStopper !== stopper) {
                            return@fold
                        }
                        session = prepared
                        bytesTotal = prepared.totalBytes
                        stage = TvSendStage.WaitingForPeer
                        // Keep registeredSession non-null until finally: disposeSendSession is
                        // idempotent after Rust's take_send consumes the handle, and cleans up
                        // if cancellation skips native entry.
                        bridge.runSend(prepared, stopper).collect { ev ->
                            if (activeStopper !== stopper) return@collect
                            when (ev.kind) {
                                TvEventKind.Waiting -> stage = TvSendStage.WaitingForPeer
                                TvEventKind.Connected -> {
                                    verificationWords = ev.words
                                    stage = TvSendStage.Transferring
                                }
                                TvEventKind.Progress -> {
                                    bytesDone = ev.done
                                    bytesTotal = ev.total
                                    stage = TvSendStage.Transferring
                                }
                                TvEventKind.Finished -> {
                                    val result = ev.summary
                                    if (isTextSend && (result?.filesFailed ?: 0L) > 0L) {
                                        failure = TvTransferError(TvErrorKind.TextDamaged, "")
                                        stage = TvSendStage.Failed
                                    } else {
                                        summary = result
                                        stage = TvSendStage.Done
                                    }
                                }
                                TvEventKind.Failed -> {
                                    failure = ev.error
                                    stage = TvSendStage.Failed
                                }
                            }
                        }
                    },
                    onFailure = { err ->
                        if (isActive && activeStopper === stopper) {
                            failure = (err as? TvTransferError)
                                ?: TvTransferError(TvErrorKind.Other, err.message.orEmpty())
                            stage = TvSendStage.Failed
                        }
                    },
                )
            } finally {
                withContext(NonCancellable) {
                    registeredSession?.let(bridge::disposeSendSession)
                    stopper.close()
                    if (activeStopper === stopper) {
                        activeStopper = null
                    }
                }
            }
        }
        job.invokeOnCompletion {
            stopper.close()
        }
        activeJob = job
    }

    when (stage) {
        TvSendStage.Picking, TvSendStage.Preparing -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(32.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.send_title),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { sendTextMode = !sendTextMode },
                            enabled = stage == TvSendStage.Picking,
                        ) {
                            Text(text = if (sendTextMode) "Mode: Text Note" else "Mode: TV Files")
                        }
                        OutlinedButton(
                            onClick = { strongCode = !strongCode },
                            enabled = stage == TvSendStage.Picking,
                        ) {
                            Text(text = if (strongCode) "Code: 3 Words" else "Code: 2 Words")
                        }
                    }
                }

                if (sendTextMode) {
                    var focused by remember { mutableStateOf(false) }
                    Text(
                        text = "Enter text to share (up to ${formatSiBytes(bridge.maxTextBytes())}, never written to receiver's disk):",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = if (focused) 3.dp else 1.dp,
                                color = if (focused) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                shape = RoundedCornerShape(16.dp),
                            )
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(20.dp)
                            .onFocusChanged { focused = it.isFocused },
                    ) {
                        if (textPayload.isEmpty()) {
                            Text(
                                text = stringResource(R.string.send_text_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = textPayload,
                            onValueChange = { textPayload = it },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Text(
                        text = "Select files in ${bridge.revealControls(browseRoot.absolutePath)}:",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (availableFiles.isEmpty()) {
                        Text(
                            text = "No files in TV Downloads yet. Receive files onto this TV first or switch to Mode: Text Note.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    } else {
                        availableFiles.forEach { file ->
                            val path = file.absolutePath
                            val isSelected = path in selectedPaths
                            OutlinedButton(
                                onClick = {
                                    if (isSelected) selectedPaths.remove(path) else selectedPaths.add(path)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "${if (isSelected) "[✓]" else "[ ]"} ${bridge.revealControls(file.name)} (${formatSiBytes(file.length())})",
                                )
                            }
                        }
                    }
                }

                val canStart = stage == TvSendStage.Picking &&
                    ((sendTextMode && textPayload.isNotBlank()) || (!sendTextMode && selectedPaths.isNotEmpty()))

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(
                        onClick = { if (canStart) beginSend() },
                        enabled = canStart,
                    ) {
                        Text(
                            text = if (stage == TvSendStage.Preparing && sendTextMode) {
                                "Preparing…"
                            } else {
                                stringResource(
                                    if (stage == TvSendStage.Preparing) {
                                        R.string.send_preparing
                                    } else {
                                        R.string.send_create_code
                                    },
                                )
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    if (stage == TvSendStage.Preparing) {
                        OutlinedButton(onClick = ::resetToPicking) {
                            Text(text = stringResource(R.string.cancel))
                        }
                    }
                }
            }
        }

        TvSendStage.WaitingForPeer, TvSendStage.Transferring -> {
            val activeSession = session
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                // Left: Oversized 10-foot 2-word / 3-word code + verification words + progress
                Column(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (stage == TvSendStage.WaitingForPeer) {
                                R.string.send_waiting
                            } else {
                                R.string.send_sending
                            },
                        ),
                        style = MaterialTheme.typography.headlineMedium,
                    )

                    if (activeSession != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(26.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.send_your_code),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = activeSession.segments.joinToString("  –  "),
                                    style = MaterialTheme.typography.displayLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }

                    if (verificationWords.isNotEmpty()) {
                        VerificationWordsBanner(words = verificationWords)
                    }

                    if (stage == TvSendStage.Transferring) {
                        TvTransferProgressBar(done = bytesDone, total = bytesTotal)
                    } else if (activeSession != null) {
                        Text(
                            text = pluralStringResource(
                                R.plurals.items_and_size,
                                tvPluralQuantity(activeSession.items),
                                activeSession.items,
                                formatSiBytes(activeSession.totalBytes),
                            ),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = ::resetToPicking) {
                        Text(text = stringResource(R.string.stop))
                    }
                }

                // Right: High-contrast fragment-isolated QR pairing display (#445, T19)
                Surface(
                    modifier = Modifier
                        .weight(0.38f)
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
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (activeSession != null) {
                            TvQrPairingCard(
                                content = activeSession.pairingUrl,
                                accessibilityLabel = "QR pairing code for transfer ${activeSession.code}",
                                size = 256.dp,
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.send_qr_hint),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.send_code_hint),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        }

        TvSendStage.Done -> {
            val sentCount = summary?.filesOk ?: 1L
            val failedCount = summary?.filesFailed ?: 0L
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (failedCount > 0L) {
                    Text(
                        text = tvSendSomeFailedText(failedCount),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (!activeSendIsText && sentCount > 0L) {
                        Text(
                            text = "${tvSendDoneBodyText(sentCount)} (${formatSiBytes(summary?.bytes ?: bytesTotal)})",
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                } else {
                    val sentText = if (activeSendIsText) {
                        stringResource(R.string.send_text_done)
                    } else {
                        "${tvSendDoneBodyText(sentCount)} (${formatSiBytes(summary?.bytes ?: bytesTotal)})"
                    }
                    Text(
                        text = stringResource(R.string.send_done),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = sentText,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Button(onClick = ::resetToPicking) {
                    Text(text = stringResource(R.string.done))
                }
            }
        }

        TvSendStage.Failed -> {
            val errorKind = failure?.kind ?: TvErrorKind.Other
            val detail = bridge.revealControls(failure?.detail.orEmpty())
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = stringResource(tvErrorMessageRes(errorKind)),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Button(onClick = ::resetToPicking) {
                    Text(text = stringResource(R.string.back))
                }
            }
        }
    }

    if (showCancelConfirm && isBusy) {
        Dialog(
            onDismissRequest = {
                if (resolveTvSendBackAction(
                        isBusy = isBusy,
                        showingCancelConfirm = showCancelConfirm,
                    ) == TvSendBackAction.DismissCancelConfirm
                ) {
                    showCancelConfirm = false
                }
            },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
            ),
        ) {
            LaunchedEffect(Unit) {
                keepGoingFocus.requestFocus()
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { paneTitle = "Stop this transfer?" },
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
                    Text(
                        text = "Stop this transfer?",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "The transfer will be stopped on this device. If the receiver is already connected, it will be notified.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Button(
                            onClick = { showCancelConfirm = false },
                            modifier = Modifier.focusRequester(keepGoingFocus),
                        ) {
                            Text(
                                text = "Keep going",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                showCancelConfirm = false
                                // Read live stage so a late click cannot wipe a settled
                                // Done/Failed screen while still allowing Preparing to cancel.
                                if (isStageBusy()) {
                                    resetToPicking()
                                }
                            },
                        ) {
                            Text(
                                text = "Stop transfer",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal enum class TvSendBackAction {
    PassThrough,
    ShowCancelConfirm,
    DismissCancelConfirm,
}

/**
 * Decides what the Android TV Back button does on the Send screen:
 * - Idle stages pass Back through to the system.
 * - Active send stages ask for confirmation instead of stopping immediately.
 * - A second Back press while confirming dismisses the dialog and keeps sending.
 */
internal fun resolveTvSendBackAction(
    isBusy: Boolean,
    showingCancelConfirm: Boolean,
): TvSendBackAction = when {
    !isBusy -> TvSendBackAction.PassThrough
    showingCancelConfirm -> TvSendBackAction.DismissCancelConfirm
    else -> TvSendBackAction.ShowCancelConfirm
}
