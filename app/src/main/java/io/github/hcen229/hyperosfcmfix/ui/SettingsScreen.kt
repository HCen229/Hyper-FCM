package io.github.hcen229.hyperosfcmfix.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.BackendMode
import io.github.hcen229.hyperosfcmfix.core.SystemNotifier
import io.github.hcen229.hyperosfcmfix.core.UiState
import io.github.hcen229.hyperosfcmfix.core.UpdateChannel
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
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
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
    var showAboutDialog by remember { mutableStateOf(false) }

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

            item(key = "title_update") {
                Spacer(Modifier.height(12.dp))
                SmallTitle("更新")
            }
            item(key = "card_update") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    GlassDropdownPreference(
                        title = "更新通道",
                        summary = "通过 GitHub Releases 检查新版本，不上传设备标识",
                        items = UpdateChannelLabels,
                        selectedIndex = state.updateChannel.ordinal,
                        backdrop = contentBackdrop,
                        onSelectedIndexChange = { index ->
                            controller.setUpdateChannel(UpdateChannel.entries[index])
                        },
                    )
                    BasicComponent(
                        title = "当前版本",
                        endActions = {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        },
                    )
                    val info = state.updateInfo
                    BasicComponent(
                        title = if (state.updateChecking) "正在检查更新…" else "检查更新",
                        summary = info?.let {
                            buildString {
                                append(it.message)
                                it.release?.takeIf { _ -> it.newer }?.let { release ->
                                    if (release.publishedAt.isNotBlank()) {
                                        append(" · ").append(release.publishedAt.take(10))
                                    }
                                }
                            }
                        },
                        titleColor = BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.primary,
                        ),
                        enabled = !state.updateChecking && state.updateChannel != UpdateChannel.OFF,
                        onClick = { controller.checkForUpdates(silent = false) },
                    )
                }
            }

            val release = state.updateInfo?.release
            if (release != null && state.updateInfo.newer) {
                item(key = "update_actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                val target = release.apkAsset?.downloadUrl?.takeIf { it.isNotBlank() } ?: release.htmlUrl
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                } catch (_: Exception) {
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(
                                text = if (release.apkAsset != null) "下载 APK" else "打开下载页",
                                style = MiuixTheme.textStyles.button,
                                color = MiuixTheme.colorScheme.onPrimary,
                            )
                        }
                        Button(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
                                } catch (_: Exception) {
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("查看 Release", style = MiuixTheme.textStyles.button)
                        }
                    }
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
                    ArrowPreference(
                        title = "关于",
                        summary = "HCen229/Hyper-FCM",
                        onClick = { showAboutDialog = true },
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

    HfcInfoDialog(
        show = showAboutDialog,
        title = "HyperFCM",
        message = "版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n\n" +
            "基于 Rust 核心与 Miuix 构建。\n" +
            "github.com/HCen229/Hyper-FCM\n" +
            "许可：GPL 3.0",
        backdrop = pageBackdrop,
        onDismiss = { showAboutDialog = false },
    )
}
