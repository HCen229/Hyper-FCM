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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hcen229.hyperosfcmfix.R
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
    isActive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val copyIcon = remember { MiuixIcons.Symbol.Copy.toImageVector() }
    val refreshIcon = remember { MiuixIcons.Symbol.Refresh.toImageVector() }
    val expandIcon = remember { MiuixIcons.Symbol.ExpandMore1.toImageVector() }
    val status = state.status
    var reportExpanded by rememberSaveable { mutableStateOf(status?.lastOk == false) }
    var logsExpanded by rememberSaveable { mutableStateOf(false) }
    val reportArrowRotation by animateFloatAsState(
        targetValue = if (reportExpanded) 180f else 0f,
        label = "reportArrowRotation",
    )
    val arrowRotation by animateFloatAsState(
        targetValue = if (logsExpanded) 180f else 0f,
        label = "logsArrowRotation",
    )
    LaunchedEffect(isActive) {
        if (isActive && state.activeBackend != null) {
            controller.refreshLogs()
        }
    }
    LaunchedEffect(status?.lastOk) {
        if (status?.lastOk == false) {
            reportExpanded = true
        }
    }
    val logText = remember(status, state.logs) {
        buildString {
            if (status != null) {
                appendLine("Backend: ${status.backend} v${status.version} protocol=${status.protocol}")
                appendLine("Generation: ${status.generation} uptime=${status.uptimeSeconds}s")
                appendLine("Last run: ${formatDateTime(context, status.lastRunMs)} trigger=${status.lastRunTrigger} ok=${status.lastOk}")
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
                title = stringResource(R.string.diag_title),
                scrollBehavior = scrollBehavior,
                backdrop = contentBackdrop,
                actions = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassIconButton(
                            onClick = {
                                if (logText.isNotBlank()) {
                                    val manager = context.getSystemService(ClipboardManager::class.java)
                                    manager.setPrimaryClip(ClipData.newPlainText("HyperFCM Diagnostics", logText.takeLast(180_000)))
                                    controller.messages.tryEmit(context.getString(R.string.diag_copied))
                                }
                            },
                        ) {
                            Icon(
                                imageVector = copyIcon,
                                contentDescription = stringResource(R.string.diag_copy_logs),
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
                                contentDescription = stringResource(R.string.action_refresh),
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
                            text = state.connectionError ?: stringResource(
                                if (state.connecting) R.string.diag_connecting else R.string.diag_not_connected,
                            ),
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                item(key = "title_status") { SmallTitle(stringResource(R.string.diag_section_status)) }
                item(key = "card_status") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.diag_last_run),
                            endActions = {
                                StatusBadge(
                                    text = stringResource(
                                        when (status.lastOk) {
                                            true -> R.string.diag_last_ok_true
                                            false -> R.string.diag_last_ok_false
                                            null -> R.string.diag_last_ok_null
                                        },
                                    ),
                                    tone = when (status.lastOk) {
                                        true -> PillTone.Active
                                        false -> PillTone.Error
                                        null -> PillTone.Info
                                    },
                                )
                            },
                        )
                        DiagRow(stringResource(R.string.diag_row_backend), "${backendLabel(context, state.activeBackend)} · v${status.version}")
                        DiagRow(stringResource(R.string.diag_row_protocol), "v${status.protocol} / #${status.generation}")
                        DiagRow(stringResource(R.string.diag_row_uptime), formatDuration(context, status.uptimeSeconds))
                        DiagRow(stringResource(R.string.diag_row_record), "${formatDateTime(context, status.lastRunMs)} · ${formatTrigger(context, status.lastRunTrigger)}")
                        DiagRow(stringResource(R.string.diag_row_gms_aurogon), "${triState(context, status.gmsPresent)} / ${triState(context, status.aurogonEffective)}")
                        DiagRow(
                            stringResource(R.string.diag_row_fcm_socket),
                            when (status.fcmConnected) {
                                true -> stringResource(R.string.state_fcm_connected)
                                false -> stringResource(R.string.state_fcm_disconnected)
                                null -> stringResource(R.string.state_unknown)
                            },
                        )
                        DiagRow(stringResource(R.string.diag_row_nighttime), triState(context, status.nighttimePresent))
                        DiagRow(
                            stringResource(R.string.diag_row_next),
                            "${countdown(context, status.nextPollMs, System.currentTimeMillis())} / ${countdown(context, status.nextRecoveryMs, System.currentTimeMillis())}",
                        )
                        DiagRow(stringResource(R.string.diag_row_notify), formatNotificationDelivery(context, status.notificationDelivery))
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
                    SmallTitle(stringResource(R.string.diag_section_report))
                }
                item(key = "card_report") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.diag_report_title),
                            summary = stringResource(
                                when {
                                    status.lastOk == false && reportExpanded -> R.string.diag_report_summary_fail_collapse
                                    status.lastOk == false -> R.string.diag_report_summary_fail_expand
                                    reportExpanded -> R.string.diag_report_summary_ok_collapse
                                    else -> R.string.diag_report_summary_ok_expand
                                },
                            ),
                            onClick = { reportExpanded = !reportExpanded },
                            endActions = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = stringResource(if (reportExpanded) R.string.action_collapse else R.string.action_expand),
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                    Icon(
                                        imageVector = expandIcon,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .graphicsLayer { rotationZ = reportArrowRotation },
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = reportExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = status.lastReport,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "title_logs") {
                Spacer(Modifier.height(12.dp))
                SmallTitle(stringResource(R.string.diag_section_logs))
            }
            item(key = "card_logs") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.diag_logs_title),
                        summary = if (state.logs.isEmpty()) {
                            stringResource(if (state.logsLoading) R.string.diag_logs_loading else R.string.diag_logs_empty)
                        } else {
                            stringResource(
                                if (logsExpanded) R.string.diag_logs_count_collapse else R.string.diag_logs_count_expand,
                                state.logs.size,
                            )
                        },
                        onClick = { logsExpanded = !logsExpanded },
                        endActions = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(if (logsExpanded) R.string.action_collapse else R.string.action_expand),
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
                                    text = stringResource(if (state.logsLoading) R.string.diag_logs_loading else R.string.diag_logs_empty),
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

private fun triState(context: android.content.Context, value: Boolean?): String = when (value) {
    true -> context.getString(R.string.state_normal)
    false -> context.getString(R.string.state_no)
    null -> context.getString(R.string.state_unknown)
}
