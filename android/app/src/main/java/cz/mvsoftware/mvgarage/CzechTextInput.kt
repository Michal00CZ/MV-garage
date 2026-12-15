package cz.mvsoftware.mvgarage

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.intl.LocaleList

/**
 * Hints Android IME to offer Czech diacritics on prose fields.
 * This never filters, transliterates or strips user-entered Unicode.
 * A hardware keyboard/IME may require the Czech layout to be enabled in Android settings.
 */
internal val CzechTextKeyboardOptions = KeyboardOptions(
    keyboardType = KeyboardType.Text,
    capitalization = KeyboardCapitalization.Sentences,
    autoCorrectEnabled = true,
    hintLocales = LocaleList("cs-CZ")
)
