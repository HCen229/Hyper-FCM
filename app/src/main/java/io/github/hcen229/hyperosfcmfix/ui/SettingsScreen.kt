package io.github.hcen229.hyperosfcmfix.ui

import android.app.LocaleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.R
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.BackendMode
import io.github.hcen229.hyperosfcmfix.core.Changelog
import io.github.hcen229.hyperosfcmfix.core.FeedbackBuilder
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier
import io.github.hcen229.hyperosfcmfix.core.UiState
import io.github.hcen229.hyperosfcmfix.core.UpdateChannel
import io.github.hcen229.hyperosfcmfix.core.UpdateChecker
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SettingsScreen(
    state: UiState,
    controller: AppController,
    contentBackdrop: LayerBackdrop?,
    pageBackdrop: LayerBackdrop?,
    onOpenTheme: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onExportConfig: () -> Unit,
    onImportConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val config = state.status?.config
    val locked = state.busy || state.connecting

    val backendModeLabels = listOf(
        stringResource(R.string.backend_mode_auto),
        stringResource(R.string.backend_mode_root),
        stringResource(R.string.backend_mode_shizuku),
    )
    val updateChannelLabels = listOf(
        stringResource(R.string.channel_off),
        stringResource(R.string.channel_stable),
        stringResource(R.string.channel_prerelease),
    )
    val languageLabels = listOf(
        stringResource(R.string.lang_system),
        stringResource(R.string.lang_zh),
        stringResource(R.string.lang_en),
    )
    val configuration = LocalConfiguration.current
    val localeManager = remember(context) { context.getSystemService(LocaleManager::class.java) }
    fun readLanguageIndex(): Int {
        val locales = localeManager?.applicationLocales
        val first = if (locales != null && !locales.isEmpty) locales[0] else null
        return when (first?.language) {
            "zh" -> 1
            "en" -> 2
            else -> 0
        }
    }
    var currentLanguageIndex by remember { mutableIntStateOf(readLanguageIndex()) }
    LaunchedEffect(configuration) {
        currentLanguageIndex = readLanguageIndex()
    }

    var showDisableDialog by remember { mutableStateOf(false) }
    var showChangelogSheet by remember { mutableStateOf(false) }
    var showFeedbackSheet by remember { mutableStateOf(false) }

    fun openUrl(url: String) {
        controller.markExternalNavigation()
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    val shizukuStatusText = stringResource(
        when {
            !state.shizukuInstalled && !state.shizukuRunning -> R.string.state_not_installed
            !state.shizukuRunning -> R.string.state_not_running
            !state.shizukuPermission -> R.string.state_unauthorized
            else -> R.string.state_authorized
        },
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = stringResource(R.string.settings_title),
                scrollBehavior = scrollBehavior,
                backdrop = contentBackdrop,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (contentBackdrop != null) Modifier.layerBackdrop(contentBackdrop) else Modifier)
                .hfcScrollModifiers(scrollBehavior),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 96.dp,
            ),
            overscrollEffect = null,
        ) {
            item(key = "title_backend") { SmallTitle(stringResource(R.string.settings_section_backend)) }
            item(key = "card_backend") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    GlassDropdownPreference(
                        title = stringResource(R.string.settings_backend_mode_title),
                        summary = stringResource(R.string.settings_backend_mode_summary),
                        items = backendModeLabels,
                        selectedIndex = state.mode.ordinal,
                        backdrop = contentBackdrop,
                        enabled = !locked,
                        onSelectedIndexChange = { index ->
                            controller.selectMode(BackendMode.entries[index])
                        },
                    )
                    BasicComponent(
                        title = stringResource(R.string.settings_root_env_title),
                        summary = stringResource(R.string.settings_root_env_summary),
                        endActions = {
                            Text(
                                text = stringResource(if (state.rootSuAvailable) R.string.state_available else R.string.state_unknown),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        },
                    )
                    if (state.shizukuInstalled) {
                        ArrowPreference(
                            title = stringResource(R.string.settings_shizuku_title),
                            summary = stringResource(R.string.settings_shizuku_summary_installed),
                            onClick = controller::openShizukuManager,
                            endActions = {
                                Text(
                                    text = shizukuStatusText,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                        )
                    } else {
                        BasicComponent(
                            title = stringResource(R.string.settings_shizuku_title),
                            summary = stringResource(
                                if (state.shizukuRunning) {
                                    R.string.settings_shizuku_summary_third_party
                                } else {
                                    R.string.settings_shizuku_summary_missing
                                },
                            ),
                            endActions = {
                                Text(
                                    text = shizukuStatusText,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                        )
                    }
                    if (state.shizukuRunning && !state.shizukuPermission) {
                        BasicComponent(
                            title = stringResource(R.string.settings_grant_shizuku),
                            titleColor = BasicComponentDefaults.titleColor(
                                color = MiuixTheme.colorScheme.primary,
                            ),
                            onClick = controller::requestShizukuPermission,
                        )
                    }
                    BasicComponent(
                        title = stringResource(
                            if (state.activeBackend != null) R.string.action_reconnect else R.string.action_connect_backend,
                        ),
                        titleColor = BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.primary,
                        ),
                        enabled = !locked,
                        onClick = controller::reconnect,
                    )
                }
            }

            item(key = "title_users") {
                Spacer(Modifier.height(12.dp))
                SmallTitle(stringResource(R.string.settings_section_users))
            }
            item(key = "card_users") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    if (state.users.isEmpty()) {
                        BasicComponent(
                            title = stringResource(R.string.settings_users_empty),
                            summary = stringResource(
                                if (state.activeBackend == null) R.string.settings_users_empty_disconnected else R.string.settings_users_empty_refresh,
                            ),
                        )
                    } else {
                        val saved = config?.androidUsers.orEmpty().associate { it.userId to it.enabled }
                        state.users.forEach { user ->
                            val checked = saved[user.userId] ?: user.enabled
                            SwitchPreference(
                                checked = checked,
                                onCheckedChange = { controller.setUserEnabled(user.userId, it) },
                                title = user.name,
                                summary = stringResource(R.string.settings_user_id, user.userId),
                                enabled = !locked && config?.enabled == true,
                            )
                        }
                    }
                    BasicComponent(
                        title = stringResource(R.string.settings_refresh_users),
                        titleColor = BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.primary,
                        ),
                        enabled = state.activeBackend != null && !locked,
                        onClick = controller::refreshUsers,
                    )
                }
            }

            item(key = "title_notifications") {
                Spacer(Modifier.height(12.dp))
                SmallTitle(stringResource(R.string.settings_section_notifications))
            }
            item(key = "card_notifications") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    SwitchPreference(
                        checked = config?.notificationsEnabled == true,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                onRequestNotificationPermission()
                                SystemNotifier.ensureChannel(context)
                            }
                            controller.setNotificationsEnabled(enabled)
                        },
                        title = stringResource(R.string.settings_notify_title),
                        summary = stringResource(R.string.settings_notify_summary),
                        enabled = !locked && config?.enabled == true,
                    )
                    BasicComponent(
                        title = stringResource(R.string.settings_test_notify_title),
                        summary = if (state.status?.notificationDelivery?.startsWith("broadcast_failed") == true) {
                            stringResource(R.string.settings_test_notify_failed)
                        } else {
                            null
                        },
                        onClick = {
                            onRequestNotificationPermission()
                            controller.postTestNotification()
                        },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_system_notify_title),
                        onClick = controller::openNotificationSettings,
                    )
                }
            }

            item(key = "title_appearance") {
                Spacer(Modifier.height(12.dp))
                SmallTitle(stringResource(R.string.settings_section_appearance))
            }
            item(key = "card_appearance") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.settings_theme_title),
                        onClick = onOpenTheme,
                    )
                    GlassDropdownPreference(
                        title = stringResource(R.string.settings_language_title),
                        items = languageLabels,
                        selectedIndex = currentLanguageIndex,
                        backdrop = contentBackdrop,
                        onSelectedIndexChange = { index ->
                            currentLanguageIndex = index
                            val target = when (index) {
                                1 -> LocaleList.forLanguageTags("zh-CN")
                                2 -> LocaleList.forLanguageTags("en")
                                else -> LocaleList.getEmptyLocaleList()
                            }
                            localeManager?.applicationLocales = target
                        },
                    )
                }
            }

            item(key = "title_other") {
                Spacer(Modifier.height(12.dp))
                SmallTitle(stringResource(R.string.settings_section_other))
            }
            item(key = "card_other") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    SwitchPreference(
                        checked = config?.autoProtectNewApps != false,
                        onCheckedChange = controller::setAutoProtectNewApps,
                        title = stringResource(R.string.settings_auto_protect_title),
                        summary = stringResource(R.string.settings_auto_protect_summary),
                        enabled = !locked && config?.enabled == true,
                    )
                    SwitchPreference(
                        checked = state.autoExitInBackground,
                        onCheckedChange = controller::setAutoExitInBackground,
                        title = stringResource(R.string.settings_auto_exit_title),
                        summary = stringResource(R.string.settings_auto_exit_summary),
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_export_config_title),
                        summary = stringResource(R.string.settings_export_config_summary),
                        onClick = onExportConfig,
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_import_config_title),
                        summary = stringResource(R.string.settings_import_config_summary),
                        enabled = !locked && state.activeBackend != null,
                        onClick = onImportConfig,
                    )
                    BasicComponent(
                        title = stringResource(R.string.settings_disable_clean_title),
                        summary = stringResource(R.string.settings_disable_clean_summary),
                        titleColor = BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.error,
                        ),
                        enabled = !locked && config?.enabled == true,
                        onClick = { showDisableDialog = true },
                    )
                }
            }

            item(key = "title_about") {
                Spacer(Modifier.height(12.dp))
                SmallTitle(stringResource(R.string.settings_section_about))
            }
            item(key = "card_about") {
                val info = state.updateInfo
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.settings_version_title),
                        summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        onClick = { showChangelogSheet = true },
                    )
                    GlassDropdownPreference(
                        title = stringResource(R.string.settings_update_channel_title),
                        items = updateChannelLabels,
                        selectedIndex = state.updateChannel.ordinal,
                        backdrop = contentBackdrop,
                        onSelectedIndexChange = { index ->
                            controller.setUpdateChannel(UpdateChannel.entries[index])
                        },
                    )
                    SwitchPreference(
                        checked = state.silentUpdateCheck,
                        onCheckedChange = controller::setSilentUpdateCheck,
                        title = stringResource(R.string.settings_silent_update_title),
                        summary = stringResource(R.string.settings_silent_update_summary),
                        enabled = state.updateChannel != UpdateChannel.OFF,
                    )
                    ArrowPreference(
                        title = stringResource(
                            if (state.updateChecking) R.string.settings_checking_update else R.string.settings_check_update_title,
                        ),
                        summary = when {
                            state.updateChannel == UpdateChannel.OFF -> stringResource(R.string.settings_update_channel_off)
                            info?.newer == true -> controller.formatUpdateMessage(info)
                            else -> null
                        },
                        enabled = !state.updateChecking && state.updateChannel != UpdateChannel.OFF,
                        onClick = {
                            if (info?.newer == true && info.release != null) {
                                controller.openUpdateSheet(info.release)
                            } else {
                                controller.checkForUpdates(silent = false)
                            }
                        },
                        endActions = {
                            if (info?.newer == true && info.release != null) {
                                Text(
                                    text = info.release.tagName,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            }
                        },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_feedback_title),
                        onClick = { showFeedbackSheet = true },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_source_title),
                        summary = stringResource(R.string.settings_source_summary),
                        onClick = { openUrl(UpdateChecker.REPO_URL) },
                    )
                }
            }
        }
    }

    HfcConfirmDialog(
        show = showDisableDialog,
        title = stringResource(R.string.settings_disable_clean_title),
        message = stringResource(R.string.settings_disable_confirm_message),
        confirmLabel = stringResource(R.string.action_disable),
        destructive = true,
        backdrop = pageBackdrop,
        onDismiss = { showDisableDialog = false },
        onConfirm = { controller.setProtectionEnabled(false) },
    )

    GlassBottomSheet(
        show = showChangelogSheet,
        onDismissRequest = { showChangelogSheet = false },
        backdrop = pageBackdrop,
        progressiveBlur = isRuntimeShaderSupported(),
        insideMargin = DpSize(0.dp, 0.dp),
        title = stringResource(R.string.sheet_version_title, BuildConfig.VERSION_NAME),
    ) { sheetPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = sheetPadding.calculateTopPadding(), bottom = 28.dp),
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HfcCardHorizontalPadding),
                insideMargin = PaddingValues(16.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.sheet_version_meta,
                        Changelog.CURRENT_VERSION_TAG,
                        Changelog.CURRENT_RELEASE_DATE,
                    ),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(10.dp))
                SelectionContainer {
                    Text(
                        text = Changelog.currentNotes(context),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceContainer,
                        lineHeight = 21.sp,
                    )
                }
            }
        }
    }

    GlassBottomSheet(
        show = showFeedbackSheet,
        onDismissRequest = { showFeedbackSheet = false },
        backdrop = pageBackdrop,
        progressiveBlur = isRuntimeShaderSupported(),
        insideMargin = DpSize(0.dp, 0.dp),
        title = stringResource(R.string.settings_feedback_title),
    ) { sheetPadding ->
        val envText = remember(state.activeBackend, state.status, state.connectionError, state.mode, configuration) {
            FeedbackBuilder.environmentSummary(context, state)
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        top = sheetPadding.calculateTopPadding(),
                        bottom = 4.dp,
                    ),
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.sheet_feedback_intro),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(10.dp))
                    SelectionContainer {
                        Text(
                            text = envText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MiuixTheme.colorScheme.onSurfaceContainer,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HfcCardHorizontalPadding)
                    .padding(
                        top = 12.dp,
                        bottom = sheetPadding.calculateBottomPadding() + 24.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        val text = FeedbackBuilder.buildDiagnosticClipboardText(context, state)
                        val manager = context.getSystemService(ClipboardManager::class.java)
                        manager.setPrimaryClip(ClipData.newPlainText("HyperFCM Diagnostics", text))
                        controller.messages.tryEmit(context.getString(R.string.diag_copied))
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.sheet_feedback_copy), style = MiuixTheme.textStyles.button)
                }
                Button(
                    onClick = {
                        showFeedbackSheet = false
                        openUrl(FeedbackBuilder.buildIssueUrl(context, state))
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = stringResource(R.string.sheet_feedback_submit),
                        style = MiuixTheme.textStyles.button,
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}
