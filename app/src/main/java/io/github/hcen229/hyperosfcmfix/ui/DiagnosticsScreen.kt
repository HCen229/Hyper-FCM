package io.github.hcen229.hyperosfcmfix.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.UiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DiagnosticsScreen(
    state: UiState,
    controller: AppController,
    contentBackdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val copyIcon = remember { MiuixIcons.Symbol.Copy.toImageVector() }
    val refreshIcon = remember { MiuixIcons.Symbol.Refresh.toImageVector() }
    val expandIcon = remember { MiuixIcons.Symbol.ExpandMore1.toImageVector() }
    var logsExpanded by rememberSaveable { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (logsExpanded) 180f else 0f,
        label = "logsArrowRotation",
    )
    val status = state.status
    val logText = remember(status, state.logs) {
        buildString {
            if (status != null) {
                appendLine("Backend: ${status.backend} v${status.version} protocol=${status.protocol}")
                appendLine("Generation: ${status.generation} uptime=${status.uptimeSeconds}s")
                appendLine("Last run: ${formatDateTime(status.lastRunMs)} trigger=${status.lastRunTrigger} ok=${status.lastOk}")
                appendLine("GMS=${status.gmsPresent} Aurogon=${status.aurogonEffective} Nighttime=${status.nighttimePresent}")
                appendLine(status.lastReport)
                appendLine("--- logs ---")
            }
            state.logs.forEach { entry ->
                appendLine("${formatClock(entry.tsMs)} ${entry.level}/${entry.tag}: ${entry.message}")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = "诊断",
                scrollBehavior = scrollBehavior,
                backdrop = contentBackdrop,
                actions = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassIconButton(
                            onClick = {
                                if (logText.isNotBlank()) {
                                    val manager = context.getSystemService(ClipboardManager::class.java)
                                    manager.setPrimaryClip(ClipData.newPlainText("HyperOS FCM Fix 诊断", logText.takeLast(180_000)))
                                    controller.messages.tryEmit("已复制诊断信息")
                                }
                            },
                        ) {
                            Icon(
                                imageVector = copyIcon,
                                contentDescription = "复制日志",
                                modifier = Modifier.size(22.dp),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        GlassIconButton(
                            onClick = {
                                controller.refreshStatus()
                                controller.refreshLogs()
                            },
                        ) {
                            Icon(
                                imageVector = refreshIcon,
                                contentDescription = "刷新",
                                modifier = Modifier.size(24.dp),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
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
            if (status == null) {
                item(key = "empty_status") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                        insideMargin = PaddingValues(18.dp),
                    ) {
                        Text(
                            text = state.connectionError ?: if (state.connecting) "正在连接后端…" else "后端未连接",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                item(key = "title_status") { SmallTitle("运行状态") }
                item(key = "card_status") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        BasicComponent(
                            title = "最近执行",
                            endActions = {
                                StatusBadge(
                                    text = when (status.lastOk) {
                                        true -> "正常"
                                        false -> "有失败"
                                        null -> "待执行"
                                    },
                                    tone = when (status.lastOk) {
                                        true -> PillTone.Active
                                        false -> PillTone.Error
                                        null -> PillTone.Info
                                    },
                                )
                            },
                        )
                        DiagRow("后端", "${backendLabel(state.activeBackend)} · v${status.version}")
                        DiagRow("协议 / 代次", "v${status.protocol} / #${status.generation}")
                        DiagRow("运行时长", formatDuration(status.uptimeSeconds))
                        DiagRow("执行记录", "${formatDateTime(status.lastRunMs)} · ${formatTrigger(status.lastRunTrigger)}")
                        DiagRow("GMS / Aurogon", "${triState(status.gmsPresent)} / ${triState(status.aurogonEffective)}")
                        DiagRow("夜间豁免", triState(status.nighttimePresent))
                        DiagRow("下次轮询 / 恢复", "${countdown(status.nextPollMs, System.currentTimeMillis())} / ${countdown(status.nextRecoveryMs, System.currentTimeMillis())}")
                        DiagRow("通知通道", formatNotificationDelivery(status.notificationDelivery))
                        if (status.lastError != null) {
                            Text(
                                text = status.lastError,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }

            if (status?.lastReport?.isNotBlank() == true) {
                item(key = "title_report") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle("最近报告")
                }
                item(key = "card_report") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = status.lastReport,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MiuixTheme.colorScheme.onSurfaceContainer,
                            )
                        }
                    }
                }
            }

            item(key = "title_logs") {
                Spacer(Modifier.height(12.dp))
                SmallTitle("日志")
            }
            item(key = "card_logs") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    BasicComponent(
                        title = "运行日志",
                        summary = if (state.logs.isEmpty()) {
                            if (state.logsLoading) "读取中…" else "暂无日志"
                        } else {
                            "共 ${state.logs.size} 条，点击${if (logsExpanded) "收起" else "展开"}"
                        },
                        onClick = { logsExpanded = !logsExpanded },
                        endActions = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (logsExpanded) "收起" else "展开",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                                Icon(
                                    imageVector = expandIcon,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer { rotationZ = arrowRotation },
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        },
                    )
                    AnimatedVisibility(
                        visible = logsExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        ) {
                            if (state.logs.isEmpty()) {
                                Text(
                                    text = if (state.logsLoading) "读取中…" else "暂无日志",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            } else {
                                SelectionContainer {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        state.logs.asReversed().take(240).forEach { entry ->
                                            Column {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text(
                                                        text = formatClock(entry.tsMs),
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.sp,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    )
                                                    Text(
                                                        text = "${entry.level}/${entry.tag}",
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = when (entry.level) {
                                                            "E" -> MiuixTheme.colorScheme.error
                                                            "W" -> MiuixTheme.colorScheme.primary
                                                            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                        },
                                                    )
                                                }
                                                Text(
                                                    text = entry.message,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 12.sp,
                                                    lineHeight = 17.sp,
                                                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    BasicComponent(
        title = label,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        endActions = {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                textAlign = TextAlign.End,
            )
        },
    )
}

private fun triState(value: Boolean?): String = when (value) {
    true -> "正常"
    false -> "否"
    null -> "未确认"
}
