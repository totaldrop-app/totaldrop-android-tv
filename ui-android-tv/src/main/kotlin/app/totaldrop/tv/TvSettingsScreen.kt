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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text

/**
 * 10-foot Android TV Settings & About screen:
 * - Persists privacy relay-only mode (with warning confirmation dialog before enabling),
 *   appearance mode, and validated custom `wss://` rendezvous server URL via [TvSettingsStore].
 * - Displays `settingsWordsEnglish`, optional `draftTranslation` notice, app version,
 *   and GPL-3.0-or-later About copy.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSettingsScreen(
    bridge: TotalDropRustBridge,
    defaultServer: String,
    currentServer: String,
    privacyRelayOnly: Boolean,
    themeModeName: String,
    appVersion: String,
    activeLocaleTag: String,
    onPrivacyRelayOnlyChanged: (Boolean) -> Unit,
    onThemeModeChanged: (String) -> Unit,
    onServerUrlChanged: (String) -> Unit,
    onClose: () -> Unit,
) {
    var serverDraft by remember(currentServer) { mutableStateOf(currentServer) }
    var serverError by remember { mutableStateOf(false) }
    var savedNotice by remember { mutableStateOf(false) }
    var confirmPrivacyEnable by remember { mutableStateOf(false) }
    var serverFocused by remember { mutableStateOf(false) }

    val cancelPrivacyFocus = remember { FocusRequester() }
    val showDraftBanner = remember(activeLocaleTag) {
        bridge.hasDraftTranslation(activeLocaleTag)
    }

    BackHandler(enabled = true) {
        if (confirmPrivacyEnable) {
            confirmPrivacyEnable = false
        } else {
            onClose()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                    text = stringResource(R.string.settings),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                )
                OutlinedButton(onClick = onClose) {
                    Text(text = stringResource(R.string.back))
                }
            }

            if (showDraftBanner) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.draft_translation),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            // Appearance selector
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.tv_theme_label),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val options = listOf(
                        TvSettingsStore.THEME_DARK to R.string.tv_theme_dark,
                        TvSettingsStore.THEME_LIGHT to R.string.tv_theme_light,
                        TvSettingsStore.THEME_SYSTEM to R.string.tv_theme_auto,
                    )
                    options.forEach { (key, labelRes) ->
                        if (themeModeName == key) {
                            Button(onClick = { onThemeModeChanged(key) }) {
                                Text(text = stringResource(labelRes))
                            }
                        } else {
                            OutlinedButton(onClick = { onThemeModeChanged(key) }) {
                                Text(text = stringResource(labelRes))
                            }
                        }
                    }
                }
            }

            // Privacy mode (relay-only) with warning dialog before enabling
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.settings_privacy),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.settings_privacy_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val statusLabel = stringResource(
                        if (privacyRelayOnly) R.string.tv_settings_on else R.string.tv_settings_off,
                    )
                    val toggleText = "${stringResource(R.string.privacy_mode)}: $statusLabel"
                    if (privacyRelayOnly) {
                        Button(onClick = { onPrivacyRelayOnlyChanged(false) }) {
                            Text(text = toggleText)
                        }
                    } else {
                        OutlinedButton(onClick = { confirmPrivacyEnable = true }) {
                            Text(text = toggleText)
                        }
                    }
                }
            }

            // Custom rendezvous server (strictly wss://)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.settings_server),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.settings_server_help),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(
                            width = if (serverFocused) 3.dp else 1.dp,
                            color = if (serverFocused) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shape = RoundedCornerShape(16.dp),
                        )
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .onFocusChanged { serverFocused = it.isFocused },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        BasicTextField(
                            value = serverDraft,
                            onValueChange = {
                                serverDraft = it
                                serverError = false
                                savedNotice = false
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (serverError) {
                    Text(
                        text = stringResource(R.string.settings_server_invalid),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (savedNotice) {
                    Text(
                        text = stringResource(R.string.tv_settings_saved),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(
                        onClick = {
                            val trimmed = serverDraft.trim()
                            val resolved = if (trimmed.isEmpty()) {
                                defaultServer
                            } else {
                                TvSettingsStore.validateRendezvousServerUrl(trimmed)
                            }
                            if (resolved == null) {
                                serverError = true
                                savedNotice = false
                            } else {
                                serverDraft = resolved
                                serverError = false
                                savedNotice = true
                                onServerUrlChanged(resolved)
                            }
                        },
                    ) {
                        Text(text = stringResource(R.string.settings_save))
                    }
                    OutlinedButton(
                        onClick = {
                            serverDraft = defaultServer
                            serverError = false
                            savedNotice = true
                            onServerUrlChanged(defaultServer)
                        },
                    ) {
                        Text(text = stringResource(R.string.settings_server_reset))
                    }
                }
            }

            // About & English verification words note
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.settings_about),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.settings_words_english),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.settings_about_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.settings_version, isolateLtrCode(appVersion)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (confirmPrivacyEnable) {
            LaunchedEffect(Unit) {
                cancelPrivacyFocus.requestFocus()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .padding(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.tv_settings_privacy_enable_title),
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Assertive
                            },
                        )
                        Text(
                            text = stringResource(R.string.tv_settings_privacy_enable_body),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            OutlinedButton(
                                onClick = { confirmPrivacyEnable = false },
                                modifier = Modifier.focusRequester(cancelPrivacyFocus),
                            ) {
                                Text(text = stringResource(R.string.cancel))
                            }
                            Button(
                                onClick = {
                                    confirmPrivacyEnable = false
                                    onPrivacyRelayOnlyChanged(true)
                                },
                            ) {
                                Text(text = stringResource(R.string.tv_settings_privacy_enable_confirm))
                            }
                        }
                    }
                }
            }
        }
    }
}
