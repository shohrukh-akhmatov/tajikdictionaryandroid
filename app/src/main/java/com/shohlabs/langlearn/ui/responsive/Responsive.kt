package com.shohlabs.langlearn.ui.responsive

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.AssistChip as MaterialAssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ChipColors
import androidx.compose.material3.ChipElevation
import androidx.compose.material3.FilledTonalButton as MaterialFilledTonalButton
import androidx.compose.material3.FilterChip as MaterialFilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SelectableChipElevation
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/** Coarse Material 3 window width breakpoints. */
enum class WindowWidthClass { COMPACT, MEDIUM, EXPANDED }

/** Coarse Material 3 window height breakpoints. */
enum class WindowHeightClass { COMPACT, MEDIUM, EXPANDED }

/** Responsive layout tokens derived from the live window container size. */
@Immutable
data class ResponsiveLayoutMetrics(
    val widthDp: Int,
    val heightDp: Int,
    val widthClass: WindowWidthClass,
    val heightClass: WindowHeightClass,
    val isNarrowPhone: Boolean,
    val screenHorizontalPadding: Dp,
    val contentMaxWidth: Dp,
    val cardPadding: Dp,
    val sectionSpacing: Dp,
    val useNavigationRail: Boolean,
)

/** Pure breakpoint calculator (JVM-testable). */
internal fun computeResponsiveLayoutMetrics(widthDp: Int, heightDp: Int): ResponsiveLayoutMetrics {
    val safeW = widthDp.coerceAtLeast(1)
    val safeH = heightDp.coerceAtLeast(1)
    val widthClass = when {
        safeW < 600 -> WindowWidthClass.COMPACT
        safeW < 840 -> WindowWidthClass.MEDIUM
        else -> WindowWidthClass.EXPANDED
    }
    val heightClass = when {
        safeH < 480 -> WindowHeightClass.COMPACT
        safeH < 900 -> WindowHeightClass.MEDIUM
        else -> WindowHeightClass.EXPANDED
    }
    val isNarrowPhone = safeW < 360
    val screenHorizontalPadding = when {
        isNarrowPhone -> 12.dp
        widthClass == WindowWidthClass.COMPACT -> 16.dp
        widthClass == WindowWidthClass.MEDIUM -> 24.dp
        else -> 32.dp
    }
    val contentMaxWidth = when (widthClass) {
        WindowWidthClass.COMPACT -> 640.dp
        WindowWidthClass.MEDIUM -> 720.dp
        WindowWidthClass.EXPANDED -> 880.dp
    }
    val cardPadding = when {
        isNarrowPhone -> 12.dp
        widthClass == WindowWidthClass.COMPACT -> 14.dp
        else -> 16.dp
    }
    val sectionSpacing = when (widthClass) {
        WindowWidthClass.COMPACT -> 10.dp
        WindowWidthClass.MEDIUM -> 12.dp
        WindowWidthClass.EXPANDED -> 14.dp
    }
    return ResponsiveLayoutMetrics(
        widthDp = safeW,
        heightDp = safeH,
        widthClass = widthClass,
        heightClass = heightClass,
        isNarrowPhone = isNarrowPhone,
        screenHorizontalPadding = screenHorizontalPadding,
        contentMaxWidth = contentMaxWidth,
        cardPadding = cardPadding,
        sectionSpacing = sectionSpacing,
        useNavigationRail = widthClass != WindowWidthClass.COMPACT,
    )
}

val LocalResponsiveLayout = staticCompositionLocalOf { computeResponsiveLayoutMetrics(390, 844) }

/** Dynamically computes and provides [LocalResponsiveLayout] from the live window size. */
@Composable
fun ProvideResponsiveLayout(content: @Composable () -> Unit) {
    val containerSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val widthDp = with(density) { containerSize.width.toDp().value.toInt() }.takeIf { it > 0 } ?: 390
    val heightDp = with(density) { containerSize.height.toDp().value.toInt() }.takeIf { it > 0 } ?: 844
    val metrics = computeResponsiveLayoutMetrics(widthDp, heightDp)
    CompositionLocalProvider(LocalResponsiveLayout provides metrics, content = content)
}

