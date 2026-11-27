package cz.splnsito.shopais.data.repo

import androidx.room.withTransaction
import cz.splnsito.shopais.data.local.AppDatabase
import cz.splnsito.shopais.data.local.ItemEntity
import cz.splnsito.shopais.data.local.ListEntity
import cz.splnsito.shopais.data.local.ListWithCounts
import cz.splnsito.shopais.data.sync.MergeRules
import cz.splnsito.shopais.data.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Data položky z formuláře. */
data class ItemDraft(
    val name: String,
    val quantity: Double?,
    val unit: String?,
    val category: String?,
    val note: String?,
)

/**
 * Všechny úpravy se nejdřív zapíší do místní databáze (fungují offline a UI reaguje hned),
 * označí se jako neodeslané a naplánuje se synchronizace.
 */
class ShoppingRepository(
    private val db: AppDatabase,
    private val scheduler: SyncScheduler,
    private val currentUserId: () -> String?,
) {
    private val dao get() = db.shoppingDao()

    fun observeLists(teamId: String): Flow<List<ListWithCounts>> = dao.observeLists(teamId)
    fun observeList(listId: String): Flow<ListEntity?> = dao.observeList(listId)
    fun observeItems(listId: String): Flow<List<ItemEntity>> = dao.observeItems(listId)
    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    suspend fun createList(teamId: String, name: String): String {
        val now = MergeRules.nowIso()
        val id = UUID.randomUUID().toString()
        dao.upsertList(
            ListEntity(
                id = id, teamId = teamId, name = name.trim(), createdBy = currentUserId(),
                createdAt = now, updatedAt = now, isNew = true, dirtyFields = "name", localRev = 1,
            )
        )
        scheduler.requestSync()
        return id
    }

    suspend fun renameList(listId: String, name: String) = editList(listId) {
        it.copy(name = name.trim(), dirtyFields = MergeRules.addDirty(it.dirtyFields, "name"))
    }

    suspend fun deleteList(listId: String) = editList(listId) {
        it.copy(deletedAt = MergeRules.nowIso(), dirtyFields = MergeRules.addDirty(it.dirtyFields, "deleted_at"))
    }

    suspend fun addItem(list: ListEntity, draft: ItemDraft) {
        val now = MergeRules.nowIso()
        dao.upsertItem(
            ItemEntity(
                id = UUID.randomUUID().toString(), listId = list.id, teamId = list.teamId,
                name = draft.name.trim(), quantity = draft.quantity, unit = draft.unit,
                category = draft.category, note = draft.note?.trim()?.ifBlank { null },
                isBought = false, boughtBy = null, boughtAt = null, createdBy = currentUserId(),
                createdAt = now, updatedAt = now, isNew = true,
                dirtyFields = MergeRules.joinDirty(MergeRules.ITEM_FIELDS.toSet() - "deleted_at"), localRev = 1,
            )
        )
        scheduler.requestSync()
    }

    suspend fun updateItem(itemId: String, draft: ItemDraft) = editItem(itemId) { old ->
        val changed = buildList {
            if (old.name != draft.name.trim()) add("name")
            if (old.quantity != draft.quantity) add("quantity")
            if (old.unit != draft.unit) add("unit")
            if (old.category != draft.category) add("category")
            if (old.note != draft.note?.trim()?.ifBlank { null }) add("note")
        }
        if (changed.isEmpty()) null else old.copy(
            name = draft.name.trim(), quantity = draft.quantity, unit = draft.unit,
            category = draft.category, note = draft.note?.trim()?.ifBlank { null },
            dirtyFields = MergeRules.addDirty(old.dirtyFields, *changed.toTypedArray()),
        )
    }

    suspend fun setBought(itemId: String, bought: Boolean) = editItem(itemId) {
        if (it.isBought == bought) null else it.copy(
            isBought = bought,
            boughtBy = if (bought) currentUserId() else null,
            boughtAt = if (bought) MergeRules.nowIso() else null,
            dirtyFields = MergeRules.addDirty(it.dirtyFields, "is_bought"),
        )
    }

    suspend fun deleteItem(itemId: String) = editItem(itemId) {
        it.copy(deletedAt = MergeRules.nowIso(), dirtyFields = MergeRules.addDirty(it.dirtyFields, "deleted_at"))
    }

    /** Vrátí smazanou položku (tlačítko „Zpět“) – jen dokud smazání neodešlo na server. */
    suspend fun undoDelete(itemId: String): Boolean {
        var ok = false
        editItem(itemId) {
            if (it.deletedAt == null || "deleted_at" !in MergeRules.parseDirty(it.dirtyFields)) null
            else {
                ok = true
                it.copy(deletedAt = null, dirtyFields = MergeRules.joinDirty(MergeRules.parseDirty(it.dirtyFields) - "deleted_at"))
            }
        }
        return ok
    }

    private suspend fun editItem(id: String, change: (ItemEntity) -> ItemEntity?) {
        val changed = db.withTransaction {
            val old = dao.getItem(id) ?: return@withTransaction false
            if (old.deletedAt != null && "deleted_at" !in MergeRules.parseDirty(old.dirtyFields)) return@withTransaction false
            val new = change(old) ?: return@withTransaction false
            dao.upsertItem(new.copy(localRev = old.localRev + 1, updatedAt = MergeRules.nowIso()))
            true
        }
        if (changed) scheduler.requestSync()
    }

    private suspend fun editList(id: String, change: (ListEntity) -> ListEntity) {
        db.withTransaction {
            val old = dao.getList(id) ?: return@withTransaction
            dao.upsertList(change(old).copy(localRev = old.localRev + 1, updatedAt = MergeRules.nowIso()))
        }
        scheduler.requestSync()
    }
}
