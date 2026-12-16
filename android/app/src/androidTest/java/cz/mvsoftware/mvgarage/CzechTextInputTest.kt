package cz.mvsoftware.mvgarage

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CzechTextInputTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun textInputKeepsAllCzechAccentedCharacters() {
        var edited = ""
        composeRule.setContent {
            var value by remember { mutableStateOf("") }
            MaterialTheme {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it; edited = it },
                    label = { Text("Název") },
                    keyboardOptions = CzechTextKeyboardOptions,
                    modifier = Modifier.testTag("czech-edit")
                )
            }
        }
        val text = "Přezutí: Žluťoučký kůň úpěl ďábelské ódy"
        composeRule.onNodeWithTag("czech-edit").performTextInput(text)
        composeRule.runOnIdle { assertEquals(text, edited) }
    }
}
