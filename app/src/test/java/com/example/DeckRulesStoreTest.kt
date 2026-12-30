package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.DeckRulesStore
import com.example.domain.DeckFacts
import com.example.domain.DeckFacts.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deck rules kept in JobSite : saved on the phone, with limits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeckRulesStoreTest {
    @Before fun setUp() {
        DeckRulesStore.init(ApplicationProvider.getApplicationContext())
        DeckRulesStore.resetAll()
    }

    @Test fun builtInUntilHeSetsOne() {
        assertEquals(DeckFacts.DEFAULT, DeckRulesStore.facts())
        DeckRulesStore.put(Card("baluster", "gap", "3 inches"))
        assertEquals(3.0, DeckRulesStore.facts().balusterGapIn, 0.0)
        DeckRulesStore.put(Card("baluster", "gap", "3.25 inches"))
        assertEquals(1, DeckRulesStore.load().size)
        DeckRulesStore.reset("baluster", "gap")
        assertEquals(DeckFacts.DEFAULT, DeckRulesStore.facts())
    }

    @Test fun aValueOverALimitIsNotUsed() {
        DeckRulesStore.put(Card("baluster", "gap", "5 inches"))   // a 4 in ball would pass
        assertEquals(DeckFacts.DEFAULT.balusterGapIn, DeckRulesStore.facts().balusterGapIn, 0.0)
    }

    @Test fun everyRuleRowReadsBack() {
        // each editable row, saved as shown, gives the same facts (names match what the check reads)
        for ((name, c) in DeckFacts.allRules()) {
            DeckRulesStore.resetAll()
            DeckRulesStore.put(c)
            assertTrue(name, name in DeckRulesStore.facts().fromRuleNames)
            assertEquals(name, DeckFacts.DEFAULT, DeckRulesStore.facts().copy(fromRuleNames = emptyList()))
        }
    }
}
