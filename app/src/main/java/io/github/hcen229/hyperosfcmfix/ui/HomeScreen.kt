package io.github.hcen229.hyperosfcmfix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.R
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
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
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

private val PollValues = listOf(10L, 15L, 30L, 60L, 120L)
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
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val securityIcon = remember { MiuixIcons.Symbol.Security1.toImageVector() }
    val linkIcon = remember { MiuixIcons.Symbol.Link.toImageVector() }
    val timerIcon = remember { MiuixIcons.Symbol.Timer.toImageVector() }
    val appsIcon = remember { MiuixIcons.Symbol.GridView.toImageVector() }
    val playIcon = remember { MiuixIcons.Symbol.Play.toImageVector() }
    val refreshIcon = remember { MiuixIcons.Symbol.Refresh.toImageVector() }
    val logIcon = remember { MiuixIcons.Symbol.Log1.toImageVector() }
    val chevronForwardIcon = remember { MiuixIcons.Symbol.ChevronForward.toImageVector() }
    val pollOptions = listOf(
        stringResource(R.string.home_poll_10s),
        stringResource(R.string.home_poll_15s),
        stringResource(R.string.home_poll_30s),
        stringResource(R.string.home_poll_60s),
        stringResource(R.string.home_poll_120s),
    )
    val enforcementOptions = listOf(
        stringResource(R.string.home_enforcement_off),
        stringResource(R.string.home_enforcement_15m),
        stringResource(R.string.home_enforcement_30m),
        stringResource(R.string.home_enforcement_60m),
        stringResource(R.string.home_enforcement_120m),
    )

    val status = state.status
    val config = status?.config
    val locked = state.busy || state.connecting
    val availableUpdate = state.updateInfo
        ?.takeIf { it.newer && it.release != null && it.release.tagName != state.ignoredUpdateTag }
        ?.release

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = stringResource(R.string.app_name),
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
            if (availableUpdate != null) {
                item(key = "update_banner") {
                    UpdateBannerCard(
                        tagName = availableUpdate.tagName,
                        chevronIcon = chevronForwardIcon,
                        onClick = { controller.openUpdateSheet(availableUpdate) },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
            if (state.connecting && status == null) {
                item(key = "connecting") {
                    StatusBannerCard(
                        bannerState = BannerState.Syncing,
                        title = stringResource(R.string.home_banner_connecting_title),
                        subtitle = stringResource(R.string.home_banner_connecting_sub),
                        tag = stringResource(R.string.home_banner_connecting_tag),
                    )
                }
            } else if (state.connectionError != null && status == null) {
                item(key = "disconnected") {
                    StatusBannerCard(
                        bannerState = BannerState.Error,
                        title = stringResource(R.string.home_banner_disconnected_title),
                        subtitle = state.connectionError,
                        tag = stringResource(R.string.home_banner_disconnected_tag),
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
                        state.connectionError != null -> stringResource(R.string.home_banner_lost_title)
                        !config.enabled -> stringResource(R.string.home_banner_paused_title)
                        status.busy -> stringResource(R.string.home_banner_busy_title)
                        status.lastOk == false -> stringResource(R.string.home_banner_error_title)
                        else -> stringResource(R.string.home_banner_working_title)
                    }
                    val bannerSubtitle = when {
                        state.connectionError != null -> state.connectionError
                        !config.enabled -> stringResource(R.string.home_banner_paused_sub)
                        status.busy -> stringResource(R.string.home_banner_busy_sub)
                        status.lastOk == false -> stringResource(R.string.home_banner_error_sub)
                        else -> stringResource(R.string.home_banner_working_sub, config.enabledApps().size, status.version)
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
                    SmallTitle(stringResource(R.string.home_section_status))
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
                            title = stringResource(R.string.home_gms_title),
                            summary = stringResource(R.string.home_gms_summary),
                            value = when {
                                status.gmsPresent == false -> stringResource(R.string.state_not_found)
                                status.fcmConnected == true -> stringResource(R.string.state_fcm_connected)
                                status.fcmConnected == false -> stringResource(R.string.state_fcm_disconnected)
                                status.gmsPresent == true -> stringResource(R.string.state_normal)
                                else -> stringResource(R.string.state_pending_check)
                            },
                            valueColor = when {
                                status.gmsPresent == false -> MiuixTheme.colorScheme.error
                                status.fcmConnected == true -> MiuixTheme.colorScheme.primary
                                status.fcmConnected == false -> MiuixTheme.colorScheme.error
                                status.gmsPresent == true -> MiuixTheme.colorScheme.primary
                                else -> MiuixTheme.colorScheme.onSurfaceVariantActions
                            },
                        )
                        StatusInfoRow(
                            icon = securityIcon,
                            title = stringResource(R.string.home_aurogon_title),
                            summary = stringResource(R.string.home_aurogon_summary),
                            value = when (status.aurogonEffective) {
                                true -> stringResource(R.string.state_effective)
                                false -> stringResource(R.string.state_ineffective)
                                null -> stringResource(R.string.state_pending_sync)
                            },
                            valueColor = when (status.aurogonEffective) {
                                true -> MiuixTheme.colorScheme.primary
                                false -> MiuixTheme.colorScheme.error
                                null -> MiuixTheme.colorScheme.onSurfaceVariantActions
                            },
                        )
                        val triggerText = formatTrigger(context, status.lastRunTrigger)
                        StatusInfoRow(
                            icon = timerIcon,
                            title = stringResource(R.string.home_last_run_title),
                            summary = if (config.enabled) {
                                stringResource(R.string.home_last_run_next, triggerText, countdown(context, status.nextPollMs, now))
                            } else {
                                triggerText
                            },
                            value = formatDateTime(context, status.lastRunMs),
                        )
                    }
                }

                item(key = "title_guard") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle(stringResource(R.string.home_section_guard))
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
                            title = stringResource(R.string.home_guard_title),
                            summary = stringResource(
                                if (config.enabled) R.string.home_guard_summary_on else R.string.home_guard_summary_off,
                            ),
                            enabled = !locked,
                        )
                        SwitchPreference(
                            checked = config.fcmReconnectEnabled,
                            onCheckedChange = controller::setReconnectEnabled,
                            title = stringResource(R.string.home_reconnect_title),
                            summary = stringResource(R.string.home_reconnect_summary),
                            enabled = !locked && config.enabled,
                        )
                        SwitchPreference(
                            checked = config.nighttimeProtectionEnabled,
                            onCheckedChange = controller::setNighttimeEnabled,
                            title = stringResource(R.string.home_nighttime_title),
                            summary = stringResource(R.string.home_nighttime_summary),
                            enabled = !locked && config.enabled,
                        )
                        SwitchPreference(
                            checked = config.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) onRequestNotificationPermission()
                                controller.setNotificationsEnabled(enabled)
                            },
                            title = stringResource(R.string.home_notify_title),
                            summary = stringResource(R.string.home_notify_summary),
                            enabled = !locked && config.enabled,
                        )
                    }
                }

                item(key = "title_schedule") {
                    Spacer(Modifier.height(12.dp))
                    SmallTitle(stringResource(R.string.home_section_schedule))
                }
                item(key = "card_schedule") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        GlassDropdownPreference(
                            title = stringResource(R.string.home_poll_title),
                            summary = stringResource(R.string.home_poll_summary),
                            items = pollOptions,
                            selectedIndex = PollValues.indexOf(config.pollIntervalSecs).coerceAtLeast(0),
                            backdrop = contentBackdrop,
                            enabled = !locked && config.enabled,
                            onSelectedIndexChange = { index ->
                                controller.setPollInterval(PollValues[index])
                            },
                        )
                        GlassDropdownPreference(
                            title = stringResource(R.string.home_enforcement_title),
                            summary = stringResource(R.string.home_enforcement_summary),
                            items = enforcementOptions,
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
                    SmallTitle(stringResource(R.string.home_section_actions))
                }
                item(key = "card_actions") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HfcCardHorizontalPadding),
                    ) {
                        ArrowPreference(
                            title = stringResource(R.string.home_manage_apps_title),
                            summary = stringResource(R.string.home_manage_apps_summary),
                            startAction = { LeadingIcon(appsIcon, MiuixTheme.colorScheme.onSurface) },
                            onClick = onOpenApps,
                            endActions = {
                                Text(
                                    text = stringResource(R.string.home_manage_apps_count, config.enabledApps().size),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                        )
                        BasicComponent(
                            title = stringResource(R.string.home_reconnect_fcm_title),
                            summary = stringResource(R.string.home_reconnect_fcm_summary),
                            startAction = {
                                LeadingIcon(
                                    refreshIcon,
                                    if (!locked) MiuixTheme.colorScheme.onSurface
                                    else MiuixTheme.colorScheme.disabledOnSurface,
                                )
                            },
                            enabled = !locked,
                            onClick = controller::reconnectFcmNow,
                        )
                        BasicComponent(
                            title = stringResource(R.string.home_apply_now_title),
                            summary = stringResource(R.string.home_apply_now_summary),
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
                            title = stringResource(R.string.home_diagnostics_title),
                            summary = stringResource(R.string.home_diagnostics_summary),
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
private fun UpdateBannerCard(
    tagName: String,
    chevronIcon: ImageVector,
    onClick: () -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val bg = if (dark) Color(0xFF173021) else Color(0xFFE3F5E8)
    val accent = if (dark) Color(0xFF5AD27E) else Color(0xFF2FA85A)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HfcCardHorizontalPadding),
        colors = CardDefaults.defaultColors(
            color = bg,
            contentColor = accent,
        ),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(accent, CircleShape),
            )
            Text(
                text = stringResource(R.string.home_update_banner, tagName),
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Medium,
                color = accent,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = chevronIcon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accent.copy(alpha = 0.85f),
            )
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
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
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
                    text = stringResource(R.string.action_reconnect),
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
                        text = stringResource(if (state.shizukuRunning) R.string.home_grant_shizuku else R.string.home_open_shizuku),
                        style = MiuixTheme.textStyles.button,
                    )
                }
            }
        }
    }
}
