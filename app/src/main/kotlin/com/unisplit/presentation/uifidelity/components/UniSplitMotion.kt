@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
    "TooManyFunctions",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.model.FidelityToast
import com.unisplit.presentation.uifidelity.model.FidelityToastType
import com.unisplit.presentation.uifidelity.model.UiOverlayState
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import kotlinx.coroutines.delay

private const val SPRING_PRESS_SCALE = 0.96f
private const val SCREEN_ENTER_MS = 220
private const val SCREEN_EXIT_MS = 180
private const val TOAST_DURATION_MS = 3200L

fun Modifier.warmSpringClickable(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) SPRING_PRESS_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = 0.55f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "warm-spring-scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            role = role,
            onClick = onClick
        )
}

@Composable
fun WarmPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingIcon: ImageVector? = null
) {
    val containerColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .warmSpringClickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingIcon != null) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun WarmOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = LocalUniSplitColors.current.surfaceFlat,
    leadingIcon: ImageVector? = null
) {
    Surface(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .warmSpringClickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun WarmCardContainer(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    shape: Shape = RoundedCornerShape(20.dp),
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, borderColor)
    ) {
        content()
    }
}

@Composable
fun WarmScreenTransition(
    targetRoute: FidelityRoute,
    modifier: Modifier = Modifier,
    content: @Composable (FidelityRoute) -> Unit
) {
    val enterOffsetPx = with(LocalDensity.current) { 6.dp.roundToPx() }
    AnimatedContent(
        targetState = targetRoute,
        modifier = modifier,
        transitionSpec = {
            (
                fadeIn(tween(SCREEN_ENTER_MS)) +
                    slideInVertically(tween(SCREEN_ENTER_MS)) { enterOffsetPx }
                ) togetherWith fadeOut(tween(SCREEN_EXIT_MS))
        },
        label = "warm-screen-transition",
        content = { route -> content(route) }
    )
}

@Composable
fun WarmTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val ext = LocalUniSplitColors.current
    Column(modifier = Modifier.fillMaxWidth().background(ext.surfaceFlat)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .warmSpringClickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = UniSplitIcons.ArrowLeft,
                        contentDescription = stringResource(R.string.ui_common_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun WarmBottomNavBar(activeRoute: FidelityRoute, onSelect: (FidelityRoute) -> Unit) {
    val ext = LocalUniSplitColors.current
    val items = listOf(
        Triple(FidelityRoute.DASHBOARD, UniSplitIcons.Home, R.string.ui_nav_home),
        Triple(FidelityRoute.EXPENSES, UniSplitIcons.Expenses, R.string.ui_nav_expenses),
        Triple(FidelityRoute.DEBTS, UniSplitIcons.Debts, R.string.ui_nav_debts),
        Triple(FidelityRoute.REPORTS, UniSplitIcons.Reports, R.string.ui_nav_reports),
        Triple(FidelityRoute.PROFILE, UniSplitIcons.Profile, R.string.ui_nav_profile)
    )
    Column(
        modifier = Modifier.fillMaxWidth().background(ext.navBg).testTag("fidelity-bottom-nav")
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (route, icon, labelRes) ->
                val selected = route == activeRoute
                val indicatorScale by animateFloatAsState(
                    targetValue = if (selected) 1.06f else 1f,
                    animationSpec = spring(
                        dampingRatio = 0.65f,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "nav-pill-scale"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .warmSpringClickable { onSelect(route) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(28.dp)
                            .graphicsLayer {
                                scaleX = indicatorScale
                                scaleY = indicatorScale
                            }
                            .clip(CircleShape)
                            .background(if (selected) ext.navIndicator else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = stringResource(labelRes),
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun WarmQuickExpenseFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(18.dp))
            .warmSpringClickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primary,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = UniSplitIcons.Plus,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.ui_dash_quick_expense),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

@Composable
fun WarmAvatarCircle(
    initials: String,
    backgroundColor: Color,
    size: Dp = 40.dp,
    textColor: Color = Color.White,
    onClick: (() -> Unit)? = null
) {
    val base = Modifier
        .size(size)
        .clip(CircleShape)
        .background(backgroundColor)
    Box(
        modifier = if (onClick != null) base.warmSpringClickable(onClick = onClick) else base,
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials.ifBlank { "?" },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold,
            color = textColor
        )
    }
}

@Composable
fun WarmSkeletonDashboard(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton-shimmer")
    val translate by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skeleton-translate"
    )
    val baseColor = MaterialTheme.colorScheme.surfaceVariant
    val highlightColor = MaterialTheme.colorScheme.surface
    val brush = Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(translate, 0f),
        end = Offset(translate + 240f, 0f)
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.width(
                        120.dp
                    ).height(14.dp).clip(RoundedCornerShape(8.dp)).background(brush)
                )
                Box(
                    Modifier.width(
                        86.dp
                    ).height(12.dp).clip(RoundedCornerShape(8.dp)).background(brush)
                )
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(brush))
        }
        Box(
            Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(24.dp)).background(brush)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(18.dp)).background(brush))
            Box(Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(18.dp)).background(brush))
        }
        Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(brush))
        Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(brush))
    }
}

