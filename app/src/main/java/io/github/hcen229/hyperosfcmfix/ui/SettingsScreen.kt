package io.github.hcen229.hyperosfcmfix.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hcen229.hyperosfcmfix.BuildConfig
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

private val BackendModeLabels = listOf("自动（Root 优先）", "仅 Root", "仅 Shizuku")
private val UpdateChannelLabels = listOf("关闭", "稳定版", "预发布")

@Composable
fun SettingsScreen(
    state: UiState,
    controller: AppController,
    contentBackdrop: LayerBackdrop?,
    pageBackdrop: LayerBackdrop?,
    onOpenTheme: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val config = state.status?.config
    val locked = state.busy || state.connecting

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

    val shizukuStatusText = when {
        !state.shizukuInstalled -> "未安装"
        !state.shizukuRunning -> "未运行"
        !state.shizukuPermission -> "未授权"
        else -> "已授权"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = "设置",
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
            item(key = "title_backend") { SmallTitle("后端") }
            item(key = "card_backend") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    GlassDropdownPreference(
                        title = "后端模式",
                        summary = "自动优先使用 Root，不可用时回退 Shizuku",
                        items = BackendModeLabels,
                        selectedIndex = state.mode.ordinal,
                        backdrop = contentBackdrop,
                        enabled = !locked,
                        onSelectedIndexChange = { index ->
                            controller.selectMode(BackendMode.entries[index])
                        },
                    )
                    BasicComponent(
                        title = "Root 环境",
                        summary = "首次使用需在 KernelSU / Magisk / APatch 中授予 Root 权限",
                        endActions = {
                            Text(
                                text = if (state.rootSuAvailable) "可用" else "未确认",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        },
                    )
                    if (state.shizukuInstalled) {
                        ArrowPreference(
                            title = "Shizuku",
                            summary = "免 Root 备用方案，点击打开管理器",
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
                            title = "Shizuku",
                            summary = "免 Root 运行备用方案，需先安装 Shizuku",
                            endActions = {
                                Text(
                                    text = shizukuStatusText,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                        )
                    }
                    if (state.shizukuInstalled && state.shizukuRunning && !state.shizukuPermission) {
                        BasicComponent(
                            title = "授予 Shizuku 权限",
                            titleColor = BasicComponentDefaults.titleColor(
                                color = MiuixTheme.colorScheme.primary,
                            ),
                            onClick = controller::requestShizukuPermission,
                        )
                    }
                    BasicComponent(
                        title = if (state.activeBackend != null) "重新连接" else "连接后端",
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
                SmallTitle("Android 用户")
            }
            item(key = "card_users") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    if (state.users.isEmpty()) {
                        BasicComponent(
                            title = "暂无用户数据",
                            summary = if (state.activeBackend == null) "连接后端后读取" else "点击下方刷新",
                        )
                    } else {
                        val saved = config?.androidUsers.orEmpty().associate { it.userId to it.enabled }
                        state.users.forEach { user ->
                            val checked = saved[user.userId] ?: user.enabled
                            SwitchPreference(
                                checked = checked,
                                onCheckedChange = { controller.setUserEnabled(user.userId, it) },
                                title = user.name,
                                summary = "用户 ID ${user.userId}",
                                enabled = !locked && config?.enabled == true,
                            )
                        }
                    }
                    BasicComponent(
                        title = "刷新用户列表",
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
                SmallTitle("通知")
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
                        title = "状态通知",
                        summary = "保护失败、恢复或需重新授权时提醒",
                        enabled = !locked && config?.enabled == true,
                    )
                    BasicComponent(
                        title = "发送测试通知",
                        summary = if (state.status?.notificationDelivery?.startsWith("broadcast_failed") == true) {
                            "上次发送失败，点击重试"
                        } else {
                            null
                        },
                        onClick = {
                            onRequestNotificationPermission()
                            controller.postTestNotification()
                        },
                    )
                    ArrowPreference(
                        title = "系统通知设置",
                        onClick = controller::openNotificationSettings,
                    )
                }
            }

            item(key = "title_appearance") {
                Spacer(Modifier.height(12.dp))
                SmallTitle("外观")
            }
            item(key = "card_appearance") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    ArrowPreference(
                        title = "主题",
                        onClick = onOpenTheme,
                    )
                }
            }

            item(key = "title_other") {
                Spacer(Modifier.height(12.dp))
                SmallTitle("其他")
            }
            item(key = "card_other") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    SwitchPreference(
                        checked = state.autoExitInBackground,
                        onCheckedChange = controller::setAutoExitInBackground,
                        title = "退后台自动释放进程",
                        summary = "切到后台时自动结束前端进程以清空内存，不影响后台守护",
                    )
                    BasicComponent(
                        title = "停用并清理策略",
                        summary = "暂停守护，移除受管 Aurogon 规则，并将托管电池策略恢复为“优化”",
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
                SmallTitle("关于")
            }
            item(key = "card_about") {
                val info = state.updateInfo
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    BasicComponent(
                        title = "版本",
                        summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        onClick = { showChangelogSheet = true },
                    )
                    GlassDropdownPreference(
                        title = "更新通道",
                        items = UpdateChannelLabels,
                        selectedIndex = state.updateChannel.ordinal,
                        backdrop = contentBackdrop,
                        onSelectedIndexChange = { index ->
                            controller.setUpdateChannel(UpdateChannel.entries[index])
                        },
                    )
                    SwitchPreference(
                        checked = state.silentUpdateCheck,
                        onCheckedChange = controller::setSilentUpdateCheck,
                        title = "静默检查更新",
                        summary = "启动时自动检查更新，有新版本时弹出提醒",
                        enabled = state.updateChannel != UpdateChannel.OFF,
                    )
                    ArrowPreference(
                        title = if (state.updateChecking) "正在检查更新…" else "检查更新",
                        summary = when {
                            state.updateChannel == UpdateChannel.OFF -> "更新通道已关闭"
                            info?.newer == true -> info.message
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
                        title = "问题反馈",
                        onClick = { showFeedbackSheet = true },
                    )
                    ArrowPreference(
                        title = "源代码",
                        summary = "如果 HyperFCM 帮到了你，请在 GitHub 点个 Star，这对我们意义重大",
                        onClick = { openUrl(UpdateChecker.REPO_URL) },
                    )
                }
            }
        }
    }

    HfcConfirmDialog(
        show = showDisableDialog,
        title = "停用并清理策略",
        message = "后台守护将暂停，受管应用将从保护集合中移除，电池策略恢复为“优化”。自启动状态保持不变。",
        confirmLabel = "停用",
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
        title = "版本 ${BuildConfig.VERSION_NAME}",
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
                    text = "${Changelog.CURRENT_VERSION_TAG} · ${Changelog.CURRENT_RELEASE_DATE} · 许可 GPL 3.0",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(10.dp))
                SelectionContainer {
                    Text(
                        text = Changelog.currentNotes,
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
        title = "问题反馈",
    ) { sheetPadding ->
        val envText = remember(state.activeBackend, state.status, state.connectionError, state.mode) {
            FeedbackBuilder.environmentSummary(state)
        }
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
                    text = "提交 Issue 时会自动附带以下脱敏环境信息（不含账号与设备标识）：",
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
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HfcCardHorizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        val text = FeedbackBuilder.buildDiagnosticClipboardText(state)
                        val manager = context.getSystemService(ClipboardManager::class.java)
                        manager.setPrimaryClip(ClipData.newPlainText("HyperFCM 诊断信息", text))
                        controller.messages.tryEmit("已复制诊断信息")
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("复制诊断日志", style = MiuixTheme.textStyles.button)
                }
                Button(
                    onClick = {
                        showFeedbackSheet = false
                        openUrl(FeedbackBuilder.buildIssueUrl(state))
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = "提交 Issue",
                        style = MiuixTheme.textStyles.button,
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}
