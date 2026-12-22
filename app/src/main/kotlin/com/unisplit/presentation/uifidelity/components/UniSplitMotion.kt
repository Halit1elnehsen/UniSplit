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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.unisplit.R
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.model.FidelityToast
import com.unisplit.presentation.uifidelity.model.FidelityToastType
import com.unisplit.presentation.uifidelity.model.UiOverlayState
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import kotlinx.coroutines.delay

private val WarmEaseOutCubic = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private const val SCREEN_ENTER_MS = 220
private const val SCREEN_EXIT_MS = 180
private const val TOAST_DURATION_MS = 3200L

fun Modifier.warmSpringClickable(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) FidelityMotionMath.SPRING_PRESS_SCALE else 1f,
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
    trailingIcon: ImageVector? = null,
    containerColorOverride: Color? = null,
    contentColorOverride: Color? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val arrowShift by animateDpAsState(
        targetValue = if (pressed && enabled) FidelityMotionMath.ARROW_SHIFT_DP.dp else 0.dp,
        animationSpec = tween(
            durationMillis = FidelityMotionMath.ARROW_SHIFT_DURATION_MS,
            easing = WarmEaseOutCubic
        ),
        label = "warm-button-arrow-shift"
    )
    val arrowShiftPx = with(LocalDensity.current) { arrowShift.toPx() } *
        FidelityMotionMath.arrowShiftDirectionSign(isRtl)
    val containerColor = if (enabled) {
        containerColorOverride ?: MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (enabled) {
        contentColorOverride ?: MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val ext = LocalUniSplitColors.current
    val shape = RoundedCornerShape(if (ext.isDark) 14.dp else 18.dp)
    Surface(
        modifier = modifier
            .height(if (ext.isDark) 48.dp else 50.dp)
            .clip(shape)
            .warmSpringClickable(
                enabled = enabled,
                interactionSource = interaction,
                onClick = onClick
            ),
        shape = shape,
        color = containerColor,
        shadowElevation = if (enabled && !ext.isDark) 2.dp else 0.dp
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
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { translationX = arrowShiftPx }
                        .testTag("warm-button-trailing-arrow")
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
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val arrowShift by animateDpAsState(
        targetValue = if (pressed && enabled) FidelityMotionMath.ARROW_SHIFT_DP.dp else 0.dp,
        animationSpec = tween(
            durationMillis = FidelityMotionMath.ARROW_SHIFT_DURATION_MS,
            easing = WarmEaseOutCubic
        ),
        label = "warm-outlined-arrow-shift"
    )
    val arrowShiftPx = with(LocalDensity.current) { arrowShift.toPx() } *
        FidelityMotionMath.arrowShiftDirectionSign(isRtl)
    val ext = LocalUniSplitColors.current
    val shape = RoundedCornerShape(if (ext.isDark) 13.dp else 16.dp)
    Surface(
        modifier = modifier
            .height(if (ext.isDark) 42.dp else 48.dp)
            .clip(shape)
            .warmSpringClickable(
                enabled = enabled,
                interactionSource = interaction,
                onClick = onClick
            ),
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (enabled && !ext.isDark) 1.dp else 0.dp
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
            if (trailingIcon != null) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .size(15.dp)
                        .graphicsLayer { translationX = arrowShiftPx }
                        .testTag("warm-button-trailing-arrow")
                )
            }
        }
    }
}

@Composable
internal fun StitchDarkChoice(
    options: List<Pair<String, String>>,
    selectedId: String?,
    placeholder: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.first == selectedId }
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .warmSpringClickable(enabled = options.isNotEmpty()) { expanded = true },
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier.height(40.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selected?.second ?: placeholder,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = UniSplitIcons.ChevronDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}

