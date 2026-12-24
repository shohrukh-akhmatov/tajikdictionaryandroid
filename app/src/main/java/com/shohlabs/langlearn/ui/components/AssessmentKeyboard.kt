package com.shohlabs.langlearn.ui.components

import android.text.InputType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/** Preserve the selected language, composition, return key and normal text
 * keyboard. Request that the IME not offer spellcheck/predictive suggestions.
 * This scope covers answer fields only, not normal search or writing tools. */
internal fun assessmentInputType(inputType: Int): Int =
    if ((inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT) {
        (inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT.inv()) or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    } else inputType

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AssessmentKeyboard(content: @Composable () -> Unit) {
    val interceptor = remember {
        PlatformTextInputInterceptor { request, nextHandler ->
            nextHandler.startInputMethod(PlatformTextInputMethodRequest { attributes ->
                val connection = request.createInputConnection(attributes)
                attributes.inputType = assessmentInputType(attributes.inputType)
                connection
            })
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}
