package com.boppi.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class BoppiNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun navigationShowsLibraryAndJam() {
        compose.onNodeWithText("Your music, your people.").assertIsDisplayed()
        compose.onNodeWithText("Jam").performClick()
        compose.onNodeWithText("Jam together").assertIsDisplayed()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Your library").assertIsDisplayed()
    }
}
