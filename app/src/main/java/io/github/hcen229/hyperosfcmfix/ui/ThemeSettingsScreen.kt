package io.github.hcen229.hyperosfcmfix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.core.AppController
import io.github.hcen229.hyperosfcmfix.core.ThemeMode
import io.github.hcen229.hyperosfcmfix.core.UiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ThemeModeLabels = listOf("跟随系统", "浅色", "深色")

@Composable
fun ThemeSettingsScreen(
    state: UiState,
    controller: AppController,
    contentBackdrop: LayerBackdrop?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backIcon = remember { MiuixIcons.Symbol.ChevronBackward.toImageVector() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = "主题",
                scrollBehavior = scrollBehavior,
                backdrop = contentBackdrop,
                navigationIcon = {
                    GlassIconButton(onClick = onBack) {
                        Icon(
                            imageVector = backIcon,
                            contentDescription = "返回",
                            modifier = Modifier.size(24.dp),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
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
                bottom = innerPadding.calculateBottomPadding() + 36.dp,
            ),
            overscrollEffect = null,
        ) {
            item(key = "title_appearance") { SmallTitle("外观") }
            item(key = "card_appearance") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    GlassDropdownPreference(
                        title = "颜色模式",
                        items = ThemeModeLabels,
                        selectedIndex = state.themeMode.ordinal,
                        backdrop = contentBackdrop,
                        onSelectedIndexChange = { index ->
                            controller.setThemeMode(ThemeMode.entries[index])
                        },
                    )
                    SwitchPreference(
                        checked = state.monetEnabled,
                        onCheckedChange = controller::setMonetEnabled,
                        title = "莫奈取色",
                    )
                    BasicComponent(
                        title = "当前配色",
                        endActions = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ColorDot(MiuixTheme.colorScheme.primary)
                                ColorDot(MiuixTheme.colorScheme.primaryContainer)
                                ColorDot(MiuixTheme.colorScheme.secondaryContainer)
                                ColorDot(MiuixTheme.colorScheme.tertiaryContainer)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorDot(color: Color) {
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(color),
    )
}
