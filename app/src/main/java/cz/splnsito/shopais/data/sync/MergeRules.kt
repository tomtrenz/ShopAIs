package cz.splnsito.shopais.data.sync

import cz.splnsito.shopais.data.local.ItemEntity
import cz.splnsito.shopais.data.local.ListEntity
import cz.splnsito.shopais.data.remote.ItemDto
import cz.splnsito.shopais.data.remote.ListDto
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Pravidla slučování (podrobně v docs/SYNC.md):
 *
 * 1. Každý řádek má UUID vytvořené už v telefonu. Opakované odeslání je proto idempotentní
 *    (INSERT … ON CONFLICT DO NOTHING) a nemůže vzniknout duplicita.
 * 2. Mazání je „měkké“ (deleted_at) a konečné: server odmítne jakoukoli další úpravu
 *    smazaného řádku a smazání vždy vyhraje i nad neodeslanými místními úpravami.
 *    Smazaná položka se tedy nikdy nevrátí.
 * 3. Úpravy se posílají po polích (jen změněné sloupce). Když dva lidé změní různá pole
 *    (jeden množství, druhý „koupeno“), zachovají se obě změny.
 * 4. Když dva lidé změní totéž pole, vyhraje změna, která dorazila na server později.
 * 5. Kdo položku přidal/koupil a časové údaje určuje výhradně server (auth.uid(), now()).
 */
object MergeRules {
    val ITEM_FIELDS = listOf("name", "quantity", "unit", "category", "note", "is_bought", "deleted_at")
    val LIST_FIELDS = listOf("name", "deleted_at")

    fun parseDirty(s: String): Set<String> = if (s.isBlank()) emptySet() else s.split(',').toSet()
    fun joinDirty(s: Set<String>): String = s.sorted().joinToString(",")
    fun addDirty(current: String, vararg fields: String): String = joinDirty(parseDirty(current) + fields)

    fun itemFromRemote(r: ItemDto, localRev: Long = 0): ItemEntity = ItemEntity(
        id = r.id, listId = r.listId, teamId = r.teamId, name = r.name, quantity = r.quantity,
        unit = r.unit, category = r.category, note = r.note, isBought = r.isBought,
        boughtBy = r.boughtBy, boughtAt = r.boughtAt, createdBy = r.createdBy,
        createdAt = r.createdAt ?: nowIso(), updatedAt = r.updatedAt ?: nowIso(),
        deletedAt = r.deletedAt, isNew = false, dirtyFields = "", localRev = localRev,
    )

    fun listFromRemote(r: ListDto, localRev: Long = 0): ListEntity = ListEntity(
        id = r.id, teamId = r.teamId, name = r.name, createdBy = r.createdBy,
        createdAt = r.createdAt ?: nowIso(), updatedAt = r.updatedAt ?: nowIso(),
        deletedAt = r.deletedAt, isNew = false, dirtyFields = "", localRev = localRev,
    )

    /** Výsledek sloučení serverového řádku s místním. */
    fun mergeItem(local: ItemEntity?, remote: ItemDto): ItemEntity {
        val base = itemFromRemote(remote, local?.localRev ?: 0)
        if (local == null) return base
        if (remote.deletedAt != null) return base                       // pravidlo 2
        val dirty = if (local.isNew) ITEM_FIELDS.toSet() - "deleted_at" else parseDirty(local.dirtyFields)
        if (dirty.isEmpty()) return base
        var m = base
        for (f in dirty) m = when (f) {                                  // pravidlo 3
            "name" -> m.copy(name = local.name)
            "quantity" -> m.copy(quantity = local.quantity)
            "unit" -> m.copy(unit = local.unit)
            "category" -> m.copy(category = local.category)
            "note" -> m.copy(note = local.note)
            "is_bought" -> m.copy(isBought = local.isBought, boughtBy = local.boughtBy, boughtAt = local.boughtAt)
            "deleted_at" -> m.copy(deletedAt = local.deletedAt)
            else -> m
        }
        return m.copy(dirtyFields = joinDirty(dirty))
    }

    fun mergeList(local: ListEntity?, remote: ListDto): ListEntity {
        val base = listFromRemote(remote, local?.localRev ?: 0)
        if (local == null || remote.deletedAt != null) return base
        val dirty = if (local.isNew) setOf("name") else parseDirty(local.dirtyFields)
        if (dirty.isEmpty()) return base
        var m = base
        if ("name" in dirty) m = m.copy(name = local.name)
        if ("deleted_at" in dirty) m = m.copy(deletedAt = local.deletedAt)
        return m.copy(dirtyFields = joinDirty(dirty))
    }

    fun nowIso(): String = Instant.now().toString()

    fun toInstant(iso: String): Instant = try {
        OffsetDateTime.parse(iso).toInstant()
    } catch (_: Exception) {
        Instant.parse(iso)
    }

    fun maxIso(a: String?, b: String?): String? = when {
        a == null -> b
        b == null -> a
        toInstant(a) >= toInstant(b) -> a
        else -> b
    }
}
