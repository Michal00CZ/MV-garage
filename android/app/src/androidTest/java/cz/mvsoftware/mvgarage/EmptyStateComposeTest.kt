package cz.mvsoftware.mvgarage

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmptyStateComposeTest {
    @get:Rule val composeRule=createComposeRule()

    @Test fun emptyTimelineHasActionableRecovery() {
        var reset=false
        composeRule.setContent {
            MaterialTheme {
                GarageEmptyState("Žádné záznamy",
                    "Uprav nebo zruš nastavené filtry.",
                    "Zrušit filtry", { reset=true })
            }
        }
        composeRule.onNodeWithText("Žádné záznamy").assertIsDisplayed()
        composeRule.onNodeWithText("Zrušit filtry").performClick()
        composeRule.runOnIdle { assertTrue(reset) }
    }
}
