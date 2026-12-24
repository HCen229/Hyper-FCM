package io.github.hcen229.hyperosfcmfix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hcen229.hyperosfcmfix.R
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

enum class PillTone { Active, Paused, Error, Info }

val HfcCardHorizontalPadding: Dp = 12.dp

@Composable
fun HfcTopAppBar(
    title: String,
    scrollBehavior: ScrollBehavior,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val surface = MiuixTheme.colorScheme.surface
    val bandBrush = remember(surface) { GlassTopAppBarDefaults.bandBrush(surface) }
    GlassTopAppBar(
        title = title,
        largeTitle = title,
        subtitle = subtitle,
        modifier = modifier,
        expandable = true,
        progressiveBlur = backdrop != null && isRuntimeShaderSupported(),
        backdrop = backdrop,
        scrollBehavior = scrollBehavior,
        bandBrush = bandBrush,
        bandOverhang = GlassTopAppBarDefaults.BandOverhang,
        navigationIcon = navigationIcon,
        actions = actions,
        bottomContent = bottomContent,
    )
}

@Composable
fun Modifier.hfcScrollModifiers(scrollBehavior: ScrollBehavior): Modifier {
    val state = scrollBehavior.state
    val onOffsetChanged: (Float) -> Unit = remember(state) {
        { state.overscrollOffset = it }
    }
    return this
        .scrollEndHaptic()
        .overScrollVertical(onOffsetChanged = onOffsetChanged)
        .nestedScroll(scrollBehavior.nestedScrollConnection)
}

@Composable
fun StatusBadge(
    text: String,
    tone: PillTone,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val (container, content, dot) = when (tone) {
        PillTone.Active -> Triple(colors.primary.copy(alpha = 0.14f), colors.primary, colors.primary)
        PillTone.Paused -> Triple(colors.onSurfaceVariantSummary.copy(alpha = 0.14f), colors.onSurfaceVariantSummary, colors.onSurfaceVariantSummary)
        PillTone.Error -> Triple(colors.error.copy(alpha = 0.14f), colors.error, colors.error)
        PillTone.Info -> Triple(colors.surfaceContainerHigh, colors.onSurfaceContainerHigh, colors.primary)
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = container,
        contentColor = content,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Text(
                text = text,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
fun HfcConfirmDialog(
    show: Boolean,
    title: String,
    message: String,
    confirmLabel: String,
    backdrop: Backdrop?,
    destructive: Boolean = false,
    dismissLabel: String = stringResource(R.string.action_cancel),
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassDialog(
        show = show,
        onDismissRequest = onDismiss,
        backdrop = backdrop,
        title = title,
        summary = message,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassDialogButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            ) {
                Text(dismissLabel, style = MiuixTheme.textStyles.button)
            }
            GlassDialogButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                modifier = Modifier.weight(1f),
                role = if (destructive) GlassDialogButtonRole.Destructive else GlassDialogButtonRole.Primary,
            ) {
                Text(confirmLabel, style = MiuixTheme.textStyles.button)
            }
        }
    }
}

@Composable
fun HfcInfoDialog(
    show: Boolean,
    title: String,
    message: String,
    backdrop: Backdrop?,
    buttonLabel: String = stringResource(R.string.action_ok),
    onDismiss: () -> Unit,
) {
    GlassDialog(
        show = show,
        onDismissRequest = onDismiss,
        backdrop = backdrop,
        title = title,
        summary = message,
    ) {
        GlassDialogButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            role = GlassDialogButtonRole.Primary,
        ) {
            Text(buttonLabel, style = MiuixTheme.textStyles.button)
        }
    }
}