/**
 * Centers content and caps its maximum width on tablets/foldables/landscape.
 * Using `wrapContentWidth` before `widthIn` ensures a parent's fixed `minWidth`
 * never overrides the `maxWidth` cap.
 */
@Composable
fun Modifier.responsiveWidth(maxWidth: Dp = LocalResponsiveLayout.current.contentMaxWidth): Modifier =
    this
        .fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = maxWidth)
        .fillMaxWidth()

/** Centers a child block inside a bounded maximum width on wide windows. */
@Composable
fun ResponsiveContentBox(
    modifier: Modifier = Modifier,
    maxWidth: Dp = LocalResponsiveLayout.current.contentMaxWidth,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            content = content,
        )
    }
}

/**
 * Renders two buttons side-by-side on standard/wide screens and stacks them
 * vertically on narrow phones or large accessibility font scales.
 */
@Composable
fun AdaptiveButtonPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    stackWhenNarrow: Boolean = true,
) {
    val layout = LocalResponsiveLayout.current
    val fontScale = LocalDensity.current.fontScale
    if (stackWhenNarrow && (layout.isNarrowPhone || fontScale >= 1.35f)) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    }
}

/**
 * Text layout budget supplied by our adaptive button wrappers.
 *
 * Button labels are allowed to use up to two lines, then auto-size down before
 * ellipsizing. Everything outside a button keeps the line budget chosen by the
 * calling screen.
 */
@Immutable
private data class AdaptiveTextSpec(val maxLines: Int)

private val LocalAdaptiveTextSpec = staticCompositionLocalOf<AdaptiveTextSpec?> { null }

/** 720p phones report ~320-360dp width; leave enough room for the longest localized labels. */
private const val MIN_AUTO_SIZE_FACTOR = 0.65f
private const val MIN_LEGIBLE_SP = 7f

/**
 * Drop-in replacement for Material 3's [MaterialText].
 *
 * Text that is already line-limited (for example button labels or compact
 * chips) is allowed to shrink up to 35% before it ellipsizes. Text without a
 * line limit keeps its normal wrapping and scrolling behavior.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    autoSize: TextAutoSize? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    val spec = LocalAdaptiveTextSpec.current
    val lineBudget = if (spec != null) spec.maxLines else maxLines
    val isLineLimited = lineBudget < Int.MAX_VALUE
    val resolvedAutoSize = autoSize ?: if (isLineLimited || spec != null) {
        adaptiveAutoSize(fontSize, style)
    } else {
        null
    }
    val resolvedOverflow = if (isLineLimited && overflow == TextOverflow.Clip) {
        TextOverflow.Ellipsis
    } else {
        overflow
    }
    MaterialText(
        text = text,
        modifier = modifier,
        color = color,
        autoSize = resolvedAutoSize,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = resolvedOverflow,
        softWrap = softWrap,
        maxLines = lineBudget,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    autoSize: TextAutoSize? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    val spec = LocalAdaptiveTextSpec.current
    val lineBudget = if (spec != null) spec.maxLines else maxLines
    val isLineLimited = lineBudget < Int.MAX_VALUE
    val resolvedAutoSize = autoSize ?: if (isLineLimited || spec != null) {
        adaptiveAutoSize(fontSize, style)
    } else {
        null
    }
    val resolvedOverflow = if (isLineLimited && overflow == TextOverflow.Clip) {
        TextOverflow.Ellipsis
    } else {
        overflow
    }
    MaterialText(
        text = text,
        modifier = modifier,
        color = color,
        autoSize = resolvedAutoSize,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = resolvedOverflow,
        softWrap = softWrap,
        maxLines = lineBudget,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = onTextLayout,
        style = style,
    )
}

@OptIn(ExperimentalFoundationApi::class)
private fun adaptiveAutoSize(fontSize: TextUnit, style: TextStyle): TextAutoSize {
    val requested = when {
        fontSize.isSpecified -> fontSize
        style.fontSize.isSpecified -> style.fontSize
        else -> 14.sp
    }
    val maxSp = requested.takeIf { it.isSp }?.value ?: 14f
    val minSp = (maxSp * MIN_AUTO_SIZE_FACTOR).coerceAtLeast(MIN_LEGIBLE_SP)
    return TextAutoSize.StepBased(
        minFontSize = minSp.sp,
        maxFontSize = maxSp.sp,
        stepSize = 1.sp,
    )
}

private val NarrowButtonContentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

@Composable
private fun resolveButtonContentPadding(requested: PaddingValues): PaddingValues =
    if (LocalResponsiveLayout.current.isNarrowPhone && requested == ButtonDefaults.ContentPadding) {
        NarrowButtonContentPadding
    } else {
        requested
    }

/** Marks button and chip content as line-limited and auto-sizing. */
@Composable
private fun AdaptiveButtonContent(
    maxLines: Int = 2,
    content: @Composable () -> Unit,
) {
    val spec = if (maxLines == Int.MAX_VALUE) null else AdaptiveTextSpec(maxLines = maxLines)
    CompositionLocalProvider(LocalAdaptiveTextSpec provides spec) {
        content()
    }
}

