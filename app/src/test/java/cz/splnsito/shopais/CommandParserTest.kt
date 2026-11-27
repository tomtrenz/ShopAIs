package cz.splnsito.shopais

import cz.splnsito.shopais.external.CommandParser
import cz.splnsito.shopais.ui.list.QuickAddParser.Parsed
import cz.splnsito.shopais.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    private val lists = listOf("Týdenní nákup", "Grilovačka", "Nákup")

    @Test fun geminiStyleSentence() {
        val c = CommandParser.parse("Přidej do seznamu nákup brambory v množství 2kg", lists)
        assertEquals("Nákup", c.listName)
        assertEquals(listOf(Parsed("brambory", 2.0, "kg")), c.items)
    }

    @Test fun multipleItemsAndSpokenUnits() {
        val c = CommandParser.parse("přidej do nákupu brambory dvě kila a mléko a 15 deka šunky", emptyList())
        assertNull(c.listName)
        assertEquals(
            listOf(Parsed("brambory", 2.0, "kg"), Parsed("mléko", null, null), Parsed("šunky", 15.0, "dkg")),
            c.items,
        )
    }

    @Test fun namedListWithInflection() {
        val c = CommandParser.parse("dej na grilovačku 6 klobás, hořčici", lists)
        assertEquals("Grilovačka", c.listName)
        assertEquals(listOf(Parsed("klobás", 6.0, null), Parsed("hořčici", null, null)), c.items)
    }

    @Test fun sharedMultilineList() {
        val c = CommandParser.parse("- chleba\n- máslo 250 g\n• půl kila mouky", lists)
        assertEquals(listOf(Parsed("chleba", null, null), Parsed("máslo", 250.0, "g"), Parsed("mouky", 0.5, "kg")), c.items)
    }

    @Test fun plainItem() {
        assertEquals(listOf(Parsed("toaletní papír", null, null)), CommandParser.parse("toaletní papír", lists).items)
    }

    @Test fun versionComparison() {
        assertTrue(UpdateChecker.isNewer("0.3.0", "0.2.1"))
        assertTrue(UpdateChecker.isNewer("v1.0", "0.9.9"))
        assertFalse(UpdateChecker.isNewer("0.2.1", "0.2.1"))
        assertFalse(UpdateChecker.isNewer("0.2.0", "0.2.1"))
        assertTrue(UpdateChecker.isNewer("0.10.0", "0.9.0"))
    }
}
