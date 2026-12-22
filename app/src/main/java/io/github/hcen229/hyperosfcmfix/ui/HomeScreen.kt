package io.github.hcen229.hyperosfcmfix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.BackendMode
import io.github.hcen229.hyperosfcmfix.core.UiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Log1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Security1
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val PollOptions = listOf("30 秒", "60 秒", "120 秒")
private val PollValues = listOf(30L, 60L, 120L)
private val EnforcementOptions = listOf("关闭", "每 15 分钟", "每 30 分钟", "每 60 分钟", "每 120 分钟")
private val EnforcementValues = listOf(0L, 15L, 30L, 60L, 120L)

private enum class BannerState { Working, Syncing, Paused, Error }

@Composable
fun HomeScreen(
    state: UiState,
    controller: AppController,
    contentBackdrop: LayerBackdrop?,
    onOpenApps: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val securityIcon = remember { MiuixIcons.Symbol.Security1.toImageVector() }
    val linkIcon = remember { MiuixIcons.Symbol.Link.toImageVector() }
    val timerIcon = remember { MiuixIcons.Symbol.Timer.toImageVector() }
    val appsIcon = remember { MiuixIcons.Symbol.GridView.toImageVector() }
    val playIcon = remember { MiuixIcons.Symbol.Play.toImageVector() }
    val logIcon = remember { MiuixIcons.Symbol.Log1.toImageVector() }

    val status = state.status
    val config = status?.config
    val locked = state.busy || state.connecting

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = "HyperFCM",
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
            if (state.connecting && status == null) {
                item(key = "connecting") {
                    StatusBannerCard(
                        bannerState = BannerState.Syncing,
                        title = "正在连接后端",
                        subtitle = "优先尝试 Root 原生守护，不可用时自动回退到 Shizuku",
                        tag = "连接中",
                    )
                }
            } else if (state.connectionError != null && status == null) {
                item(key = "disconnected") {
                    StatusBannerCard(
                        bannerState = BannerState.Error,
                        title = "未连接后端",
                        subtitle = state.connectionError,
                        tag = "需要授权",
                    )
                    Spacer(Modifier.height(12.dp))
                    ConnectionActionsCard(state = state, controller = controller)
                }
            } else if (status != null && config != null) {
                item(key = "hero") {
                    val bannerState = when {
                        state.connectionError != null -> BannerState.Error
                        !config.enabled -> BannerState.Paused
                        status.busy -> BannerState.Syncing
                        status.lastOk == false -> BannerState.Error
                        else -> BannerState.Working
                    }
                    val bannerTitle = when {
                        state.connectionError != null -> "连接已断开"
                        !config.enabled -> "已暂停"
                        status.busy -> "正在应用策略"
                        status.lastOk == false -> "执行存在异常"
                        else -> "工作中"
                    }
                    val bannerSubtitle = when {
                        state.connectionError != null -> state.connectionError
                        !config.enabled -> "已暂停维护 GMS 与受管应用的 FCM 规则"
                        status.busy -> "正在同步系统白名单、停止标记与自启动状态"
                        status.lastOk == false -> "最近一次执行有失败项，点击查看诊断详情"
                        else -> "已保护 ${config.enabledApps().size} 个应用 · 后端 v${status.version}"
                    }
                    val bannerTag = if (status.backend == "root") "ROOT" else "SHIZUKU"
                    StatusBannerCard(
                        bannerState = bannerState,
                        title = bannerTitle,
                        subtitle = bannerSubtitle,
                        tag = bannerTag,
                        onClick = if (status.lastOk == false || state.connectionError != null) onOpenDiagnostics else null,
                    )
                }

                if (state.connectionError != null) {
                    item(key = "reconnect_bar") {
                        Spacer(Modifier.height(12.dp))
                        ConnectionActionsCard(state = state, controller = controller)
                    }
                }

                item(key = "title_status") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle("运行状态")
                }
                item(key = "overview") {
                    val now = System.currentTimeMillis()
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        StatusInfoRow(
                            icon = linkIcon,
                            title = "GMS 推送服务",
                            summary = "Google Play 服务长连接维护",
                            value = when (status.gmsPresent) {
                                true -> "正常"
                                false -> "未找到"
                                null -> "待检测"
                            },
                            valueColor = when (status.gmsPresent) {
                                true -> MiuixTheme.colorScheme.primary
                                false -> MiuixTheme.colorScheme.error
                                null -> MiuixTheme.colorScheme.onSurfaceVariantActions
                            },
                        )
                        StatusInfoRow(
                            icon = securityIcon,
                            title = "Aurogon 规则",
                            summary = "小米后台广播豁免规则",
                            value = when (status.aurogonEffective) {
                                true -> "已生效"
                                false -> "未生效"
                                null -> "待同步"
                            },
                            valueColor = when (status.aurogonEffective) {
                                true -> MiuixTheme.colorScheme.primary
                                false -> MiuixTheme.colorScheme.error
                                null -> MiuixTheme.colorScheme.onSurfaceVariantActions
                            },
                        )
                        StatusInfoRow(
                            icon = timerIcon,
                            title = "上次执行",
                            summary = if (config.enabled) {
                                "${formatTrigger(status.lastRunTrigger)} · 下次检查 ${countdown(status.nextPollMs, now)}"
                            } else {
                                formatTrigger(status.lastRunTrigger)
                            },
                            value = formatDateTime(status.lastRunMs),
                        )
                    }
                }

                item(key = "title_guard") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle("守护选项")
                }
                item(key = "card_guard") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        SwitchPreference(
                            checked = config.enabled,
                            onCheckedChange = controller::setProtectionEnabled,
                            title = "后台守护",
                            summary = if (config.enabled) {
                                "持续维护 GMS 与受管应用的推送唤醒规则，防止后台被冻结导致收不到消息"
                            } else {
                                "已暂停并清理本应用接管的 Aurogon 规则；打开后恢复保护"
                            },
                            enabled = !locked,
                        )
                        SwitchPreference(
                            checked = config.fcmReconnectEnabled,
                            onCheckedChange = controller::setReconnectEnabled,
                            title = "FCM 断线重连",
                            summary = "轮询检测到 Google Play 服务断开 FCM 长连接时，自动触发重新连接",
                            enabled = !locked && config.enabled,
                        )
                        SwitchPreference(
                            checked = config.nighttimeProtectionEnabled,
                            onCheckedChange = controller::setNighttimeEnabled,
                            title = "HyperOS 4 夜间保护",
                            summary = "实验性功能：临时维护夜间预下载豁免以减少夜间断连，可能增加待机耗电",
                            enabled = !locked && config.enabled,
                        )
                        SwitchPreference(
                            checked = config.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) onRequestNotificationPermission()
                                controller.setNotificationsEnabled(enabled)
                            },
                            title = "保护状态通知",
                            summary = "仅在执行失败、自动恢复或需要重新授权时发送系统通知",
                            enabled = !locked && config.enabled,
                        )
                    }
                }

                item(key = "title_schedule") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle("执行周期")
                }
                item(key = "card_schedule") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        GlassDropdownPreference(
                            title = "状态轮询间隔",
                            summary = "检查 GMS 连接的频率，推荐 30 秒",
                            items = PollOptions,
                            selectedIndex = PollValues.indexOf(config.pollIntervalSecs).coerceAtLeast(0),
                            backdrop = contentBackdrop,
                            enabled = !locked && config.enabled,
                            onSelectedIndexChange = { index ->
                                controller.setPollInterval(PollValues[index])
                            },
                        )
                        GlassDropdownPreference(
                            title = "完整策略执行周期",
                            summary = "定期重新校验规则；关闭后保留 15 分钟恢复",
                            items = EnforcementOptions,
                            selectedIndex = when (config.intervalMinutes) {
                                0L -> 0
                                15L -> 1
                                30L -> 2
                                120L -> 4
                                else -> 3
                            },
                            backdrop = contentBackdrop,
                            enabled = !locked && config.enabled,
                            onSelectedIndexChange = { index ->
                                controller.setEnforcementInterval(EnforcementValues[index])
                            },
                        )
                    }
                }

                item(key = "title_actions") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle("操作")
                }
                item(key = "card_actions") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        ArrowPreference(
                            title = "管理 FCM 应用",
                            summary = "配置应用的推送唤醒规则",
                            startAction = { LeadingIcon(appsIcon, MiuixTheme.colorScheme.onSurface) },
                            onClick = onOpenApps,
                            endActions = {
                                Text(
                                    text = "${config.enabledApps().size} 个已启用",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                        )
                        BasicComponent(
                            title = "立即重新应用",
                            summary = "手动重新同步一次白名单与自启动规则",
                            startAction = {
                                LeadingIcon(
                                    playIcon,
                                    if (!locked && config.enabled) MiuixTheme.colorScheme.onSurface
                                    else MiuixTheme.colorScheme.disabledOnSurface,
                                )
                            },
                            enabled = !locked && config.enabled,
                            onClick = controller::applyNow,
                        )
                        ArrowPreference(
                            title = "诊断与日志",
                            summary = "查看执行报告、后端状态与日志",
                            startAction = { LeadingIcon(logIcon, MiuixTheme.colorScheme.onSurface) },
                            onClick = onOpenDiagnostics,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBannerCard(
    bannerState: BannerState,
    title: String,
    subtitle: String,
    tag: String,
    onClick: (() -> Unit)? = null,
) {
    val dark = isSystemInDarkTheme()
    val (bg, accent) = when (bannerState) {
        BannerState.Working -> if (dark) {
            Color(0xFF173021) to Color(0xFF5AD27E)
        } else {
            Color(0xFFE3F5E8) to Color(0xFF2FA85A)
        }
        BannerState.Syncing -> if (dark) {
            Color(0xFF172740) to Color(0xFF5B9EFF)
        } else {
            Color(0xFFE4EFFF) to Color(0xFF3482FF)
        }
        BannerState.Paused -> if (dark) {
            Color(0xFF272729) to Color(0xFF9E9EA6)
        } else {
            Color(0xFFEDEDEF) to Color(0xFF7B7B84)
        }
        BannerState.Error -> if (dark) {
            Color(0xFF3A1D1F) to Color(0xFFFF6B6B)
        } else {
            Color(0xFFFDEAEA) to Color(0xFFD93F3F)
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HfcCardHorizontalPadding),
        colors = CardDefaults.defaultColors(
            color = bg,
            contentColor = MiuixTheme.colorScheme.onSurface,
        ),
        onClick = onClick,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BannerWatermark(
                state = bannerState,
                tint = accent.copy(alpha = if (dark) 0.34f else 0.50f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(116.dp)
                    .offset(x = 18.dp, y = 22.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 104.dp, top = 18.dp, bottom = 18.dp),
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title2,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = tag,
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            }
        }
    }
}

@Composable
private fun BannerWatermark(
    state: BannerState,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val symbol = when (state) {
        BannerState.Working -> MiuixIcons.Symbol.Ok
        BannerState.Paused -> MiuixIcons.Symbol.Pause
        BannerState.Syncing -> MiuixIcons.Symbol.Refresh
        BannerState.Error -> MiuixIcons.Symbol.Error1
    }
    val painter = rememberSymbolPainter(symbol = symbol, weight = SymbolWeights.Medium)
    val filter = remember(tint) { ColorFilter.tint(tint) }
    val needsRing = state == BannerState.Working || state == BannerState.Paused
    Box(
        modifier = modifier.then(
            if (needsRing) Modifier.border(width = 7.dp, color = tint, shape = CircleShape) else Modifier,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painter,
            contentDescription = null,
            colorFilter = filter,
            modifier = Modifier.size(if (needsRing) 56.dp else 88.dp),
        )
    }
}

@Composable
private fun LeadingIcon(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = tint,
        )
    }
}

@Composable
private fun StatusInfoRow(
    icon: ImageVector,
    title: String,
    summary: String,
    value: String,
    valueColor: Color = MiuixTheme.colorScheme.onSurfaceVariantActions,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = {
            LeadingIcon(icon = icon, tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        },
        endActions = {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body2,
                color = valueColor,
                textAlign = TextAlign.End,
            )
        },
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
    )
}

@Composable
private fun ConnectionActionsCard(
    state: UiState,
    controller: AppController,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HfcCardHorizontalPadding),
        insideMargin = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = controller::reconnect,
                enabled = !state.connecting && !state.busy,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = "重新连接",
                    style = MiuixTheme.textStyles.button,
                    color = if (!state.connecting && !state.busy) {
                        MiuixTheme.colorScheme.onPrimary
                    } else {
                        MiuixTheme.colorScheme.disabledOnPrimaryButton
                    },
                )
            }
            if (state.connectionCode?.startsWith("shizuku") == true || state.mode != BackendMode.ROOT) {
                Button(
                    onClick = controller::requestShizukuPermission,
                    enabled = !state.connecting && !state.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = if (state.shizukuRunning) "授权 Shizuku" else "打开 Shizuku",
                        style = MiuixTheme.textStyles.button,
                    )
                }
            }
        }
    }
}
