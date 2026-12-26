package io.github.hcen229.hyperosfcmfix.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.hcen229.hyperosfcmfix.R
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.GithubRelease
import io.github.hcen229.hyperosfcmfix.core.ThemeMode
import io.github.hcen229.hyperosfcmfix.core.UiState
import io.github.hcen229.hyperosfcmfix.core.UpdateChecker
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.HomeButton
import top.yukonga.miuix.kmp.icon.symbol.Log1
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

private const val TAB_HOME = 0
private const val TAB_APPS = 1
private const val TAB_DIAGNOSTICS = 2
private const val TAB_SETTINGS = 3
private const val TAB_COUNT = 4

@Composable
fun HfcApp(
    controller: AppController,
    onRequestNotificationPermission: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onExportConfig: () -> Unit,
    onImportConfig: () -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val colorSchemeMode = remember(state.monetEnabled, state.themeMode) {
        when {
            state.monetEnabled -> when (state.themeMode) {
                ThemeMode.SYSTEM -> ColorSchemeMode.MonetSystem
                ThemeMode.LIGHT -> ColorSchemeMode.MonetLight
                ThemeMode.DARK -> ColorSchemeMode.MonetDark
            }
            else -> when (state.themeMode) {
                ThemeMode.SYSTEM -> ColorSchemeMode.System
                ThemeMode.LIGHT -> ColorSchemeMode.Light
                ThemeMode.DARK -> ColorSchemeMode.Dark
            }
        }
    }
    val effectiveDark = when (state.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    LaunchedEffect(effectiveDark, view) {
        val activity = view.context.findActivity() ?: return@LaunchedEffect
        val transparent = android.graphics.Color.TRANSPARENT
        activity.enableEdgeToEdge(
            statusBarStyle = if (effectiveDark) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, transparent)
            },
            navigationBarStyle = if (effectiveDark) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, transparent)
            },
        )
        activity.window.isStatusBarContrastEnforced = false
        activity.window.isNavigationBarContrastEnforced = false
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        activity.window.insetsController?.setSystemBarsAppearance(
            if (effectiveDark) 0 else mask,
            mask,
        )
    }
    val themeController = remember(colorSchemeMode, effectiveDark) {
        ThemeController(
            colorSchemeMode = colorSchemeMode,
            isDark = effectiveDark,
        )
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(controller) {
        controller.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(controller, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                delay(4_000)
                controller.refreshStatus()
            }
        }
    }
    MiuixTheme(controller = themeController) {
        HfcContent(
            state = state,
            controller = controller,
            snackbarHostState = snackbarHostState,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onExportConfig = onExportConfig,
            onImportConfig = onImportConfig,
        )
    }
}

