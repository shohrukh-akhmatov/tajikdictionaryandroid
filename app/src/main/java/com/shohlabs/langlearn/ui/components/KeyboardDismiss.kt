package com.shohlabs.langlearn.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Inserts [ch] at the caret (replacing any selection) and places the caret right after it. */
fun TextFieldValue.insertAtCaret(ch: Char): TextFieldValue = insertAtCaret(ch.toString())

/** Inserts [token] at the caret (replacing any selection) and places the caret right after it. */
fun TextFieldValue.insertAtCaret(token: String): TextFieldValue {
    val start = selection.min.coerceIn(0, text.length)
    val end = selection.max.coerceIn(0, text.length)
    return TextFieldValue(text.replaceRange(start, end, token), TextRange(start + token.length))
}

/**
 * Tracks screen regions (text fields, on-screen Tajik letter rows) where a tap must NOT close
 * the soft keyboard. Everything else inside [KeyboardDismissRoot] hides it on tap or scroll.
 */
class KeyboardDismissRegistry {
    internal val exempt = HashMap<Any, Rect>()
    fun isExempt(pointInRoot: Offset): Boolean = exempt.values.any { it.contains(pointInRoot) }
}

val LocalKeyboardDismissRegistry = staticCompositionLocalOf<KeyboardDismissRegistry?> { null }

/** Marks this element (and its children) as a region whose taps keep the keyboard open. */
fun Modifier.keyboardDismissExempt(): Modifier = composed {
    val registry = LocalKeyboardDismissRegistry.current ?: return@composed this
    val key = remember { Any() }
    DisposableEffect(registry, key) { onDispose { registry.exempt.remove(key) } }
    this.onGloballyPositioned { registry.exempt[key] = it.boundsInRoot() }
}

/**
 * Scrolls an enclosing scrollable container so this focused input (plus optional action row space
 * below it) remains visible above the soft keyboard.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bringIntoViewOnKeyboard(
    extraBottomDp: Dp = 96.dp,
    triggerKey: Any? = Unit,
): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    var isFocused by remember { mutableStateOf(false) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val extraPx = with(density) { extraBottomDp.toPx() }
    // Late measurement or multiline growth must refresh the target even when
    // focus, keyboard height and the caller's item key have not changed.
    LaunchedEffect(isFocused, imeBottomPx, triggerKey, boxSize, extraPx) {
        keyboardBringIntoViewRect(isFocused, imeBottomPx, boxSize, extraPx)?.let {
            requester.bringIntoView(it)
        }
    }
    this
        .onSizeChanged { boxSize = it }
        .bringIntoViewRequester(requester)
        .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
        // Focused input gestures must not be treated as outside keyboard taps.
        .keyboardDismissExempt()
}

/** The measured field is required; the optional action-row margin must be finite. */
internal fun keyboardBringIntoViewRect(
    focused: Boolean,
    imeBottomPx: Int,
    size: IntSize,
    extraPx: Float,
): Rect? {
    if (!focused || imeBottomPx <= 0 || size.width <= 0 || size.height <= 0) return null
    val margin = extraPx.takeIf { it.isFinite() && it >= 0f } ?: 0f
    return Rect(0f, 0f, size.width.toFloat(), size.height.toFloat() + margin)
}

/**
 * Wraps the app so any tap or drag that starts outside an exempt region clears focus and hides the
 * keyboard. Events are observed in the Initial pass and never consumed, so buttons, list rows and
 * scrolling keep working normally.
 */
@Composable
fun KeyboardDismissRoot(modifier: Modifier = Modifier, content: @Composable (Modifier) -> Unit) {
    val registry = remember { KeyboardDismissRegistry() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val rootCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }

    val dismissModifier = modifier
        .onGloballyPositioned { rootCoords[0] = it }
        .pointerInput(registry, focusManager, keyboard, view, touchSlop) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val origin = rootCoords[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
                if (registry.isExempt(down.position + origin)) return@awaitEachGesture
                var dismissed = false
                fun dismiss() {
                    if (dismissed) return
                    dismissed = true
                    val imeVisible = ViewCompat.getRootWindowInsets(view)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    focusManager.clearFocus()
                    if (imeVisible) {
                        keyboard?.hide()
                    }
                }
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        dismiss() // tap released
                        break
                    }
                    if ((change.position - down.position).getDistance() > touchSlop) {
                        dismiss() // scroll / drag started
                        break
                    }
                }
            }
        }

    CompositionLocalProvider(LocalKeyboardDismissRegistry provides registry) {
        content(dismissModifier)
    }
}
