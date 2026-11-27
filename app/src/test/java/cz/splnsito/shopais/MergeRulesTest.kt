package cz.splnsito.shopais

import cz.splnsito.shopais.data.local.ItemEntity
import cz.splnsito.shopais.data.remote.ItemDto
import cz.splnsito.shopais.data.sync.MergeRules
import cz.splnsito.shopais.domain.Units
import cz.splnsito.shopais.ui.list.QuickAddParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeRulesTest {
    private fun local(dirty: String = "", isNew: Boolean = false) = ItemEntity(
        id = "i1", listId = "l1", teamId = "t1", name = "Mléko (místně)", quantity = 5.0, unit = "l",
        category = "dairy", note = null, isBought = true, boughtBy = "me", boughtAt = "2026-11-27T10:00:00Z",
        createdBy = "me", createdAt = "2026-11-27T09:00:00Z", updatedAt = "2026-11-27T10:00:00Z",
        isNew = isNew, dirtyFields = dirty, localRev = 3,
    )

    private fun remote(deleted: Boolean = false) = ItemDto(
        id = "i1", listId = "l1", teamId = "t1", name = "Mléko (server)", quantity = 2.0, unit = "l",
        category = "dairy", note = "polotučné", isBought = false, createdBy = "me",
        createdAt = "2026-11-27T09:00:00+00:00", updatedAt = "2026-11-27T11:00:00.123456+00:00",
        deletedAt = if (deleted) "2026-11-27T11:00:00+00:00" else null,
    )

    @Test fun cleanLocalTakesServerState() {
        val m = MergeRules.mergeItem(local(), remote())
        assertEquals("Mléko (server)", m.name)
        assertEquals(2.0, m.quantity)
        assertFalse(m.isBought)
        assertEquals("", m.dirtyFields)
        assertEquals(3, m.localRev)
    }

    @Test fun dirtyFieldsSurvivePullOthersAreUpdated() {
        val m = MergeRules.mergeItem(local(dirty = "is_bought,quantity"), remote())
        assertEquals("Mléko (server)", m.name)        // nezměněné pole převezme ze serveru
        assertEquals("polotučné", m.note)
        assertEquals(5.0, m.quantity)                  // místní neodeslaná změna zůstává
        assertTrue(m.isBought)
        assertEquals("is_bought,quantity", m.dirtyFields)
    }

    @Test fun serverDeletionAlwaysWins() {
        val m = MergeRules.mergeItem(local(dirty = "name,quantity"), remote(deleted = true))
        assertNotNull(m.deletedAt)
        assertEquals("", m.dirtyFields)
        assertFalse(m.isNew)
    }

    @Test fun localDeletionIsKeptUntilSent() {
        val l = local(dirty = "deleted_at").copy(deletedAt = "2026-11-27T12:00:00Z")
        val m = MergeRules.mergeItem(l, remote())
        assertNotNull(m.deletedAt)
        assertEquals("deleted_at", m.dirtyFields)
    }

    @Test fun newLocalItemThatAlreadyReachedServerKeepsLocalValues() {
        val m = MergeRules.mergeItem(local(isNew = true), remote())
        assertFalse(m.isNew)
        assertEquals("Mléko (místně)", m.name)
        assertTrue(MergeRules.parseDirty(m.dirtyFields).containsAll(listOf("name", "quantity", "is_bought")))
    }

    @Test fun timestampsWithDifferentPrecisionCompareCorrectly() {
        assertEquals(
            "2026-11-27T11:00:00.5+00:00",
            MergeRules.maxIso("2026-11-27T11:00:00.123456+00:00", "2026-11-27T11:00:00.5+00:00"),
        )
        assertEquals("2026-11-27T12:00:00Z", MergeRules.maxIso("2026-11-27T12:00:00Z", "2026-11-27T11:59:59.999999+00:00"))
        assertEquals("x", MergeRules.maxIso(null, "x"))
    }

    @Test fun dirtyHelpers() {
        assertEquals("name,note", MergeRules.addDirty("note", "name"))
        assertEquals("name", MergeRules.addDirty("name", "name"))
        assertTrue(MergeRules.parseDirty("").isEmpty())
    }
}

class QuickAddParserTest {
    @Test fun parsesPrefixQuantity() {
        assertEquals(QuickAddParser.Parsed("jablka", 2.0, "kg"), QuickAddParser.parse("2 kg jablka"))
        assertEquals(QuickAddParser.Parsed("rohlík", 3.0, "ks"), QuickAddParser.parse("3x rohlík"))
        assertEquals(QuickAddParser.Parsed("mouka", 0.5, "kg"), QuickAddParser.parse("0,5kg mouka"))
        assertEquals(QuickAddParser.Parsed("vajec", 10.0, null), QuickAddParser.parse("10 vajec"))
    }

    @Test fun parsesSuffixQuantity() {
        assertEquals(QuickAddParser.Parsed("mléko", 2.0, "l"), QuickAddParser.parse("mléko 2 l"))
        assertEquals(QuickAddParser.Parsed("šunka", 15.0, "dkg"), QuickAddParser.parse("šunka 15 dkg"))
    }

    @Test fun plainTextStaysName() {
        assertEquals(QuickAddParser.Parsed("toaletní papír", null, null), QuickAddParser.parse("  toaletní   papír "))
        assertEquals(QuickAddParser.Parsed("lžíce", 2.0, null), QuickAddParser.parse("2 lžíce"))
    }
}

class UnitsTest {
    @Test fun convertsWithinDimension() {
        assertEquals(1500.0, Units.convert(1.5, "kg", "g")!!, 0.0001)
        assertEquals(0.25, Units.convert(25.0, "dkg", "kg")!!, 0.0001)
        assertEquals(3.0, Units.convert(3.0, "dl", "dl")!!, 0.0)
        assertNull(Units.convert(1.0, "ks", "g"))
        assertNull(Units.convert(1.0, "bal", "kg"))
    }
}
