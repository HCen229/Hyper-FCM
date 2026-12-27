package io.github.hcen229.hyperosfcmfix.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.R
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.AppIconCache
import io.github.hcen229.hyperosfcmfix.core.AppPolicy
import io.github.hcen229.hyperosfcmfix.core.GuardConfig
import io.github.hcen229.hyperosfcmfix.core.InstalledFcmApp
import io.github.hcen229.hyperosfcmfix.core.UiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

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
    var showBatchEnableDialog by remember { mutableStateOf(false) }
    var showBatchDisableDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val menuAnchor = rememberGlassPopupAnchor()
    val scrollBehavior = MiuixScrollBehavior()
    val moreIcon = remember { MiuixIcons.Symbol.More.toImageVector() }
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

    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }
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
    val disabledFcmPackages = remember(apps, config?.apps) {
        apps.orEmpty()
            .filter { it.hasFcm && config?.policyFor(it.packageName)?.appEnabled != true }
            .map { it.packageName }
    }
    val enabledPackages = remember(apps, config?.apps) {
        apps.orEmpty()
            .filter { config?.policyFor(it.packageName)?.appEnabled == true }
            .map { it.packageName }
    }

    val canBatchEnable = disabledFcmPackages.isNotEmpty() && !state.busy && !state.connecting && config?.enabled == true
    val canBatchDisable = enabledPackages.isNotEmpty() && !state.busy && !state.connecting && config?.enabled == true

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MiuixTheme.colorScheme.surface,
            topBar = {
                HfcTopAppBar(
                    title = stringResource(R.string.apps_title),
                    scrollBehavior = scrollBehavior,
                    backdrop = contentBackdrop,
                    actions = {
                        GlassIconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.glassPopupAnchor(menuAnchor, cornerRadius = 22.dp),
                        ) {
                            Icon(
                                imageVector = moreIcon,
                                contentDescription = stringResource(R.string.apps_more_actions),
                                modifier = Modifier
                                    .size(24.dp)
                                    .glassPopupAnchorContent(menuAnchor),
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
                            onShowAllChange = controller::setShowAllApps,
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
                                    text = stringResource(R.string.apps_select_prompt),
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
                        onShowAllChange = controller::setShowAllApps,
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

                HfcConfirmDialog(
                    show = showBatchEnableDialog,
                    title = stringResource(R.string.apps_batch_enable_title),
                    message = stringResource(R.string.apps_batch_enable_message, disabledFcmPackages.size),
                    confirmLabel = stringResource(R.string.apps_batch_enable_all),
                    backdrop = pageBackdrop,
                    onDismiss = { showBatchEnableDialog = false },
                    onConfirm = { controller.setAppsBatchEnabled(disabledFcmPackages, true) },
                )

                HfcConfirmDialog(
                    show = showBatchDisableDialog,
                    title = stringResource(R.string.apps_batch_disable_title),
                    message = stringResource(R.string.apps_batch_disable_message, enabledPackages.size),
                    confirmLabel = stringResource(R.string.apps_batch_disable_all),
                    destructive = true,
                    backdrop = pageBackdrop,
                    onDismiss = { showBatchDisableDialog = false },
                    onConfirm = { controller.setAppsBatchEnabled(enabledPackages, false) },
                )
            }
        }

        GlassIconDropdownMenu(
            show = showMoreMenu,
            onDismissRequest = { showMoreMenu = false },
            anchor = menuAnchor,
            anchorContent = {
                Icon(
                    imageVector = moreIcon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            },
            entries = listOf(
                DropdownEntry(
                    items = listOf(
                        DropdownItem(
                            text = stringResource(R.string.apps_menu_rescan),
                            onClick = {
                                showMoreMenu = false
                                controller.loadApps(force = true)
                            },
                        ),
                        DropdownItem(
                            text = stringResource(R.string.apps_menu_enable_all_fcm),
                            enabled = canBatchEnable,
                            onClick = {
                                showMoreMenu = false
                                showBatchEnableDialog = true
                            },
                        ),
                        DropdownItem(
                            text = stringResource(R.string.apps_menu_disable_all),
                            enabled = canBatchDisable,
                            onClick = {
                                showMoreMenu = false
                                showBatchDisableDialog = true
                            },
                        ),
                    ),
                ),
            ),
            backdrop = contentBackdrop,
        )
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
    onShowAllChange: (Boolean) -> Unit,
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
    val toggleEnabled = !state.connecting && config?.enabled == true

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
                label = stringResource(R.string.apps_search_hint),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HfcCardHorizontalPadding)
                    .padding(bottom = 8.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = HfcCardHorizontalPadding)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    label = stringResource(R.string.apps_filter_fcm),
                    selected = !state.showAllApps,
                    onClick = { onShowAllChange(false) },
                )
                FilterChip(
                    label = stringResource(R.string.apps_filter_all),
                    selected = state.showAllApps,
                    onClick = { onShowAllChange(true) },
                )
            }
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
                        text = stringResource(if (state.loadingApps) R.string.apps_scanning else R.string.apps_no_data),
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
                        text = if (query.isBlank()) {
                            stringResource(R.string.apps_empty_fcm)
                        } else {
                            stringResource(R.string.apps_empty_query, query)
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            if (enabled.isNotEmpty()) {
                item(key = "title_enabled") { SmallTitle(stringResource(R.string.apps_group_enabled, enabled.size)) }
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
                    val allLabel = stringResource(
                        if (state.showAllApps) R.string.apps_group_all_only else R.string.apps_group_fcm_only,
                        disabled.size,
                    )
                    SmallTitle(if (enabled.isEmpty()) allLabel else stringResource(R.string.apps_group_disabled, disabled.size))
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
        val tagAurogon = stringResource(R.string.apps_tag_aurogon)
        val tagUnstop = stringResource(R.string.apps_tag_unstop)
        val tagAutostart = stringResource(R.string.apps_tag_autostart)
        val tagBattery = stringResource(R.string.apps_tag_battery)
        val tagSelected = stringResource(R.string.apps_tag_selected)
        val summary = remember(policy, app.packageName, selectedPackage, tagAurogon, tagUnstop, tagAutostart, tagBattery, tagSelected) {
            buildString {
                if (policy.appEnabled) {
                    val tags = buildList {
                        if (policy.aurogonEnabled) add(tagAurogon)
                        if (policy.autoUnstopEnabled) add(tagUnstop)
                        if (policy.autostartManaged) add(tagAutostart)
                        if (policy.dozeManaged) add(tagBattery)
                    }
                    if (tags.isNotEmpty()) {
                        append(tags.joinToString(" · "))
                    } else {
                        append(app.packageName)
                    }
                } else {
                    append(app.packageName)
                }
                if (selectedPackage == app.packageName) append(" · ").append(tagSelected)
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
private fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = if (selected) colors.primary.copy(alpha = 0.14f) else colors.surfaceContainer,
        contentColor = if (selected) colors.primary else colors.onSurfaceVariantSummary,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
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
                    text = stringResource(
                        if (guardEnabled) R.string.apps_detail_enable_hint else R.string.apps_detail_paused_hint,
                    ),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        if (policy.appEnabled) {
            val dozePolicyLabels = listOf(
                stringResource(R.string.doze_unrestricted),
                stringResource(R.string.doze_optimized),
                stringResource(R.string.doze_restricted),
            )
            Spacer(Modifier.height(12.dp))
            SmallTitle(
                text = stringResource(R.string.apps_detail_section_push),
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
                    title = stringResource(R.string.apps_detail_aurogon_title),
                    summary = stringResource(R.string.apps_detail_aurogon_summary),
                    enabled = controlsEnabled,
                )
                SwitchPreference(
                    checked = policy.autoUnstopEnabled,
                    onCheckedChange = { controller.updatePolicy(policy.copy(autoUnstopEnabled = it)) },
                    title = stringResource(R.string.apps_detail_unstop_title),
                    summary = stringResource(R.string.apps_detail_unstop_summary),
                    enabled = controlsEnabled,
                )
                SwitchPreference(
                    checked = policy.autostartManaged,
                    onCheckedChange = { controller.updatePolicy(policy.copy(autostartManaged = it)) },
                    title = stringResource(R.string.apps_detail_autostart_managed_title),
                    summary = stringResource(R.string.apps_detail_autostart_managed_summary),
                    enabled = controlsEnabled,
                )
                SwitchPreference(
                    checked = policy.autostartEnabled,
                    onCheckedChange = { controller.updatePolicy(policy.copy(autostartEnabled = it)) },
                    title = stringResource(R.string.apps_detail_autostart_enabled_title),
                    summary = stringResource(R.string.apps_detail_autostart_enabled_summary),
                    enabled = controlsEnabled && policy.autostartManaged,
                )
            }

            Spacer(Modifier.height(12.dp))
            SmallTitle(
                text = stringResource(R.string.apps_detail_section_battery),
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
                    title = stringResource(R.string.apps_detail_doze_managed_title),
                    summary = stringResource(R.string.apps_detail_doze_managed_summary),
                    enabled = controlsEnabled,
                )
                GlassDropdownPreference(
                    title = stringResource(R.string.apps_detail_doze_policy_title),
                    summary = stringResource(R.string.apps_detail_doze_policy_summary),
                    items = dozePolicyLabels,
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
                summary = stringResource(R.string.apps_detail_footer_note),
                insideMargin = PaddingValues(horizontal = 28.dp, vertical = 4.dp),
            )
        }

        if (app.installed) {
            val context = LocalContext.current
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = cardPadding),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.apps_detail_open_system_info),
                    summary = stringResource(R.string.apps_detail_open_system_info_summary),
                    onClick = {
                        controller.markExternalNavigation()
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", app.packageName, null),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        try {
                            context.startActivity(intent)
                        } catch (_: Exception) {
                        }
                    },
                )
            }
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