@Composable
fun WarmToastBanner(toast: FidelityToast?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val ext = LocalUniSplitColors.current
    var renderedToast by remember { mutableStateOf(toast) }
    if (toast != null) {
        renderedToast = toast
    }
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(TOAST_DURATION_MS)
            onDismiss()
        }
    }
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 2 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 2 },
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        val activeToast = renderedToast ?: return@AnimatedVisibility
        val (bg, fg) = when (activeToast.type) {
            FidelityToastType.SUCCESS -> ext.success to Color.White
            FidelityToastType.ERROR -> MaterialTheme.colorScheme.error to Color.White
            FidelityToastType.WARNING -> ext.warning to Color.White
            FidelityToastType.INFO -> ext.espressoHero to ext.espressoText
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = bg,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = activeToast.message,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = UniSplitIcons.Close,
                    contentDescription = stringResource(R.string.ui_common_close),
                    tint = fg.copy(alpha = 0.85f),
                    modifier = Modifier
                        .size(16.dp)
                        .warmSpringClickable(onClick = onDismiss)
                )
            }
        }
    }
}

@Composable
fun WarmStateOverlay(
    state: UiOverlayState,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier,
    onSecondaryAction: (() -> Unit)? = null
) {
    val ext = LocalUniSplitColors.current
    val spec = when (state) {
        UiOverlayState.EMPTY -> OverlayVisualSpec(
            UniSplitIcons.Inbox,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.ui_state_empty_title,
            R.string.ui_state_empty_body
        )
        UiOverlayState.OFFLINE -> OverlayVisualSpec(
            UniSplitIcons.WifiOff,
            ext.warningBg,
            ext.warning,
            R.string.ui_state_offline_title,
            R.string.ui_state_offline_body
        )
        UiOverlayState.ERROR -> OverlayVisualSpec(
            UniSplitIcons.Alert,
            ext.errorBg,
            MaterialTheme.colorScheme.error,
            R.string.ui_state_error_title,
            R.string.ui_state_error_body
        )
        UiOverlayState.UNAUTHORIZED -> OverlayVisualSpec(
            UniSplitIcons.Lock,
            ext.errorBg,
            MaterialTheme.colorScheme.error,
            R.string.ui_state_unauthorized_title,
            R.string.ui_state_unauthorized_body
        )
        UiOverlayState.SESSION_EXPIRED -> OverlayVisualSpec(
            UniSplitIcons.Clock,
            ext.warningBg,
            ext.warning,
            R.string.ui_state_session_expired_title,
            R.string.ui_state_session_expired_body
        )
        UiOverlayState.FINANCIAL_BLOCKED -> OverlayVisualSpec(
            UniSplitIcons.Ban,
            ext.errorBg,
            MaterialTheme.colorScheme.error,
            R.string.ui_state_financial_blocked_title,
            R.string.ui_state_financial_blocked_body
        )
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(spec.background),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = spec.tint,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(spec.titleRes),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(spec.bodyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        WarmPrimaryButton(
            text = stringResource(R.string.ui_common_retry),
            onClick = onPrimaryAction,
            modifier = Modifier.fillMaxWidth()
        )
        if (onSecondaryAction != null) {
            Spacer(Modifier.height(8.dp))
            WarmOutlinedButton(
                text = stringResource(R.string.ui_common_back),
                onClick = onSecondaryAction,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private data class OverlayVisualSpec(
    val icon: ImageVector,
    val background: Color,
    val tint: Color,
    val titleRes: Int,
    val bodyRes: Int
)
