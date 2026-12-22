package io.github.hcen229.hyperosfcmfix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.ThemeMode
import io.github.hcen229.hyperosfcmfix.core.UiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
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
    val themeController = remember(colorSchemeMode, effectiveDark) {
        ThemeController(
            colorSchemeMode = colorSchemeMode,
            isDark = effectiveDark,
        )
    }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(controller) {
        launch {
            controller.messages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
        launch {
            while (isActive) {
                delay(2500)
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
        )
    }
}

@Composable
private fun HfcContent(
    state: UiState,
    controller: AppController,
    snackbarHostState: SnackbarHostState,
    onRequestNotificationPermission: () -> Unit,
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
    val homeBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
    val appsBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
    val diagBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
    val settingsBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
    val themeBackdrop = if (blurSupported) rememberLayerBackdrop(backgroundColor = surfaceColor) else null
    val activeBackdrop = when (tab) {
        TAB_HOME -> homeBackdrop
        TAB_APPS -> appsBackdrop
        TAB_DIAGNOSTICS -> diagBackdrop
        else -> settingsBackdrop
    }

    val homeIcon = remember { MiuixIcons.Symbol.HomeButton.toImageVector() }
    val appsIcon = remember { MiuixIcons.Symbol.GridView.toImageVector() }
    val diagnosticsIcon = remember { MiuixIcons.Symbol.Log1.toImageVector() }
    val settingsIcon = remember { MiuixIcons.Symbol.Settings.toImageVector() }
    val tabs = remember(homeIcon, appsIcon, diagnosticsIcon, settingsIcon) {
        listOf(
            GlassNavigationItem(homeIcon, "首页"),
            GlassNavigationItem(appsIcon, "应用"),
            GlassNavigationItem(diagnosticsIcon, "诊断"),
            GlassNavigationItem(settingsIcon, "设置"),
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
                    beyondViewportPageCount = TAB_COUNT - 1,
                    userScrollEnabled = false,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (page) {
                        TAB_HOME -> HomeScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = homeBackdrop,
                            onOpenApps = onOpenApps,
                            onOpenDiagnostics = onOpenDiagnostics,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                        )
                        TAB_APPS -> AppsScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = appsBackdrop,
                            pageBackdrop = pageBackdrop,
                        )
                        TAB_DIAGNOSTICS -> DiagnosticsScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = diagBackdrop,
                        )
                        else -> SettingsScreen(
                            state = state,
                            controller = controller,
                            contentBackdrop = settingsBackdrop,
                            pageBackdrop = pageBackdrop,
                            onOpenTheme = onOpenTheme,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                        )
                    }
                }

                GlassNavigationBar(
                    items = tabs,
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    backdrop = activeBackdrop,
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
        }
    }
}
