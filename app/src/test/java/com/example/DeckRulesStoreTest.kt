package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.DeckRulesStore
import com.example.domain.DeckFacts
import com.example.domain.DeckFacts.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deck rules kept in JobSite (24 Dec): saved on the phone, Verax's OK'd cards copied in once, same limits. */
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

    @Test fun versaxCardsCopiedOnceAndHisOwnWin() {
        DeckRulesStore.put(Card("baluster", "gap", "3 inches"))
        // Verax not running: nothing copied, tried again later
        assertEquals(0, DeckRulesStore.importOnce(null))
        assertFalse(DeckRulesStore.importedFromVerax)
        val verax = listOf(
            Card("baluster", "gap", "3.5", "inches"),             // he already set this in JobSite: kept his
            Card("fourbyfour", "maxheight", "7", "feet"),
            Card("guardpost", "spacing", "5", "feet"),             // the old 5 ft card: never copied
            Card("sixbysix", "cap", "bc6z", checked = false),       // not OK'd
            Card("compositedecking", "joistspacing", "12", "inches"),
        )
        assertEquals(2, DeckRulesStore.importOnce(verax))
        assertTrue(DeckRulesStore.importedFromVerax)
        val f = DeckRulesStore.facts()
        assertEquals(3.0, f.balusterGapIn, 0.0)
        assertEquals(7.0, f.max4x4PostFt, 0.0)
        assertEquals(12.0, f.decking(DeckFacts.Decking.COMPOSITE).maxJoistOcIn, 0.0)
        assertEquals(DeckFacts.DEFAULT.cap6, f.cap6)
        assertTrue(DeckRulesStore.load().none { it.kind == "spacing" })
        // only once
        assertEquals(0, DeckRulesStore.importOnce(listOf(Card("handrail", "brackets", "4 per flight"))))
    }

    @Test fun everyRuleRowReadsBack() {
        // each editable row, saved as shown, gives the same facts (names match what the check reads)
        for ((name, c) in DeckFacts.allRules()) {
            DeckRulesStore.resetAll()
            DeckRulesStore.put(c)
            assertTrue(name, name in DeckRulesStore.facts().fromVeraxNames)
            assertEquals(name, DeckFacts.DEFAULT, DeckRulesStore.facts().copy(fromVeraxNames = emptyList()))
        }
    }
}