/** Adaptive Material 3 filled button: grows to two lines, then auto-sizes its label. */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    maxLines: Int = 2,
    content: @Composable RowScope.() -> Unit,
) {
    val resolvedPadding = resolveButtonContentPadding(contentPadding)
    AdaptiveButtonContent(maxLines = maxLines) {
        MaterialButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            contentPadding = resolvedPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** Adaptive outlined button. */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    maxLines: Int = 2,
    content: @Composable RowScope.() -> Unit,
) {
    val resolvedPadding = resolveButtonContentPadding(contentPadding)
    AdaptiveButtonContent(maxLines = maxLines) {
        MaterialOutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            contentPadding = resolvedPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** Adaptive tonal button. */
@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    elevation: ButtonElevation? = ButtonDefaults.filledTonalButtonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    maxLines: Int = 2,
    content: @Composable RowScope.() -> Unit,
) {
    val resolvedPadding = resolveButtonContentPadding(contentPadding)
    AdaptiveButtonContent(maxLines = maxLines) {
        MaterialFilledTonalButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            contentPadding = resolvedPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** Adaptive text button. */
@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    maxLines: Int = 2,
    content: @Composable RowScope.() -> Unit,
) {
    AdaptiveButtonContent(maxLines = maxLines) {
        MaterialTextButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** Adaptive filter chip: long labels wrap to two lines and then auto-size. */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
    elevation: SelectableChipElevation? = FilterChipDefaults.filterChipElevation(),
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(enabled, selected),
    interactionSource: MutableInteractionSource? = null,
) {
    AdaptiveButtonContent {
        MaterialFilterChip(
            selected = selected,
            onClick = onClick,
            label = label,
            modifier = modifier,
            enabled = enabled,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            interactionSource = interactionSource,
        )
    }
}

/** Adaptive assist chip. */
@Composable
fun AssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = AssistChipDefaults.shape,
    colors: ChipColors = AssistChipDefaults.assistChipColors(),
    elevation: ChipElevation? = AssistChipDefaults.assistChipElevation(),
    border: BorderStroke? = AssistChipDefaults.assistChipBorder(enabled),
    interactionSource: MutableInteractionSource? = null,
) {
    AdaptiveButtonContent {
        MaterialAssistChip(
            onClick = onClick,
            label = label,
            modifier = modifier,
            enabled = enabled,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            interactionSource = interactionSource,
        )
    }
}

/**
 * Lays out chip groups as a wrapping flow instead of squeezing every chip into
 * one 360dp-wide row. Chips that do not fit move to the next line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptiveChipRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(8.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(8.dp),
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement,
    ) {
        content()
    }
}