@Composable
private fun HfcContent(
    state: UiState,
    controller: AppController,
    snackbarHostState: SnackbarHostState,
    onRequestNotificationPermission: () -> Unit,
    onExportConfig: () -> Unit,
    onImportConfig: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(TAB_HOME) }
    var showThemePage by rememberSaveable { mutableStateOf(false) }
    val pagerState = rememberPagerState(initialPage = tab, pageCount = { TAB_COUNT })
    LaunchedEffect(tab) {
        if (pagerState.currentPage != tab) {
            pagerState.scrollToPage(tab)
        }
    }

    val blurSupported = remember { isRuntimeShaderSupported() }
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
    val tabBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null

    val homeIcon = remember { MiuixIcons.Symbol.HomeButton.toImageVector() }
    val appsIcon = remember { MiuixIcons.Symbol.GridView.toImageVector() }
    val diagnosticsIcon = remember { MiuixIcons.Symbol.Log1.toImageVector() }
    val settingsIcon = remember { MiuixIcons.Symbol.Settings.toImageVector() }
    val homeLabel = stringResource(R.string.tab_home)
    val appsLabel = stringResource(R.string.tab_apps)
    val diagLabel = stringResource(R.string.tab_diagnostics)
    val settingsLabel = stringResource(R.string.tab_settings)
    val tabs = remember(homeIcon, appsIcon, diagnosticsIcon, settingsIcon, homeLabel, appsLabel, diagLabel, settingsLabel) {
        listOf(
            GlassNavigationItem(homeIcon, homeLabel),
            GlassNavigationItem(appsIcon, appsLabel),
            GlassNavigationItem(diagnosticsIcon, diagLabel),
            GlassNavigationItem(settingsIcon, settingsLabel),
        )
    }

    val onOpenApps = remember { { tab = TAB_APPS } }
    val onOpenDiagnostics = remember { { tab = TAB_DIAGNOSTICS } }
    val onOpenTheme = remember { { showThemePage = true } }
    val onCloseTheme = remember { { showThemePage = false } }

    BackHandler(enabled = showThemePage || tab != TAB_HOME) {
        if (showThemePage) {
            showThemePage = false
        } else {
            tab = TAB_HOME
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = surfaceColor,
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier),
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    userScrollEnabled = false,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val currentBackdrop = if (page == pagerState.currentPage) tabBackdrop else null
                    when (page) {
                        TAB_HOME -> HomeScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = currentBackdrop,
                            onOpenApps = onOpenApps,
                            onOpenDiagnostics = onOpenDiagnostics,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                        )
                        TAB_APPS -> AppsScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = currentBackdrop,
                            pageBackdrop = pageBackdrop,
                            isActive = tab == TAB_APPS,
                        )
                        TAB_DIAGNOSTICS -> DiagnosticsScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = currentBackdrop,
                            isActive = tab == TAB_DIAGNOSTICS,
                        )
                        else -> SettingsScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = currentBackdrop,
                            pageBackdrop = pageBackdrop,
                            onOpenTheme = onOpenTheme,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                            onExportConfig = onExportConfig,
                            onImportConfig = onImportConfig,
                        )
                    }
                }

                GlassNavigationBar(
                    items = tabs,
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    backdrop = tabBackdrop,
                    visible = !showThemePage,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 420.dp),
                )
            }

            AnimatedVisibility(
                visible = showThemePage,
                enter = slideInHorizontally(initialOffsetX = { it / 3 }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it / 3 }) + fadeOut(),
            ) {
                val themeBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
                ThemeSettingsScreen(
                    state = state,
                    controller = controller,
                    contentBackdrop = themeBackdrop,
                    onBack = onCloseTheme,
                )
            }

            SnackbarHost(
                state = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = if (showThemePage) 20.dp else 78.dp)
                    .widthIn(max = 480.dp),
            )

            UpdateAvailableBottomSheet(
                release = state.pendingUpdateRelease,
                backdrop = pageBackdrop,
                onDismiss = controller::dismissUpdateSheet,
                onIgnore = { tag -> controller.ignoreUpdateVersion(tag) },
                onExternalOpen = controller::markExternalNavigation,
            )
        }
    }
}

@Composable
private fun UpdateAvailableBottomSheet(
    release: GithubRelease?,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    onIgnore: (String) -> Unit,
    onExternalOpen: () -> Unit,
) {
    val context = LocalContext.current
    val emptyNotes = stringResource(R.string.sheet_update_empty_notes)
    val notes = remember(release?.body, emptyNotes) {
        UpdateChecker.formatReleaseNotes(release?.body.orEmpty())
            .ifBlank { emptyNotes }
    }
    GlassBottomSheet(
        show = release != null,
        onDismissRequest = onDismiss,
        backdrop = backdrop,
        progressiveBlur = isRuntimeShaderSupported(),
        insideMargin = DpSize(0.dp, 0.dp),
        title = stringResource(R.string.sheet_update_title, release?.tagName.orEmpty()),
    ) { sheetPadding ->
        if (release != null) {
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
                        val publishedLabel = if (release.publishedAt.isNotBlank()) {
                            stringResource(R.string.sheet_update_published, release.publishedAt.take(10))
                        } else {
                            ""
                        }
                        val meta = buildList {
                            if (release.name.isNotBlank() && release.name != release.tagName) {
                                add(release.name)
                            }
                            if (publishedLabel.isNotBlank()) {
                                add(publishedLabel)
                            }
                        }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        SelectionContainer {
                            Text(
                                text = notes,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceContainer,
                                lineHeight = 21.sp,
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
                        onClick = { onIgnore(release.tagName) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_ignore_version), style = MiuixTheme.textStyles.button)
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onExternalOpen()
                            val target = release.apkAsset?.downloadUrl?.takeIf { it.isNotBlank() }
                                ?: release.htmlUrl
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                            } catch (_: Exception) {
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = stringResource(R.string.action_update),
                            style = MiuixTheme.textStyles.button,
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

