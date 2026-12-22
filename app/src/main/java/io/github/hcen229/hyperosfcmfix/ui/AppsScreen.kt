package io.github.hcen229.hyperosfcmfix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.AppIconCache
import io.github.hcen229.hyperosfcmfix.core.AppPolicy
import io.github.hcen229.hyperosfcmfix.core.GuardConfig
import io.github.hcen229.hyperosfcmfix.core.InstalledFcmApp
import io.github.hcen229.hyperosfcmfix.core.UiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

private val DozePolicyLabels = listOf("无限制", "优化", "受限")

@Composable
fun AppsScreen(
    state: UiState,
    controller: AppController,
    contentBackdrop: LayerBackdrop?,
    pageBackdrop: LayerBackdrop?,
    isActive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollBehavior = MiuixScrollBehavior()
    val refreshIcon = remember { MiuixIcons.Symbol.Refresh.toImageVector() }
    val apps = state.apps
    val config = state.status?.config

    LaunchedEffect(isActive) {
        if (isActive && state.apps == null && !state.loadingApps) controller.loadApps()
    }
    LaunchedEffect(apps, selectedPackage) {
        if (apps != null && selectedPackage != null && apps.none { it.packageName == selectedPackage }) {
            selectedPackage = null
        }
    }

    val locale = remember { Locale.getDefault() }
    val normalized = query.trim().lowercase(locale)
    val matching = remember(apps, normalized, locale) {
        apps.orEmpty()
            .filter {
                normalized.isEmpty() ||
                    it.label.lowercase(locale).contains(normalized) ||
                    it.packageName.lowercase(Locale.ROOT).contains(normalized)
            }
            .sortedWith(compareBy<InstalledFcmApp> { it.label.lowercase(locale) }.thenBy { it.packageName })
    }
    val selectedApp = remember(apps, selectedPackage) {
        apps?.firstOrNull { it.packageName == selectedPackage }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = "应用",
                scrollBehavior = scrollBehavior,
                backdrop = contentBackdrop,
                actions = {
                    GlassIconButton(onClick = controller::loadApps) {
                        Icon(
                            imageVector = refreshIcon,
                            contentDescription = "重新扫描",
                            modifier = Modifier.size(24.dp),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxWidth >= 760.dp && maxWidth > maxHeight
            val listPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 96.dp,
            )

            if (wide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (contentBackdrop != null) Modifier.layerBackdrop(contentBackdrop) else Modifier),
                ) {
                    AppListColumn(
                        state = state,
                        apps = matching,
                        config = config,
                        query = query,
                        onQueryChange = { query = it },
                        selectedPackage = selectedPackage,
                        onSelect = { selectedPackage = it },
                        onToggle = controller::setAppEnabled,
                        contentPadding = listPadding,
                        scrollBehavior = scrollBehavior,
                        modifier = Modifier
                            .width(360.dp)
                            .fillMaxHeight(),
                    )
                    if (selectedApp != null && config != null) {
                        AppDetailContent(
                            app = selectedApp,
                            policy = config.policyFor(selectedApp.packageName),
                            state = state,
                            controller = controller,
                            dropdownBackdrop = contentBackdrop,
                            inSheet = false,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = innerPadding.calculateTopPadding() + 12.dp, bottom = 104.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "选择应用以配置策略",
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onBackgroundVariant,
                            )
                        }
                    }
                }
            } else {
                AppListColumn(
                    state = state,
                    apps = matching,
                    config = config,
                    query = query,
                    onQueryChange = { query = it },
                    selectedPackage = selectedPackage,
                    onSelect = { selectedPackage = it },
                    onToggle = controller::setAppEnabled,
                    contentPadding = listPadding,
                    scrollBehavior = scrollBehavior,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (contentBackdrop != null) Modifier.layerBackdrop(contentBackdrop) else Modifier),
                )
            }

            val showSheet = !wide && selectedApp != null && config != null
            GlassBottomSheet(
                show = showSheet,
                onDismissRequest = { selectedPackage = null },
                backdrop = pageBackdrop,
                progressiveBlur = isRuntimeShaderSupported(),
                insideMargin = DpSize(0.dp, 0.dp),
                title = selectedApp?.label ?: "",
            ) { sheetPadding ->
                if (selectedApp != null && config != null) {
                    val sheetBackdrop = if (isRuntimeShaderSupported()) rememberLayerBackdrop() else null
                    AppDetailContent(
                        app = selectedApp,
                        policy = config.policyFor(selectedApp.packageName),
                        state = state,
                        controller = controller,
                        dropdownBackdrop = sheetBackdrop,
                        inSheet = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (sheetBackdrop != null) Modifier.layerBackdrop(sheetBackdrop) else Modifier)
                            .verticalScroll(rememberScrollState())
                            .padding(top = sheetPadding.calculateTopPadding(), bottom = 28.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppListColumn(
    state: UiState,
    apps: List<InstalledFcmApp>,
    config: GuardConfig?,
    query: String,
    onQueryChange: (String) -> Unit,
    selectedPackage: String?,
    onSelect: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    contentPadding: PaddingValues,
    scrollBehavior: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    modifier: Modifier = Modifier,
) {
    val enabled = remember(apps, config?.apps) {
        apps.filter { config?.policyFor(it.packageName)?.appEnabled == true }
    }
    val disabled = remember(apps, config?.apps) {
        apps.filter { config?.policyFor(it.packageName)?.appEnabled != true }
    }
    val toggleEnabled = !state.busy && !state.connecting && config?.enabled == true

    LazyColumn(
        modifier = modifier.hfcScrollModifiers(scrollBehavior),
        contentPadding = contentPadding,
        overscrollEffect = null,
    ) {
        item(key = "search") {
            InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = onQueryChange,
                expanded = false,
                onExpandedChange = {},
                label = "搜索应用名或包名",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HfcCardHorizontalPadding)
                    .padding(bottom = 8.dp),
            )
        }

        if (state.apps == null) {
            item(key = "loading") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                    insideMargin = PaddingValues(18.dp),
                ) {
                    Text(
                        text = if (state.loadingApps) "正在扫描 FCM 应用…" else "暂无应用数据",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else if (apps.isEmpty()) {
            item(key = "empty") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                    insideMargin = PaddingValues(18.dp),
                ) {
                    Text(
                        text = if (query.isBlank()) "未发现包含 FCM 接收器的应用" else "未找到匹配“$query”的应用",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            if (enabled.isNotEmpty()) {
                item(key = "title_enabled") { SmallTitle("已启用（${enabled.size}）· 点击行可调整细项") }
                appGroupItems(
                    keyPrefix = "en",
                    apps = enabled,
                    config = config,
                    selectedPackage = selectedPackage,
                    toggleEnabled = toggleEnabled,
                    onSelect = onSelect,
                    onToggle = onToggle,
                )
            }
            if (disabled.isNotEmpty()) {
                item(key = "title_disabled") {
                    if (enabled.isNotEmpty()) Spacer(Modifier.height(12.dp))
                    SmallTitle(if (enabled.isEmpty()) "FCM 应用（${disabled.size}）" else "未启用（${disabled.size}）")
                }
                appGroupItems(
                    keyPrefix = "dis",
                    apps = disabled,
                    config = config,
                    selectedPackage = selectedPackage,
                    toggleEnabled = toggleEnabled,
                    onSelect = onSelect,
                    onToggle = onToggle,
                )
            }
        }
    }
}

private fun LazyListScope.appGroupItems(
    keyPrefix: String,
    apps: List<InstalledFcmApp>,
    config: GuardConfig?,
    selectedPackage: String?,
    toggleEnabled: Boolean,
    onSelect: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    val lastIndex = apps.lastIndex
    itemsIndexed(
        items = apps,
        key = { _, app -> "${keyPrefix}_${app.packageName}" },
        contentType = { _, _ -> "app_row" },
    ) { index, app ->
        val isFirst = index == 0
        val isLast = index == lastIndex
        val shape = remember(isFirst, isLast) {
            val r = CardDefaults.CornerRadius
            RoundedCornerShape(
                topStart = if (isFirst) r else 0.dp,
                topEnd = if (isFirst) r else 0.dp,
                bottomStart = if (isLast) r else 0.dp,
                bottomEnd = if (isLast) r else 0.dp,
            )
        }
        val policy = config?.policyFor(app.packageName) ?: AppPolicy.defaultFor(app.packageName)
        val summary = remember(policy, app.packageName, selectedPackage) {
            buildString {
                if (policy.appEnabled) {
                    val tags = buildList {
                        if (policy.aurogonEnabled) add("Aurogon")
                        if (policy.autoUnstopEnabled) add("解停")
                        if (policy.autostartManaged) add("自启动")
                        if (policy.dozeManaged) add("电池")
                    }
                    if (tags.isNotEmpty()) {
                        append(tags.joinToString(" · "))
                    } else {
                        append(app.packageName)
                    }
                } else {
                    append(app.packageName)
                }
                if (selectedPackage == app.packageName) append(" · 当前")
            }
        }
        CompositionLocalProvider(
            LocalContentColor provides MiuixTheme.colorScheme.onSurfaceContainer,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HfcCardHorizontalPadding)
                    .clip(shape)
                    .background(MiuixTheme.colorScheme.surfaceContainer),
            ) {
                BasicComponent(
                    title = app.label,
                    summary = summary,
                    startAction = { AppIcon(app, 38) },
                    onClick = { onSelect(app.packageName) },
                    endActions = {
                        Switch(
                            checked = policy.appEnabled,
                            onCheckedChange = { checked -> onToggle(app.packageName, checked) },
                            enabled = toggleEnabled,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun AppIcon(app: InstalledFcmApp, size: Int) {
    val context = LocalContext.current
    var icon by remember(app.packageName) { mutableStateOf(AppIconCache.get(app.packageName)) }
    LaunchedEffect(app.packageName, app.installed) {
        if (icon == null && app.installed) {
            icon = AppIconCache.load(context, app.packageName)
        }
    }
    val loaded = icon
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape((size * 0.26f).dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape((size * 0.26f).dp))
                .background(MiuixTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = app.label.take(1).uppercase(),
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AppDetailContent(
    app: InstalledFcmApp,
    policy: AppPolicy,
    state: UiState,
    controller: AppController,
    dropdownBackdrop: LayerBackdrop?,
    inSheet: Boolean,
    modifier: Modifier = Modifier,
) {
    val guardEnabled = state.status?.config?.enabled == true
    val controlsEnabled = !state.busy && !state.connecting && guardEnabled
    val cardPadding = HfcCardHorizontalPadding

    Column(modifier = modifier) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = cardPadding),
            insideMargin = PaddingValues(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIcon(app, 46)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MiuixTheme.textStyles.headline1,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.packageName,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = policy.appEnabled,
                    onCheckedChange = { controller.setAppEnabled(app.packageName, it) },
                    enabled = controlsEnabled,
                )
            }
            if (!policy.appEnabled) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (guardEnabled) {
                        "启用后将自动开启 Aurogon 白名单、自动解除停止与小米自启动管理；电池优化保持默认不接管。"
                    } else {
                        "后台守护已暂停，请先在首页开启“后台守护”。"
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        if (policy.appEnabled) {
            Spacer(Modifier.height(12.dp))
            SmallTitle(
                text = "推送保护",
                insideMargin = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = cardPadding),
            ) {
                SwitchPreference(
                    checked = policy.aurogonEnabled,
                    onCheckedChange = { controller.updatePolicy(policy.copy(aurogonEnabled = it)) },
                    title = "Aurogon 白名单",
                    summary = "将应用加入小米 Aurogon 广播豁免规则，防止后台被冻结后漏收推送",
                    enabled = controlsEnabled,
                )
                SwitchPreference(
                    checked = policy.autoUnstopEnabled,
                    onCheckedChange = { controller.updatePolicy(policy.copy(autoUnstopEnabled = it)) },
                    title = "自动解除停止",
                    summary = "清除应用的 FLAG_STOPPED 标记，避免强行停止后无法被 FCM 唤醒",
                    enabled = controlsEnabled,
                )
                SwitchPreference(
                    checked = policy.autostartManaged,
                    onCheckedChange = { controller.updatePolicy(policy.copy(autostartManaged = it)) },
                    title = "管理自启动",
                    summary = "接管该应用的两个小米自启动权限（AppOp），用于后台拉起进程",
                    enabled = controlsEnabled,
                )
                SwitchPreference(
                    checked = policy.autostartEnabled,
                    onCheckedChange = { controller.updatePolicy(policy.copy(autostartEnabled = it)) },
                    title = "允许自启动",
                    summary = "需开启上方的“管理自启动”后才会生效",
                    enabled = controlsEnabled && policy.autostartManaged,
                )
            }

            Spacer(Modifier.height(12.dp))
            SmallTitle(
                text = "电池优化",
                insideMargin = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = cardPadding),
            ) {
                SwitchPreference(
                    checked = policy.dozeManaged,
                    onCheckedChange = { controller.updatePolicy(policy.copy(dozeManaged = it)) },
                    title = "管理电池优化",
                    summary = "由本应用接管 Android 原生电池策略；关闭接管不会自动还原旧值",
                    enabled = controlsEnabled,
                )
                GlassDropdownPreference(
                    title = "电池策略",
                    summary = "推荐保持“优化”；“无限制”可能增加耗电，“受限”会限制后台活动",
                    items = DozePolicyLabels,
                    selectedIndex = dozeIndex(policy.dozePolicy),
                    backdrop = dropdownBackdrop,
                    enabled = controlsEnabled && policy.dozeManaged,
                    onSelectedIndexChange = { index ->
                        controller.updatePolicy(policy.copy(dozePolicy = dozeWire(index)))
                    },
                )
            }

            Spacer(Modifier.height(10.dp))
            BasicComponent(
                summary = "停用应用时，仅将托管过的电池策略恢复为“优化”，自启动状态保持不变。",
                insideMargin = PaddingValues(horizontal = 28.dp, vertical = 4.dp),
            )
        }
    }
}

private fun dozeIndex(policy: String): Int = when (policy) {
    "unrestricted" -> 0
    "restricted" -> 2
    else -> 1
}

private fun dozeWire(index: Int): String = when (index) {
    0 -> "unrestricted"
    2 -> "restricted"
    else -> "default"
}