@Composable
fun WarmAnimatedMinorAmountText(
    amountMinor: Long?,
    formatter: (Long) -> String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null
) {
    if (amountMinor == null) {
        Text(
            text = "—",
            style = style,
            fontWeight = fontWeight,
            color = color,
            modifier = modifier
        )
        return
    }
    var previousMinor by remember { mutableLongStateOf(0L) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(amountMinor) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = FidelityMotionMath.COUNTER_DURATION_MS,
                easing = WarmEaseOutCubic
            )
        )
        previousMinor = amountMinor
    }
    val displayedMinor = FidelityMotionMath.interpolateMinorAmount(
        startMinor = previousMinor,
        targetMinor = amountMinor,
        progress = progress.value
    )
    Text(
        text = formatter(displayedMinor),
        style = style,
        fontWeight = fontWeight,
        color = color,
        modifier = modifier
    )
}

@Composable
fun WarmConfirmDialog(
    title: String,
    description: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: ImageVector = UniSplitIcons.Alert,
    isDestructive: Boolean = true
) {
    val ext = LocalUniSplitColors.current
    val badgeBg = if (isDestructive) ext.errorBg else ext.warningBg
    val badgeTint = if (isDestructive) MaterialTheme.colorScheme.error else ext.warning
    val confirmBg = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val confirmFg = if (isDestructive) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("warm-confirm-dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WarmOutlinedButton(
                        text = dismissLabel,
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("warm-confirm-dismiss")
                    )
                    WarmPrimaryButton(
                        text = confirmLabel,
                        onClick = onConfirm,
                        containerColorOverride = confirmBg,
                        contentColorOverride = confirmFg,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("warm-confirm-accept")
                    )
                }
            }
        }
    }
}

@Composable
fun warmOutlinedTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    disabledContainerColor = MaterialTheme.colorScheme.surface,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    disabledBorderColor = MaterialTheme.colorScheme.outline
)

@Composable
fun WarmCardContainer(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    shape: Shape = RoundedCornerShape(if (LocalUniSplitColors.current.isDark) 16.dp else 20.dp),
    content: @Composable () -> Unit
) {
    val isDark = LocalUniSplitColors.current.isDark
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (isDark) 0.dp else 2.dp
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

val LocalThemeToggleAction = compositionLocalOf<(() -> Unit)?> { null }

@Composable
fun WarmThemeToggleButton(onClick: () -> Unit, modifier: Modifier = Modifier, sizeDp: Dp = 36.dp) {
    val ext = LocalUniSplitColors.current
    val nextModeLabel = stringResource(
        if (ext.isDark) R.string.auth_theme_light else R.string.auth_theme_dark
    )
    val description = stringResource(R.string.auth_theme_toggle) + ": " + nextModeLabel
    Box(
        modifier = modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(ext.surfaceFlat)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .warmSpringClickable(onClick = onClick)
            .testTag("fidelity-theme-toggle"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (ext.isDark) UniSplitIcons.Sun else UniSplitIcons.Moon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size((sizeDp.value * 0.5f).dp)
        )
    }
}

@Composable
fun WarmTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val ext = LocalUniSplitColors.current
    val onToggleTheme = LocalThemeToggleAction.current
    Column(modifier = Modifier.fillMaxWidth().background(ext.surfaceFlat)) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = if (ext.isDark) 9.dp else 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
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
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 44.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (trailing != null || onToggleTheme != null) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        onToggleTheme?.let { WarmThemeToggleButton(onClick = it, sizeDp = 34.dp) }
                        trailing?.invoke(this)
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (trailing != null || onToggleTheme != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        onToggleTheme?.let { WarmThemeToggleButton(onClick = it, sizeDp = 36.dp) }
                        trailing?.invoke(this)
                    }
                }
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
                            .width(if (ext.isDark) 48.dp else 52.dp)
                            .height(30.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WarmPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val refreshState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = refreshState,
        modifier = modifier.testTag("fidelity-pull-to-refresh"),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = isRefreshing,
                containerColor = MaterialTheme.colorScheme.surface,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .testTag("fidelity-pull-to-refresh-indicator")
            )
        },
        content = content
    )
}

private data class OverlayVisualSpec(
    val icon: ImageVector,
    val background: Color,
    val tint: Color,
    val titleRes: Int,
    val bodyRes: Int
)
