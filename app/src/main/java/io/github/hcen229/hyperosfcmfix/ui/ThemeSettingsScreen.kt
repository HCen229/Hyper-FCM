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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.R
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
    val themeModeLabels = listOf(
        stringResource(R.string.theme_system),
        stringResource(R.string.theme_light),
        stringResource(R.string.theme_dark),
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            HfcTopAppBar(
                title = stringResource(R.string.settings_theme_title),
                scrollBehavior = scrollBehavior,
                backdrop = contentBackdrop,
                navigationIcon = {
                    GlassIconButton(onClick = onBack) {
                        Icon(
                            imageVector = backIcon,
                            contentDescription = stringResource(R.string.action_back),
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
            item(key = "title_appearance") { SmallTitle(stringResource(R.string.settings_section_appearance)) }
            item(key = "card_appearance") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HfcCardHorizontalPadding),
                ) {
                    GlassDropdownPreference(
                        title = stringResource(R.string.theme_color_mode_title),
                        items = themeModeLabels,
                        selectedIndex = state.themeMode.ordinal,
                        backdrop = contentBackdrop,
                        onSelectedIndexChange = { index ->
                            controller.setThemeMode(ThemeMode.entries[index])
                        },
                    )
                    SwitchPreference(
                        checked = state.monetEnabled,
                        onCheckedChange = controller::setMonetEnabled,
                        title = stringResource(R.string.theme_monet_title),
                    )
                    BasicComponent(
                        title = stringResource(R.string.theme_palette_title),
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
