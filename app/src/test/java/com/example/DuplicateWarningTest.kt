package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateLineItemEntity
import com.example.data.NotDuplicates
import com.example.domain.DuplicateLineItemChecker
import com.example.ui.DuplicateWarning
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class DuplicateWarningTest {
    @get:Rule val rule = createComposeRule()

    private fun line(id: Long, name: String, qty: Double) = EstimateLineItemEntity(
        id = id, estimateId = 1L, category = "Demo", itemName = name, qty = qty, unit = "sq ft",
        wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 1.0
    )

    private val ceiling = line(1, "Tear out and dispose of existing drop ceiling", 253.0)
    private val drywall = line(2, "Tear out and dispose of existing drywall", 550.0)

    @Test
    fun showsBothFullNamesAndCanBeDismissed() {
        var dismissed = 0
        rule.setContent {
            DuplicateWarning(ceiling, DuplicateLineItemChecker.Flag(DuplicateLineItemChecker.Kind.CLOSE, listOf(drywall))) { dismissed++ }
        }
        rule.onNodeWithText("This line: Tear out and dispose of existing drop ceiling").assertIsDisplayed()
        rule.onNodeWithText("Close to: Tear out and dispose of existing drywall", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("not_duplicate_1").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun dismissalIsStillThereAfterTheAppRestarts() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val quote = listOf(ceiling, drywall)
        assertEquals(2, DuplicateLineItemChecker.flags(quote, NotDuplicates(context).pairs.value).size)
        NotDuplicates(context).add(ceiling, listOf(drywall))
        assertEquals(0, DuplicateLineItemChecker.flags(quote, NotDuplicates(context).pairs.value).size)
    }
}
